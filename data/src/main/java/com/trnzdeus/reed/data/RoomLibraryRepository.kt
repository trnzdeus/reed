package com.trnzdeus.reed.data

import com.trnzdeus.reed.data.db.BookDao
import com.trnzdeus.reed.data.db.BookEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** The real library: books come from the Room database. */
class RoomLibraryRepository(private val bookDao: BookDao) : LibraryRepository {

    override fun books(): Flow<List<Book>> =
        bookDao.observeAll().map { rows -> rows.map { it.toBook() } }
}

/** Database row → the smaller book the screens use. */
internal fun BookEntity.toBook(): Book = Book(
    id = id,
    title = title,
    author = author,
    progress = progress.coerceIn(0f, 1f), // never let a bad value in the database crash the screen
)
