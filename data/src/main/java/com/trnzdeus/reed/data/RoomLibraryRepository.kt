package com.trnzdeus.reed.data

import com.trnzdeus.reed.data.db.BookDao
import com.trnzdeus.reed.data.db.BookEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File

/**
 * The real library: books come from the Room database.
 * @param filesDir the app's private folder; the database stores paths relative to it.
 */
class RoomLibraryRepository(
    private val bookDao: BookDao,
    private val filesDir: File,
) : LibraryRepository {

    override fun books(): Flow<List<Book>> =
        bookDao.observeAll().map { rows -> rows.map { it.toBook(filesDir) } }

    override suspend fun bookForReading(bookId: String): ReadableBook? =
        bookDao.getById(bookId)?.let { ReadableBook(it.id, it.title, File(filesDir, it.epubPath)) }
}

/** Database row → the smaller book the screens use. */
internal fun BookEntity.toBook(filesDir: File): Book = Book(
    id = id,
    title = title,
    author = author,
    progress = progress.coerceIn(0f, 1f), // never let a bad value in the database crash the screen
    coverImagePath = coverPath?.let { File(filesDir, it).path },
)
