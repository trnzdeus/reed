package com.trnzdeus.reed.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * One bookmark: a sentence of a book (its page = spine index, and its number on that page), and when it was made.
 * A sentence is bookmarked at most once (the unique index). Removing the book removes its bookmarks.
 */
@Entity(
    tableName = "bookmarks",
    indices = [Index(value = ["book_id", "chapter", "sentence"], unique = true)],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE)],
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "book_id") val bookId: String,
    val chapter: Int,
    val sentence: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Dao
interface BookmarkDao {

    /** A book's bookmarks in reading order, kept up to date. */
    @Query("SELECT * FROM bookmarks WHERE book_id = :bookId ORDER BY chapter, sentence")
    fun observe(bookId: String): Flow<List<BookmarkEntity>>

    /** Adds a bookmark; a sentence that's already bookmarked is left as it is. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE book_id = :bookId AND chapter = :chapter AND sentence = :sentence")
    suspend fun delete(bookId: String, chapter: Int, sentence: Int)

    @Query("SELECT * FROM bookmarks WHERE book_id = :bookId AND chapter = :chapter AND sentence = :sentence")
    suspend fun find(bookId: String, chapter: Int, sentence: Int): BookmarkEntity?
}
