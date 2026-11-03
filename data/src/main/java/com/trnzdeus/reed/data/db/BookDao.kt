package com.trnzdeus.reed.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * DAO = "Data Access Object": the list of questions and changes we're allowed to send to the books table.
 * Room writes the real code for each function at build time, from the SQL in the @Query labels.
 */
@Dao
interface BookDao {

    /** All books, newest first. A Flow: it sends a fresh list automatically whenever the table changes. */
    @Query("SELECT * FROM books ORDER BY added_at DESC")
    fun observeAll(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun getById(id: String): BookEntity?

    @Query("SELECT COUNT(*) FROM books")
    suspend fun count(): Int

    /** Adds a book; if one with the same id already exists, it is replaced. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(book: BookEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(books: List<BookEntity>)
}
