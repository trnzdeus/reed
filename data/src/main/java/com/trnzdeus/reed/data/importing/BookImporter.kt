package com.trnzdeus.reed.data.importing

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.media.MediaMetadataRetriever
import android.provider.OpenableColumns
import android.util.Log
import com.trnzdeus.reed.data.db.BookDao
import com.trnzdeus.reed.data.db.BookEntity
import com.trnzdeus.reed.epub.EpubException
import com.trnzdeus.reed.epub.EpubFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID

/**
 * Imports a book in two steps:
 *  1. [prepareEpub]: copy the (small) EPUB to a temporary place, read its title/author/cover, and check it isn't
 *     already in the library, all BEFORE the user is asked for the (big) audio.
 *  2. [import]: check the audio and free space, copy everything into a "<id>.partial" folder, then make it real
 *     (rename the folder, save the book). On any failure or cancel, the partial files are deleted.
 *
 * Files are streamed in small chunks, so a 1 GB audiobook never sits in memory.
 */
class BookImporter internal constructor(
    context: Context,
    private val bookDao: BookDao,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val appContext: Context = context.applicationContext ?: context
    private val resolver: ContentResolver = context.contentResolver
    private val filesDir: File = context.filesDir
    private val booksDir: File get() = File(filesDir, BOOKS_FOLDER)
    private val tempDir: File = File(context.cacheDir, TEMP_FOLDER)

    // ---------------------------------------------------------------- step 1

    suspend fun prepareEpub(uri: Uri): PrepareResult = withContext(Dispatchers.IO) {
        val picked = describe(uri) ?: return@withContext PrepareResult.Unreadable(null)
        if (!ImportRules.isEpub(picked.name, picked.mimeType)) return@withContext PrepareResult.NotAnEpub(picked.name)

        tempDir.mkdirs()
        val temp = File(tempDir, "${UUID.randomUUID()}.epub")
        var keep = false
        try {
            // Copy it, computing its fingerprint (SHA-256) on the way
            val sha256 = MessageDigest.getInstance("SHA-256")
            val input = resolver.openInputStream(uri) ?: return@withContext PrepareResult.Unreadable(picked.name)
            input.use { inp -> temp.outputStream().use { out -> copyStream(inp, out, sha256) {} } }
            val fingerprint = sha256.digest().toHex()

            val metadata = try {
                EpubFile.open(temp).use { it.metadata() }
            } catch (e: EpubException.Invalid) {
                Log.i(TAG, "Not a valid EPUB: ${picked.name}", e)
                return@withContext PrepareResult.NotAnEpub(picked.name)
            } catch (e: EpubException.Protected) {
                return@withContext PrepareResult.Protected(picked.name)
            }

            bookDao.findDuplicate(metadata.identifier, fingerprint)?.let { existing ->
                return@withContext PrepareResult.AlreadyInLibrary(existing.title)
            }

            keep = true
            PrepareResult.Ready(
                PreparedEpub(
                    tempFile = temp,
                    fileName = picked.name,
                    title = metadata.title?.takeIf { it.isNotBlank() } ?: ImportRules.titleFromFileName(picked.name),
                    author = metadata.authors.joinToString(", "),
                    identifier = metadata.identifier,
                    sha256 = fingerprint,
                    coverPathInEpub = metadata.coverPath,
                ),
            )
        } catch (e: IOException) {
            Log.w(TAG, "Couldn't read ${picked.name}", e)
            PrepareResult.Unreadable(picked.name)
        } finally {
            if (!keep) temp.delete()
        }
    }

    /** The user cancelled after step 1: throw the temporary EPUB away. */
    fun discard(epub: PreparedEpub) {
        epub.tempFile.delete()
    }

    /**
     * Step 42: what the picked audio files are, for the "Add a book" panel's row ("12 files · 6 h 12 m"), before anything
     * is copied. Only reads their names, sizes and lengths. [AudioChoice.unsupported] names the first file that isn't
     * MP3 / M4A / M4B.
     */
    suspend fun describeAudio(uris: List<Uri>): AudioChoice = withContext(Dispatchers.IO) {
        val files = uris.map { describe(it) ?: PickedFile(it.lastPathSegment ?: "file", null, null) }
        val unsupported = files.firstOrNull { !ImportRules.isSupportedAudio(it.name, it.mimeType) }?.name
        val lengths = if (unsupported != null) emptyList() else uris.map(::lengthMs)
        AudioChoice(uris, files, unsupported, lengths.takeIf { it.isNotEmpty() && it.all { ms -> ms != null } }?.sumOf { it!! })
    }

    /** How long one audio file plays (ms), from its own header; null if it can't be told. */
    private fun lengthMs(uri: Uri): Long? = try {
        MediaMetadataRetriever().run {
            try {
                if (uri.scheme == ContentResolver.SCHEME_FILE) setDataSource(uri.path) else setDataSource(appContext, uri)
                extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            } finally {
                release()
            }
        }
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't read the length of $uri", e)
        null
    }

    // ---------------------------------------------------------------- step 2

    /**
     * Finishes the import. [onProgress] is called about every 2 MB (from a background thread).
     * No [audioUris] = an ebook-only book (Step 42): its audio can be added later (Step 43).
     * No [epub] = an audiobook-only book (Step 42b): its title, author and cover come from the audio's own tags.
     * If the calling coroutine is cancelled, the partial copy is removed and the cancellation passed on.
     */
    suspend fun import(
        epub: PreparedEpub?,
        audioUris: List<Uri>,
        onProgress: (ImportProgress) -> Unit = {},
    ): ImportResult = withContext(Dispatchers.IO) {
        val bookId = UUID.randomUUID().toString()
        val partialDir = File(booksDir, "$bookId$PARTIAL_SUFFIX")
        val finalDir = File(booksDir, bookId)
        var saved = false
        var neededBytes = 0L
        try {
            // 1. Look at every audio file and check it, before copying anything
            val audio = audioUris.map { uri -> uri to (describe(uri) ?: return@withContext ImportResult.Failed(null)) }
            audio.firstOrNull { (_, f) -> !ImportRules.isSupportedAudio(f.name, f.mimeType) }?.let { (_, f) ->
                return@withContext ImportResult.UnsupportedAudio(f.name)
            }
            if (epub == null && audio.isEmpty()) return@withContext ImportResult.Failed(null)
            // Their own tags (Step 42b): the track numbers decide the order; an audiobook alone takes its title from them
            val tagsStarted = System.nanoTime()
            val tags = audio.associate { (uri, f) -> uri to readTags(uri, f.name) }
            if (audio.isNotEmpty()) Log.i(TAG, "Read tags of ${audio.size} files in ${(System.nanoTime() - tagsStarted) / 1_000_000} ms")
            // Multi-file audiobooks: file order = chapter order (track numbers, else names the way people read numbers)
            val audioInOrder = AudioTagRules.inOrder(audio, name = { (_, f) -> f.name }, track = { (uri, _) -> tags[uri]?.track })
            val orderedTags = audioInOrder.map { (uri, f) -> tags[uri] ?: AudioTags(f.name) }
            val title = epub?.title ?: AudioTagRules.title(orderedTags)
            val author = epub?.author ?: AudioTagRules.author(orderedTags)

            // An audiobook alone (Step 43): the same title, author and about the same length is already in the Library?
            val totalMs = if (epub == null) audioInOrder.map { (uri, _) -> lengthMs(uri) }.takeIf { it.all { ms -> ms != null } }?.sumOf { it!! } else null
            if (epub == null) findAudiobookDuplicate(title, author, totalMs)?.let { return@withContext ImportResult.AlreadyInLibrary(it.title) }

            // 2. Enough space? (The EPUB is already on the phone; sizes the file app didn't tell us count as 0.)
            neededBytes = audioInOrder.sumOf { (_, f) -> f.sizeBytes ?: 0L }
            val freeBytes = freeSpaceBytes()
            if (!ImportRules.hasEnoughSpace(neededBytes, freeBytes)) {
                return@withContext ImportResult.NotEnoughSpace(neededBytes, freeBytes)
            }

            // 3. Build the book's folder: EPUB (from the temporary copy), cover, then audio
            if (!partialDir.mkdirs()) return@withContext ImportResult.Failed(null)
            val coverName = if (epub != null) {
                val epubFile = File(partialDir, EPUB_FILE_NAME)
                moveOutOfCache(epub.tempFile, epubFile)
                epub.coverPathInEpub?.let { extractCover(epubFile, it, partialDir) }
            } else {
                audioCover(audioInOrder.map { it.first }, partialDir) // none: the generated cover is drawn
            }

            val fileCount = audioInOrder.size
            val audioNames = audioInOrder.mapIndexed { index, (uri, info) ->
                val name = "audio-%03d.%s".format(index + 1, audioExtensionFor(info))
                val ok = copyFile(uri, File(partialDir, name)) { copied ->
                    onProgress(ImportProgress(info.name, index + 1, fileCount, copied, info.sizeBytes))
                }
                if (!ok) return@withContext ImportResult.Failed(info.name)
                name
            }

            // 4. Last check (another import could have finished meanwhile), then make it real
            if (epub != null) bookDao.findDuplicate(epub.identifier, epub.sha256)?.let { return@withContext ImportResult.AlreadyInLibrary(it.title) }
            else findAudiobookDuplicate(title, author, totalMs)?.let { return@withContext ImportResult.AlreadyInLibrary(it.title) }
            if (!partialDir.renameTo(finalDir)) return@withContext ImportResult.Failed(null)
            bookDao.insert(
                BookEntity(
                    id = bookId,
                    title = title,
                    author = author,
                    coverPath = coverName?.let { "$BOOKS_FOLDER/$bookId/$it" },
                    epubPath = epub?.let { "$BOOKS_FOLDER/$bookId/$EPUB_FILE_NAME" },
                    audioPaths = audioNames.map { "$BOOKS_FOLDER/$bookId/$it" },
                    audioNames = audioInOrder.map { (_, f) -> f.name.oneLine() },
                    progress = 0f,
                    addedAt = now(),
                    epubIdentifier = epub?.identifier,
                    epubSha256 = epub?.sha256,
                ),
            )
            saved = true
            ImportResult.Success(bookId, title)
        } catch (e: IOException) {
            Log.w(TAG, "Import failed", e)
            if (isOutOfSpace(e)) ImportResult.NotEnoughSpace(neededBytes, freeSpaceBytes()) else ImportResult.Failed(null)
        } finally {
            // Runs on success, failure AND cancel. Only keeps files if the book was saved.
            epub?.tempFile?.delete()
            if (!saved) {
                partialDir.deleteRecursively()
                finalDir.deleteRecursively()
            }
        }
    }

    /** Deletes half-finished imports left behind if the app was closed mid-import. */
    fun cleanUpUnfinishedImports() {
        booksDir.listFiles { f -> f.isDirectory && f.name.endsWith(PARTIAL_SUFFIX) }?.forEach { it.deleteRecursively() }
        booksDir.listFiles { f -> f.isDirectory }?.forEach { File(it, JOIN_FOLDER).deleteRecursively() }
        tempDir.deleteRecursively()
    }

    // ---------------------------------------------------------------- joining the missing half (Step 43)

    /**
     * The audio picked to join an ebook: what the files are, and the title their tags give (the album most files say),
     * for the confirm panel's mismatch note. Nothing is copied.
     */
    suspend fun prepareJoinAudio(uris: List<Uri>): JoinAudio = withContext(Dispatchers.IO) {
        val choice = describeAudio(uris)
        val tagTitle = if (choice.unsupported != null) null
        else AudioTagRules.mostCommon(uris.zip(choice.files).map { (uri, f) -> readTags(uri, f.name).album })
        JoinAudio(choice, tagTitle)
    }

    /**
     * Gives the audiobook-only book [bookId] its ebook [epub] (checked by [prepareEpub]). All or nothing ([JoinSteps]):
     * the EPUB (and its cover) are copied in first, then one transaction changes the row. The ebook's title, author and
     * cover are used from now on (its cover only if it has one; otherwise the audio's stays). [halfway]: for tests.
     */
    suspend fun joinEbook(bookId: String, epub: PreparedEpub, halfway: () -> Unit = {}): ImportResult = withContext(Dispatchers.IO) {
        val started = System.nanoTime()
        val folder = File(booksDir, bookId)
        val stageDir = File(folder, JOIN_FOLDER)
        try {
            val book = bookDao.getById(bookId)
            if (book == null || book.epubPath != null || book.pageCount > 0 || !folder.isDirectory) return@withContext ImportResult.Failed(null) // a comic is never paired
            var newCover = false
            JoinSteps.run(
                stage = {
                    stageDir.deleteRecursively()
                    if (!stageDir.mkdirs()) throw IOException("Couldn't make $stageDir")
                    val epubFile = File(stageDir, EPUB_FILE_NAME)
                    moveOutOfCache(epub.tempFile, epubFile)
                    val cover = epub.coverPathInEpub?.let { extractCover(epubFile, it, stageDir) }?.let { File(stageDir, it) }
                    newCover = cover != null
                    listOfNotNull(epubFile, cover)
                },
                moveIn = { file -> moveInto(folder, file) },
                save = { moved ->
                    val coverPath = if (newCover) "$BOOKS_FOLDER/$bookId/${moved[1].name}" else book.coverPath
                    bookDao.join(bookId, {
                        bookDao.addEbook(bookId, "$BOOKS_FOLDER/$bookId/${moved[0].name}", epub.title, epub.author, coverPath, epub.identifier, epub.sha256)
                    }, halfway)
                },
                afterSaved = {
                    if (newCover) book.coverPath?.let { File(filesDir, it).delete() } // the audio's cover isn't used any more
                    stageDir.deleteRecursively()
                },
                discard = { files -> files.forEach(File::delete); stageDir.deleteRecursively() },
            )
            Log.i(TAG, "Joined an ebook to $bookId in ${(System.nanoTime() - started) / 1_000_000} ms")
            ImportResult.Success(bookId, epub.title)
        } catch (e: IOException) {
            Log.w(TAG, "Joining the ebook failed", e)
            ImportResult.Failed(epub.fileName)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Joining the ebook failed", e)
            ImportResult.Failed(epub.fileName)
        } finally {
            epub.tempFile.delete()
        }
    }

    /**
     * Gives the ebook-only book [bookId] its audio [audioUris]. All or nothing, as [joinEbook]: the files are copied in
     * first (in listening order: track numbers, else names), then one transaction changes the row. [halfway]: for tests.
     */
    suspend fun joinAudio(
        bookId: String,
        audioUris: List<Uri>,
        onProgress: (ImportProgress) -> Unit = {},
        halfway: () -> Unit = {},
    ): ImportResult = withContext(Dispatchers.IO) {
        val started = System.nanoTime()
        val folder = File(booksDir, bookId)
        val stageDir = File(folder, JOIN_FOLDER)
        try {
            val book = bookDao.getById(bookId)
            if (book == null || book.audioPaths.isNotEmpty() || book.epubPath == null || !folder.isDirectory || audioUris.isEmpty()) {
                return@withContext ImportResult.Failed(null)
            }
            val audio = audioUris.map { uri -> uri to (describe(uri) ?: return@withContext ImportResult.Failed(null)) }
            audio.firstOrNull { (_, f) -> !ImportRules.isSupportedAudio(f.name, f.mimeType) }?.let { (_, f) ->
                return@withContext ImportResult.UnsupportedAudio(f.name)
            }
            val tags = audio.associate { (uri, f) -> uri to readTags(uri, f.name) }
            val inOrder = AudioTagRules.inOrder(audio, name = { (_, f) -> f.name }, track = { (uri, _) -> tags[uri]?.track })
            val neededBytes = inOrder.sumOf { (_, f) -> f.sizeBytes ?: 0L }
            val freeBytes = freeSpaceBytes()
            if (!ImportRules.hasEnoughSpace(neededBytes, freeBytes)) return@withContext ImportResult.NotEnoughSpace(neededBytes, freeBytes)

            JoinSteps.run(
                stage = {
                    stageDir.deleteRecursively()
                    if (!stageDir.mkdirs()) throw IOException("Couldn't make $stageDir")
                    inOrder.mapIndexed { index, (uri, info) ->
                        val file = File(stageDir, "audio-%03d.%s".format(index + 1, audioExtensionFor(info)))
                        val ok = copyFile(uri, file) { copied -> onProgress(ImportProgress(info.name, index + 1, inOrder.size, copied, info.sizeBytes)) }
                        if (!ok) throw IOException("Couldn't read ${info.name}")
                        file
                    }
                },
                moveIn = { file -> moveInto(folder, file) },
                save = { moved ->
                    val paths = moved.joinToString("\n") { "$BOOKS_FOLDER/$bookId/${it.name}" }
                    val names = inOrder.joinToString("\n") { (_, f) -> f.name.oneLine() }
                    bookDao.join(bookId, { bookDao.addAudio(bookId, paths, names) }, halfway)
                },
                afterSaved = { stageDir.deleteRecursively() },
                discard = { files -> files.forEach(File::delete); stageDir.deleteRecursively() },
            )
            Log.i(TAG, "Joined ${inOrder.size} audio files to $bookId in ${(System.nanoTime() - started) / 1_000_000} ms")
            ImportResult.Success(bookId, book.title)
        } catch (e: IOException) {
            Log.w(TAG, "Joining the audio failed", e)
            if (isOutOfSpace(e)) ImportResult.NotEnoughSpace(0, freeSpaceBytes()) else ImportResult.Failed(null)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Joining the audio failed", e)
            ImportResult.Failed(null)
        }
    }

    /** Moves [from] (in the join's temporary folder) into [folder], under a name that isn't taken there. */
    private fun moveInto(folder: File, from: File): File {
        val to = File(folder, JoinSteps.freeName(folder, from.name))
        if (!from.renameTo(to)) throw IOException("Couldn't move ${from.name} into the book's folder")
        return to
    }

    /** An audiobook already in the Library with this title and author and about this length (Step 43), or null. */
    private suspend fun findAudiobookDuplicate(title: String, author: String, totalMs: Long?): BookEntity? {
        if (totalMs == null) return null
        return bookDao.withAudio().firstOrNull { other ->
            // Titles and authors first (free); a book's length is read from its files' headers only when they match
            AudioTagRules.sameAudiobook(title, author, 0, other.title, other.author, 0) &&
                AudioTagRules.sameAudiobook(title, author, totalMs, other.title, other.author, lengthOf(other))
        }
    }

    private fun lengthOf(book: BookEntity): Long? =
        book.audioPaths.map { lengthMs(Uri.fromFile(File(filesDir, it))) }.takeIf { it.all { ms -> ms != null } }?.sumOf { it!! }

    private fun String.oneLine(): String = replace('\n', ' ').replace('\r', ' ')

    // ---------------------------------------------------------------- helpers

    /** One audio file's own tags (all null if they can't be read). Reads only the file's header, never decodes it. */
    private fun readTags(uri: Uri, fileName: String): AudioTags = try {
        withRetriever(uri) {
            AudioTags(
                fileName = fileName,
                album = extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                albumArtist = extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                artist = extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?: extractMetadata(MediaMetadataRetriever.METADATA_KEY_AUTHOR),
                title = extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE),
                track = extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER),
            )
        }
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't read the tags of $fileName", e)
        AudioTags(fileName)
    }

    /** The first picture embedded in these audio files (ID3 APIC / an M4B cover atom), saved as the cover; null if none. */
    private fun audioCover(uris: List<Uri>, folder: File): String? {
        for (uri in uris) {
            val picture = try {
                withRetriever(uri) { embeddedPicture }
            } catch (e: Exception) {
                null
            } ?: continue
            val name = "cover.${AudioTagRules.pictureExtension(picture)}"
            return try {
                File(folder, name).writeBytes(picture)
                name
            } catch (e: IOException) {
                Log.w(TAG, "Couldn't save the audio's cover", e)
                null
            }
        }
        return null
    }

    private inline fun <T> withRetriever(uri: Uri, read: MediaMetadataRetriever.() -> T): T {
        val retriever = MediaMetadataRetriever()
        try {
            if (uri.scheme == ContentResolver.SCHEME_FILE) retriever.setDataSource(uri.path) else retriever.setDataSource(appContext, uri)
            return retriever.read()
        } finally {
            retriever.release()
        }
    }

    /** Copies the cover picture out of the EPUB. Returns its file name, or null if that didn't work (no cover then). */
    private fun extractCover(epubFile: File, pathInEpub: String, folder: File): String? {
        val ext = ImportRules.extensionOf(pathInEpub).takeIf { it in COVER_EXTENSIONS } ?: "img"
        val name = "cover.$ext"
        return try {
            EpubFile.open(epubFile).use { epub -> File(folder, name).outputStream().use { epub.copyEntry(pathInEpub, it) } }
            name
        } catch (e: IOException) {
            Log.w(TAG, "Couldn't extract the cover $pathInEpub", e)
            File(folder, name).delete()
            null
        }
    }

    /** Name, size and type of a picked file (null if we can't even open it). */
    private fun describe(uri: Uri): PickedFile? {
        if (uri.scheme == ContentResolver.SCHEME_FILE) { // plain files (used by tests)
            val file = File(uri.path ?: return null)
            return if (file.exists()) PickedFile(file.name, file.length(), null) else null
        }
        return try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (!c.moveToFirst()) return null
                val nameIndex = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = c.getColumnIndex(OpenableColumns.SIZE)
                val name = if (nameIndex >= 0) c.getString(nameIndex) else null
                val size = if (sizeIndex >= 0 && !c.isNull(sizeIndex)) c.getLong(sizeIndex) else null
                PickedFile(name ?: uri.lastPathSegment ?: "file", size, resolver.getType(uri))
            }
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't describe $uri", e)
            null
        }
    }

    /** Streams one picked file into [target]. Returns false if the source couldn't be opened. */
    private suspend fun copyFile(source: Uri, target: File, onCopied: (Long) -> Unit): Boolean {
        val input = resolver.openInputStream(source) ?: return false
        input.use { inp ->
            target.outputStream().use { out ->
                copyStream(inp, out, digest = null, onCopied = onCopied)
                out.fd.sync() // make sure the bytes are really on the storage, not just in a cache
            }
        }
        return true
    }

    /** The chunk-by-chunk copy loop used for every file. Stops quickly if the user taps Cancel. */
    private suspend fun copyStream(input: InputStream, out: OutputStream, digest: MessageDigest?, onCopied: (Long) -> Unit) {
        val buffer = ByteArray(BUFFER_BYTES)
        var copied = 0L
        var lastReported = -1L
        onCopied(0)
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            digest?.update(buffer, 0, n)
            copied += n
            if (copied - lastReported >= REPORT_EVERY_BYTES) {
                onCopied(copied)
                lastReported = copied
            }
        }
        onCopied(copied)
    }

    /**
     * Copies the temporary EPUB into the book's folder, then deletes the temporary one.
     * (Not a plain "move": Android labels files in the cache folder as cache, and a moved file would keep
     * that label and be counted as cache in Settings. EPUBs are small, so copying costs almost nothing.)
     */
    private fun moveOutOfCache(from: File, to: File) {
        from.copyTo(to, overwrite = true)
        from.delete()
    }

    private fun audioExtensionFor(file: PickedFile): String {
        val ext = ImportRules.extensionOf(file.name)
        return when {
            ext in setOf("mp3", "m4a", "m4b") -> ext
            file.mimeType?.lowercase() in setOf("audio/mpeg", "audio/mp3") -> "mp3"
            else -> "m4a"
        }
    }

    private fun freeSpaceBytes(): Long = StatFs(filesDir.path).availableBytes

    private fun isOutOfSpace(e: IOException): Boolean {
        val text = generateSequence<Throwable>(e) { it.cause }.joinToString(" ") { it.message.orEmpty() }
        return "ENOSPC" in text || "No space left" in text
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    companion object {
        private const val TAG = "BookImporter"
        const val BOOKS_FOLDER = "books"
        const val EPUB_FILE_NAME = "book.epub"
        private const val TEMP_FOLDER = "import"
        private const val PARTIAL_SUFFIX = ".partial"
        /** A join's temporary folder inside the book's folder (Step 43). */
        private const val JOIN_FOLDER = ".join-partial"
        private const val BUFFER_BYTES = 256 * 1024
        private const val REPORT_EVERY_BYTES = 2L * 1024 * 1024
        private val COVER_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp")
    }
}
