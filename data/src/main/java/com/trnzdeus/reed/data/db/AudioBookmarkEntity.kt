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
 * One bookmark at an audio time (Step 42b): for a book with no text to point at (an audiobook-only book). The time is
 * whole-book audio time in ms, like the sync map's, so pairing the ebook later (Step 43) can turn it into a sentence
 * bookmark through the sync map. Removing the book removes its audio bookmarks.
 */
@Entity(
    tableName = "audio_bookmarks",
    indices = [Index(value = ["book_id", "position_ms"], unique = true)],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE)],
)
data class AudioBookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "book_id") val bookId: String,
    @ColumnInfo(name = "position_ms") val positionMs: Long,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Dao
interface AudioBookmarkDao {

    /** A book's audio bookmarks in listening order, kept up to date. */
    @Query("SELECT * FROM audio_bookmarks WHERE book_id = :bookId ORDER BY position_ms")
    fun observe(bookId: String): Flow<List<AudioBookmarkEntity>>

    /** Adds one; the same time twice is left as it is. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(bookmark: AudioBookmarkEntity)

    @Query("DELETE FROM audio_bookmarks WHERE book_id = :bookId AND position_ms = :positionMs")
    suspend fun delete(bookId: String, positionMs: Long)

    @Query("SELECT * FROM audio_bookmarks WHERE book_id = :bookId AND position_ms = :positionMs")
    suspend fun find(bookId: String, positionMs: Long): AudioBookmarkEntity?
}
