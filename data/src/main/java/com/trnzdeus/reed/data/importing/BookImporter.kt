package com.trnzdeus.reed.data.importing

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import android.util.Log
import com.trnzdeus.reed.data.db.BookDao
import com.trnzdeus.reed.data.db.BookEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Copies a chosen EPUB and its audio file(s) into Reed's private storage and adds the book to the database.
 *
 * Safety rules:
 * - Everything is checked (file types, free space) BEFORE anything is copied.
 * - Files are copied into a temporary "<id>.partial" folder. Only when every file has arrived is it renamed
 *   to its real name and the book saved. If anything goes wrong, or the user cancels, the partial folder is deleted.
 * - Files are streamed in small chunks, so a 1 GB audiobook never sits in memory.
 */
class BookImporter internal constructor(
    context: Context,
    private val bookDao: BookDao,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val resolver: ContentResolver = context.contentResolver
    private val filesDir: File = context.filesDir
    private val booksDir: File get() = File(filesDir, BOOKS_FOLDER)

    /** Quick look at the chosen EPUB (name + "is it really an EPUB?") before asking for the audio. */
    suspend fun checkEpub(uri: Uri): EpubCheck = withContext(Dispatchers.IO) {
        val file = describe(uri) ?: return@withContext EpubCheck.Unreadable(null)
        when {
            !ImportRules.isEpub(file.name, file.mimeType) -> EpubCheck.NotAnEpub(file.name)
            else -> when (startsLikeZip(uri)) {
                true -> EpubCheck.Ok(file)
                false -> EpubCheck.NotAnEpub(file.name)
                null -> EpubCheck.Unreadable(file.name)
            }
        }
    }

    /**
     * Imports one book. [onProgress] is called about every 1% (from a background thread).
     * If the calling coroutine is cancelled, the partial copy is removed and the cancellation passed on.
     */
    suspend fun import(
        epubUri: Uri,
        audioUris: List<Uri>,
        onProgress: (ImportProgress) -> Unit = {},
    ): ImportResult = withContext(Dispatchers.IO) {
        if (audioUris.isEmpty()) return@withContext ImportResult.NoAudioChosen

        // 1. Look at every file and check it, before copying anything
        val epub = describe(epubUri) ?: return@withContext ImportResult.Failed(null)
        if (!ImportRules.isEpub(epub.name, epub.mimeType) || startsLikeZip(epubUri) != true) {
            return@withContext ImportResult.NotAnEpub(epub.name)
        }
        val audio = audioUris.map { uri -> uri to (describe(uri) ?: return@withContext ImportResult.Failed(null)) }
        audio.firstOrNull { (_, f) -> !ImportRules.isSupportedAudio(f.name, f.mimeType) }?.let { (_, f) ->
            return@withContext ImportResult.UnsupportedAudio(f.name)
        }
        // Multi-file audiobooks: file order = chapter order, so sort the way people read numbers
        val audioInOrder = audio.sortedWith(compareBy(ImportRules.naturalOrder) { (_, f) -> f.name })

        // 2. Enough space? (Sizes the file app didn't tell us count as 0 here; running out later is still handled.)
        val neededBytes = (listOf(epub) + audioInOrder.map { it.second }).sumOf { it.sizeBytes ?: 0L }
        val freeBytes = freeSpaceBytes()
        if (!ImportRules.hasEnoughSpace(neededBytes, freeBytes)) {
            return@withContext ImportResult.NotEnoughSpace(neededBytes, freeBytes)
        }

        // 3. Copy into a temporary folder
        val bookId = UUID.randomUUID().toString()
        val partialDir = File(booksDir, "$bookId$PARTIAL_SUFFIX")
        val finalDir = File(booksDir, bookId)
        var saved = false
        try {
            if (!partialDir.mkdirs()) return@withContext ImportResult.Failed(null)

            val copies = mutableListOf<Triple<Uri, PickedFile, String>>() // (source, info, file name inside our folder)
            copies += Triple(epubUri, epub, EPUB_FILE_NAME)
            audioInOrder.forEachIndexed { index, (uri, f) ->
                copies += Triple(uri, f, "audio-%03d.%s".format(index + 1, audioExtensionFor(f)))
            }

            copies.forEachIndexed { index, (uri, info, targetName) ->
                val ok = copyFile(uri, File(partialDir, targetName)) { copied ->
                    onProgress(ImportProgress(info.name, index + 1, copies.size, copied, info.sizeBytes))
                }
                if (!ok) return@withContext ImportResult.Failed(info.name)
            }

            // 4. Everything arrived: give the folder its real name, then save the book
            if (!partialDir.renameTo(finalDir)) return@withContext ImportResult.Failed(null)
            val title = ImportRules.titleFromFileName(epub.name)
            bookDao.insert(
                BookEntity(
                    id = bookId,
                    title = title,
                    author = "", // read from inside the EPUB in the next step; the screen shows "Unknown author"
                    coverPath = null,
                    epubPath = "$BOOKS_FOLDER/$bookId/$EPUB_FILE_NAME",
                    audioPaths = copies.drop(1).map { (_, _, name) -> "$BOOKS_FOLDER/$bookId/$name" },
                    progress = 0f,
                    addedAt = now(),
                ),
            )
            saved = true
            ImportResult.Success(bookId, title)
        } catch (e: IOException) {
            Log.w(TAG, "Import failed", e)
            if (isOutOfSpace(e)) ImportResult.NotEnoughSpace(neededBytes, freeSpaceBytes()) else ImportResult.Failed(null)
        } finally {
            // Runs on success, failure AND cancel. Only keeps files if the book was saved.
            if (!saved) {
                partialDir.deleteRecursively()
                finalDir.deleteRecursively()
            }
        }
    }

    /** Deletes half-finished imports left behind if the app was closed mid-copy. */
    fun cleanUpUnfinishedImports() {
        booksDir.listFiles { f -> f.isDirectory && f.name.endsWith(PARTIAL_SUFFIX) }?.forEach { it.deleteRecursively() }
    }

    // ---- helpers ----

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

    /** true = starts with "PK" (a ZIP), false = doesn't, null = couldn't read it. */
    private fun startsLikeZip(uri: Uri): Boolean? = try {
        resolver.openInputStream(uri)?.use { input ->
            val header = ByteArray(4)
            val read = input.read(header)
            ImportRules.looksLikeZip(if (read > 0) header.copyOf(read) else ByteArray(0))
        }
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't read $uri", e)
        null
    }

    /** Streams one file in 256 KB chunks. Returns false if the source couldn't be opened. */
    private suspend fun copyFile(source: Uri, target: File, onCopied: (Long) -> Unit): Boolean {
        val input = resolver.openInputStream(source) ?: return false
        input.use { inp ->
            target.outputStream().use { out ->
                val buffer = ByteArray(BUFFER_BYTES)
                var copied = 0L
                var lastReported = -1L
                onCopied(0)
                while (true) {
                    currentCoroutineContext().ensureActive() // stops quickly if the user taps Cancel
                    val n = inp.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    copied += n
                    if (copied - lastReported >= REPORT_EVERY_BYTES) {
                        onCopied(copied)
                        lastReported = copied
                    }
                }
                out.fd.sync() // make sure the bytes are really on the storage, not just in a cache
                onCopied(copied)
            }
        }
        return true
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

    companion object {
        private const val TAG = "BookImporter"
        const val BOOKS_FOLDER = "books"
        const val EPUB_FILE_NAME = "book.epub"
        private const val PARTIAL_SUFFIX = ".partial"
        private const val BUFFER_BYTES = 256 * 1024
        private const val REPORT_EVERY_BYTES = 2L * 1024 * 1024
    }
}
