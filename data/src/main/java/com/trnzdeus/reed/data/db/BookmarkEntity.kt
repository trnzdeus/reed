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
import androidx.room.Transaction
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
    /** The audio time (whole-book ms) it was made at, if it began as an audio bookmark (Step 43, version 25); else null. */
    @ColumnInfo(name = "from_audio_ms") val fromAudioMs: Long? = null,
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

    @Query("UPDATE bookmarks SET from_audio_ms = :ms WHERE book_id = :bookId AND chapter = :chapter AND sentence = :sentence AND from_audio_ms IS NULL")
    suspend fun keepAudioTime(bookId: String, chapter: Int, sentence: Int, ms: Long)

    @Query("DELETE FROM audio_bookmarks WHERE book_id = :bookId AND position_ms = :positionMs")
    suspend fun deleteAudioBookmark(bookId: String, positionMs: Long)

    /**
     * Step 43: audio bookmark [positionMs] becomes a bookmark on sentence [chapter]:[sentence], in one go: the sentence
     * bookmark is saved first (kept as it is if that sentence already was one; it then gets the time if it had none),
     * and only then is the audio bookmark deleted. If anything fails, neither changes.
     */
    @Transaction
    suspend fun convertAudioBookmark(bookId: String, positionMs: Long, createdAt: Long, chapter: Int, sentence: Int) {
        insert(BookmarkEntity(bookId = bookId, chapter = chapter, sentence = sentence, createdAt = createdAt, fromAudioMs = positionMs))
        keepAudioTime(bookId, chapter, sentence, positionMs)
        checkNotNull(find(bookId, chapter, sentence)) { "The sentence bookmark wasn't saved" }
        deleteAudioBookmark(bookId, positionMs)
    }
}
