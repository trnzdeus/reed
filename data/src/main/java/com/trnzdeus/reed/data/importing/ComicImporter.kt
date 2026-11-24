package com.trnzdeus.reed.data.importing

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import com.trnzdeus.reed.data.comics.ComicFormat
import com.trnzdeus.reed.data.comics.ComicInfo
import com.trnzdeus.reed.data.comics.ComicPageWriter
import com.trnzdeus.reed.data.comics.ComicPages
import com.trnzdeus.reed.data.comics.ComicTitle
import com.trnzdeus.reed.data.comics.NoPagesException
import com.trnzdeus.reed.data.comics.PageSource
import com.trnzdeus.reed.data.comics.WrittenPages
import com.trnzdeus.reed.data.db.BookDao
import com.trnzdeus.reed.data.db.BookEntity
import com.trnzdeus.reed.data.db.ComicBookmarkDao
import com.trnzdeus.reed.data.db.ComicBookmarkEntity
import com.trnzdeus.reed.data.db.ComicPageDao
import com.trnzdeus.reed.data.db.ComicPageEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipFile

/** What was picked in the Comic row (Step 48): files (a CBZ, or several pictures), or a whole folder. */
sealed interface ComicPick {
    data class Files(val uris: List<Uri>) : ComicPick
    data class Folder(val treeUri: Uri) : ComicPick
}

/** A comic checked in step 1 and waiting for "Add to Library" (Step 48). */
class PreparedComic internal constructor(
    /** For the row: "harbour.cbz", "24 pictures", or the folder's name. */
    val label: String,
    val title: String,
    val pageCount: Int,
    internal val cbz: File?,
    internal val cbzSha256: String?,
    internal val pictures: List<Pair<String, Uri>>,
    internal val bytes: Long,
    /** The comic's ComicInfo.xml, if it has a readable one (Step 48b): title, writer, direction, cover, page names. */
    val info: ComicInfo? = null,
)

/** Step 1's answer for a picked comic. */
sealed interface ComicPrepareResult {
    data class Ready(val comic: PreparedComic) : ComicPrepareResult
    /** CBR, CB7, CBT or PDF: coming in Steps 49 and 50. */
    data class ComingSoon(val format: ComicFormat) : ComicPrepareResult
    data class NoPictures(val name: String?) : ComicPrepareResult
    data class AlreadyInLibrary(val title: String) : ComicPrepareResult
    data class Unreadable(val name: String?) : ComicPrepareResult
}

/**
 * Imports comics (Step 48, design.md "Comics"), in the same two steps as books:
 *  1. [prepare]: a CBZ is copied to a temporary place (its fingerprint computed on the way), its pages counted and the
 *     Library checked for it; pictures and folders are listed by name.
 *  2. [import]: every page is copied into "books/<id>.partial/pages/0001.jpg…" ([ComicPageWriter]: natural order, junk
 *     skipped, each page's size read from its header), page 1 becomes a small cover, then the folder is renamed and the
 *     book and its pages saved in one transaction. On any failure or cancel the partial files are deleted.
 */
class ComicImporter internal constructor(
    context: Context,
    private val bookDao: BookDao,
    private val pageDao: ComicPageDao,
    private val bookmarkDao: ComicBookmarkDao? = null,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val resolver: ContentResolver = context.contentResolver
    private val filesDir: File = context.filesDir
    private val booksDir: File get() = File(filesDir, BookImporter.BOOKS_FOLDER)
    private val tempDir: File = File(context.cacheDir, "import")

    suspend fun prepare(pick: ComicPick): ComicPrepareResult = withContext(Dispatchers.IO) {
        try {
            when (pick) {
                is ComicPick.Folder -> preparePictures(walkFolder(pick.treeUri), folderName(pick.treeUri))
                is ComicPick.Files -> {
                    val picked = pick.uris.map { uri -> uri to (describe(uri) ?: return@withContext ComicPrepareResult.Unreadable(null)) }
                    if (picked.size == 1) {
                        val (uri, f) = picked.single()
                        when (val format = ComicFormat.of(f.name, head(uri))) {
                            ComicFormat.CBZ -> prepareCbz(uri, f)
                            ComicFormat.PICTURE -> preparePictures(picked.map { (u, p) -> p.name to (u to p.sizeBytes) }, null)
                            ComicFormat.UNKNOWN -> ComicPrepareResult.NoPictures(f.name)
                            else -> ComicPrepareResult.ComingSoon(format)
                        }
                    } else {
                        // several files: the pictures among them (anything else is skipped like junk in an archive)
                        val notPictures = picked.map { (u, p) -> ComicFormat.of(p.name, head(u)) }.filter { it != ComicFormat.PICTURE }
                        notPictures.firstOrNull { it != ComicFormat.UNKNOWN && it != ComicFormat.CBZ }?.let { return@withContext ComicPrepareResult.ComingSoon(it) }
                        preparePictures(picked.map { (u, p) -> p.name to (u to p.sizeBytes) }, null)
                    }
                }
            }
        } catch (e: IOException) {
            Log.w(TAG, "Couldn't read the comic", e)
            ComicPrepareResult.Unreadable(null)
        } catch (e: SecurityException) {
            Log.w(TAG, "No access to the comic", e)
            ComicPrepareResult.Unreadable(null)
        }
    }

    private suspend fun prepareCbz(uri: Uri, f: PickedFile): ComicPrepareResult {
        tempDir.mkdirs()
        val temp = File(tempDir, "${UUID.randomUUID()}.cbz")
        var keep = false
        try {
            val sha = MessageDigest.getInstance("SHA-256")
            (resolver.openInputStream(uri) ?: return ComicPrepareResult.Unreadable(f.name)).use { input ->
                temp.outputStream().use { out ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        sha.update(buf, 0, n)
                    }
                }
            }
            val fingerprint = sha.digest().toHex()
            bookDao.findComicDuplicate(fingerprint)?.let { return ComicPrepareResult.AlreadyInLibrary(it.title) }
            var info: ComicInfo? = null
            val pages = ZipFile(temp).use { zip ->
                val entries = zip.entries().asSequence().filterNot { it.isDirectory }.toList()
                info = entries.firstOrNull { it.name.substringAfterLast('/').equals(COMIC_INFO, ignoreCase = true) && it.size in 0..ComicInfo.MAX_BYTES }
                    ?.let { e -> runCatching { zip.getInputStream(e).use { it.readBytes() } }.getOrNull() }
                    ?.let(ComicInfo::parse)
                ComicPages.order(entries.map { it.name }).size
            }
            if (pages == 0) return ComicPrepareResult.NoPictures(f.name)
            keep = true
            logInfo(f.name, info)
            return ComicPrepareResult.Ready(
                PreparedComic(f.name, info?.displayTitle ?: ComicTitle.fromName(f.name), pages, temp, fingerprint, emptyList(), temp.length(), info),
            )
        } catch (e: java.util.zip.ZipException) {
            Log.i(TAG, "Not a readable CBZ: ${f.name}", e)
            return ComicPrepareResult.Unreadable(f.name)
        } finally {
            if (!keep) temp.delete()
        }
    }

    private fun preparePictures(files: List<Pair<String, Pair<Uri, Long?>>>, folder: String?): ComicPrepareResult {
        val byName = files.toMap()
        val ordered = ComicPages.order(files.map { it.first })
        if (ordered.isEmpty()) return ComicPrepareResult.NoPictures(folder ?: files.firstOrNull()?.first)
        val pictures = ordered.map { it to byName.getValue(it).first }
        // a ComicInfo.xml at the top of the folder (or among the picked files)
        val info = files.firstOrNull { (name, f) -> name.equals(COMIC_INFO, ignoreCase = true) && (f.second ?: 0L) <= ComicInfo.MAX_BYTES }
            ?.let { (_, f) -> readSmall(f.first) }
            ?.let(ComicInfo::parse)
        logInfo(folder ?: "pictures", info)
        val title = info?.displayTitle
            ?: folder?.let(ComicTitle::fromName)
            ?: ComicTitle.fromPictures(ordered.map { it.substringAfterLast('/') })
        return ComicPrepareResult.Ready(
            PreparedComic(folder ?: "${ordered.size} pictures", title, ordered.size, null, null, pictures, ordered.sumOf { byName.getValue(it).second ?: 0L }, info),
        )
    }

    /** The user cancelled after step 1: throw the temporary CBZ away. */
    fun discard(comic: PreparedComic) {
        comic.cbz?.delete()
    }

    /** Step 2: copies the pages in and saves the comic. [onProgress] gets (pages done, pages). */
    suspend fun import(comic: PreparedComic, onProgress: (Int, Int) -> Unit = { _, _ -> }): ImportResult = withContext(Dispatchers.IO) {
        val bookId = UUID.randomUUID().toString()
        val partialDir = File(booksDir, "$bookId.partial")
        val finalDir = File(booksDir, bookId)
        val job = currentCoroutineContext()[Job]
        var saved = false
        try {
            val free = StatFs(filesDir.path).availableBytes
            if (!ImportRules.hasEnoughSpace(comic.bytes, free)) return@withContext ImportResult.NotEnoughSpace(comic.bytes, free)
            if (!partialDir.mkdirs()) return@withContext ImportResult.Failed(null)
            val progress: (Int, Int) -> Unit = { done, total -> job?.ensureActive(); onProgress(done, total) }
            val written: WrittenPages = if (comic.cbz != null) {
                ComicPageWriter.writeCbz(comic.cbz, partialDir, progress)
            } else {
                val sources = comic.pictures.map { (name, uri) -> PageSource(name) { resolver.openInputStream(uri) ?: throw IOException("Can't open $name") } }
                ComicPageWriter.write(sources, File(partialDir, ComicPageWriter.PAGES_FOLDER), progress)
            }
            val fingerprint = comic.cbzSha256 ?: written.sha256
            if (written.skipped > 0) Log.i(TAG, "Skipped ${written.skipped} pictures that couldn't be shown")
            val info = comic.info
            // ComicInfo's Image="n" counts the pictures before any unreadable one was skipped
            val pageOf = written.pages.withIndex().associate { (i, p) -> p.sourceIndex to i }
            val coverPage = info?.frontCover?.let(pageOf::get) ?: 0
            val cover = makeCover(written.pages[coverPage].file, File(partialDir, COVER_NAME))

            bookDao.findComicDuplicate(fingerprint)?.let { return@withContext ImportResult.AlreadyInLibrary(it.title) }
            if (!partialDir.renameTo(finalDir)) return@withContext ImportResult.Failed(null)
            val base = "${BookImporter.BOOKS_FOLDER}/$bookId"
            val labels = info?.bookmarks.orEmpty().mapNotNull { (image, name) -> pageOf[image]?.let { it to name } }.toMap()
            val pages = written.pages.mapIndexed { i, p ->
                ComicPageEntity(bookId, i, "$base/${ComicPageWriter.PAGES_FOLDER}/${p.file.name}", p.width, p.height, labels[i])
            }
            // a ComicInfo Bookmark is a bookmarked page: those pages start in the Bookmarks tab
            val bookmarks = labels.keys.sorted().map { ComicBookmarkEntity(bookId, it, now()) }
            bookDao.insertComic(
                BookEntity(
                    id = bookId,
                    title = comic.title,
                    author = info?.writer.orEmpty(),
                    coverPath = if (cover) "$base/$COVER_NAME" else null,
                    epubPath = null,
                    audioPaths = emptyList(),
                    progress = 0f,
                    addedAt = now(),
                    pageCount = pages.size,
                    comicSha256 = fingerprint,
                    comicDirection = if (info?.rightToLeft == true) "RTL" else null,
                    comicCoverPage = coverPage,
                ),
                pages,
                pageDao,
                bookmarks,
                bookmarkDao,
            )
            saved = true
            Log.i(TAG, "Imported comic \"${comic.title}\": ${pages.size} pages, ${written.skipped} skipped")
            ImportResult.Success(bookId, comic.title)
        } catch (e: NoPagesException) {
            ImportResult.Failed(comic.label)
        } catch (e: IOException) {
            Log.w(TAG, "Comic import failed", e)
            ImportResult.Failed(null)
        } finally {
            comic.cbz?.delete()
            if (!saved) {
                partialDir.deleteRecursively()
                finalDir.deleteRecursively()
            }
        }
    }

    /** Page 1, decoded small (about [COVER_WIDTH] px wide, never at full size) and saved as the cover. */
    private fun makeCover(page: File, target: File): Boolean = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(page.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= COVER_WIDTH) sample *= 2
        val bitmap = BitmapFactory.decodeFile(page.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IOException("Couldn't decode page 1")
        val scaled = if (bitmap.width > COVER_WIDTH) {
            Bitmap.createScaledBitmap(bitmap, COVER_WIDTH, (bitmap.height.toLong() * COVER_WIDTH / bitmap.width).toInt().coerceAtLeast(1), true)
        } else bitmap
        target.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        if (scaled !== bitmap) scaled.recycle()
        bitmap.recycle()
        true
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't make the cover", e)
        target.delete()
        false
    }

    /** Every file under a picked folder, as "sub/folder/name.jpg" → (uri, size); subfolders included. */
    private fun walkFolder(tree: Uri): List<Pair<String, Pair<Uri, Long?>>> {
        val out = mutableListOf<Pair<String, Pair<Uri, Long?>>>()
        fun walk(docId: String, prefix: String, depth: Int) {
            if (depth > 4 || out.size > ComicPageWriter.MAX_PAGES * 2) return
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE)
            resolver.query(children, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    val name = c.getString(1) ?: continue
                    val size = if (c.isNull(3)) null else c.getLong(3)
                    if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) walk(id, "$prefix$name/", depth + 1)
                    else out += "$prefix$name" to (DocumentsContract.buildDocumentUriUsingTree(tree, id) to size)
                }
            }
        }
        walk(DocumentsContract.getTreeDocumentId(tree), "", 0)
        return out
    }

    private fun folderName(tree: Uri): String? = try {
        val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        resolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    } catch (e: Exception) {
        null
    }

    private fun head(uri: Uri): ByteArray = try {
        resolver.openInputStream(uri)?.use { input ->
            val buf = ByteArray(1024)
            var n = 0
            while (n < buf.size) { val r = input.read(buf, n, buf.size - n); if (r < 0) break; n += r }
            buf.copyOf(n)
        } ?: ByteArray(0)
    } catch (e: IOException) {
        ByteArray(0)
    }

    private fun describe(uri: Uri): PickedFile? {
        if (uri.scheme == ContentResolver.SCHEME_FILE) {
            val file = File(uri.path ?: return null)
            return if (file.exists()) PickedFile(file.name, file.length(), null) else null
        }
        return try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (!c.moveToFirst()) return null
                val name = c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let(c::getString)
                val size = c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !c.isNull(it) }?.let(c::getLong)
                PickedFile(name ?: uri.lastPathSegment ?: "file", size, resolver.getType(uri))
            }
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't describe $uri", e)
            null
        }
    }

    /** A small file's bytes (a ComicInfo.xml), or null if it can't be read or is too big. */
    private fun readSmall(uri: Uri): ByteArray? = try {
        resolver.openInputStream(uri)?.use { input ->
            val bytes = input.readNBytesCompat(ComicInfo.MAX_BYTES + 1)
            bytes.takeIf { it.size <= ComicInfo.MAX_BYTES }
        }
    } catch (e: Exception) {
        null
    }

    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (out.size() < max) {
            val n = read(buf, 0, minOf(buf.size, max - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun logInfo(name: String, info: ComicInfo?) {
        if (info != null) Log.i(TAG, "ComicInfo.xml in $name: \"${info.displayTitle}\", writer ${info.writer}, right to left ${info.rightToLeft}, cover ${info.frontCover}, ${info.bookmarks.size} named pages")
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    companion object {
        private const val TAG = "ComicImporter"
        const val COVER_NAME = "cover.jpg"
        private const val COMIC_INFO = "ComicInfo.xml"
        private const val COVER_WIDTH = 600
    }
}
