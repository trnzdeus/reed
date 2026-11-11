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
 * One highlight (with its note, if any). Both ends are kept as TEXT places, never screen places: a sentence (page =
 * spine index, and its number on that page) and a character offset inside that sentence. The end is not included, so
 * its offset can equal the sentence's length. Removing the book removes its highlights.
 */
@Entity(
    tableName = "highlights",
    indices = [Index("book_id")],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE)],
)
data class HighlightEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "book_id") val bookId: String,
    @ColumnInfo(name = "start_chapter") val startChapter: Int,
    @ColumnInfo(name = "start_sentence") val startSentence: Int,
    @ColumnInfo(name = "start_offset") val startOffset: Int,
    @ColumnInfo(name = "end_chapter") val endChapter: Int,
    @ColumnInfo(name = "end_sentence") val endSentence: Int,
    @ColumnInfo(name = "end_offset") val endOffset: Int,
    val note: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Dao
interface HighlightDao {

    /** A book's highlights in reading order, kept up to date. */
    @Query("SELECT * FROM highlights WHERE book_id = :bookId ORDER BY start_chapter, start_sentence, start_offset")
    fun observe(bookId: String): Flow<List<HighlightEntity>>

    /** Inserts (a highlight put back by Undo keeps its old id). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(highlight: HighlightEntity): Long

    @Query("DELETE FROM highlights WHERE book_id = :bookId AND id IN (:ids)")
    suspend fun delete(bookId: String, ids: List<Long>)

    @Query("UPDATE highlights SET note = :note, updated_at = :at WHERE book_id = :bookId AND id = :id")
    suspend fun setNote(bookId: String, id: Long, note: String?, at: Long)

    /** Removes [removeIds] and adds [add] in one go (all or nothing); returns the new rows' ids. */
    @Transaction
    suspend fun replace(bookId: String, removeIds: List<Long>, add: List<HighlightEntity>): List<Long> {
        if (removeIds.isNotEmpty()) delete(bookId, removeIds)
        return add.map { insert(it) }
    }
}
