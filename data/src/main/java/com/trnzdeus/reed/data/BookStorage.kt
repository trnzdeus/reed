package com.trnzdeus.reed.data

import com.trnzdeus.reed.data.db.BookDao
import com.trnzdeus.reed.data.importing.BookImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Removes a book for good: its rows in the database and Reed's own copies of its files. (The user's original files,
 * e.g. in Downloads, were only ever copied from, and are never touched.)
 *
 * Where a book lives: `books/<id>/` in the app's private folder (the EPUB, the audio, the cover) and the pictures
 * taken out of the EPUB in `cacheDir/epub-images/<id>/`.
 *
 * Removing happens in three steps, so a phone switched off half-way never leaves a half-removed book behind:
 * 1. a marker file `.removing` is written in the book's folder (the decision is now on disk);
 * 2. the database rows go, in one transaction;
 * 3. the folders go.
 * At the next start [finishInterruptedRemovals] completes any folder that has the marker. A folder WITHOUT the marker
 * is never deleted by this class, whatever the database says: a damaged or empty database can't make it delete books.
 */
class BookStorage(
    private val bookDao: BookDao,
    filesDir: File,
    private val cacheDir: File,
) {
    private val booksDir = File(filesDir, BookImporter.BOOKS_FOLDER)

    /** How much space Reed's copies of the book take (bytes); 0 if there's no folder. */
    suspend fun sizeOf(bookId: String): Long = withContext(Dispatchers.IO) {
        folderOf(bookId)?.walkBottomUp()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
    }

    /** Deletes everything belonging to [bookId]. Does nothing for an id that isn't a plain folder name. */
    suspend fun remove(bookId: String) = withContext(Dispatchers.IO) {
        val folder = folderOf(bookId) ?: return@withContext
        if (folder.isDirectory) File(folder, MARKER).writeText("") // step 1: decided
        bookDao.removeEverything(bookId) // step 2
        deleteFolders(bookId, folder) // step 3
    }

    /** Completes removals cut short last time (folders that carry the marker). */
    suspend fun finishInterruptedRemovals() = withContext(Dispatchers.IO) {
        booksDir.listFiles { f -> f.isDirectory && File(f, MARKER).exists() }?.forEach { folder ->
            val id = folder.name
            if (folderOf(id) == null) return@forEach
            bookDao.removeEverything(id)
            deleteFolders(id, folder)
        }
    }

    private fun deleteFolders(bookId: String, folder: File) {
        folder.deleteRecursively()
        safeChild(File(cacheDir, IMAGES_FOLDER), bookId)?.deleteRecursively()
    }

    /** The book's folder, or null if [bookId] could point anywhere other than straight inside `books/`. */
    private fun folderOf(bookId: String): File? = safeChild(booksDir, bookId)

    private fun safeChild(parent: File, name: String): File? {
        if (!isPlainName(name)) return null
        val child = File(parent, name)
        return child.takeIf { it.canonicalFile.parentFile == parent.canonicalFile }
    }

    companion object {
        const val MARKER = ".removing"
        const val IMAGES_FOLDER = "epub-images"

        /** A single folder name: not blank, no path separators, not "." or "..". */
        fun isPlainName(name: String): Boolean =
            name.isNotBlank() && '/' !in name && '\\' !in name && name != "." && name != ".." && !name.startsWith(".")
    }
}
