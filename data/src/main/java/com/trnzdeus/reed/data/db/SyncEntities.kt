package com.trnzdeus.reed.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

/**
 * THE sync map (CLAUDE.md): for one sentence (its stable ID = chapter + sentence), where it starts in the audio, in ms of
 * AUDIO time (whole-book), never clock time. Table "sync_map", added in version 9.
 */
@Entity(
    tableName = "sync_map",
    primaryKeys = ["book_id", "chapter", "sentence"],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE)],
)
data class SyncMapEntity(
    @ColumnInfo(name = "book_id") val bookId: String,
    val chapter: Int,
    val sentence: Int,
    @ColumnInfo(name = "start_ms") val startMs: Long,
)

/**
 * One audio chapter that has been synced: when, by which version of the sync engine, and for which stretch of audio
 * (if the chapter finder later moves the chapter, its old sync no longer counts). Table "synced_chapters", version 9.
 */
@Entity(
    tableName = "synced_chapters",
    primaryKeys = ["book_id", "audio_chapter"],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE)],
)
data class SyncedChapterEntity(
    @ColumnInfo(name = "book_id") val bookId: String,
    /** The audio chapter's position (0 = the first). */
    @ColumnInfo(name = "audio_chapter") val audioChapter: Int,
    @ColumnInfo(name = "start_ms") val startMs: Long,
    @ColumnInfo(name = "end_ms") val endMs: Long,
    @ColumnInfo(name = "engine_version") val engineVersion: Int,
    @ColumnInfo(name = "synced_at") val syncedAt: Long,
    @ColumnInfo(name = "sentence_count") val sentenceCount: Int,
    /** How long measuring the loudness and aligning took, in ms (to keep an eye on speed). */
    @ColumnInfo(name = "loudness_ms") val loudnessMs: Long,
    @ColumnInfo(name = "align_ms") val alignMs: Long,
)

/**
 * A chapter you asked Reed to prepare ("Prepare…" in the Chapters panel) or to re-sync (Step 31). Deleted as soon as that
 * chapter is saved. Table "prepare_requests", version 12.
 */
@Entity(
    tableName = "prepare_requests",
    primaryKeys = ["book_id", "audio_chapter"],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE)],
)
data class PrepareRequestEntity(
    @ColumnInfo(name = "book_id") val bookId: String,
    @ColumnInfo(name = "audio_chapter") val audioChapter: Int,
    /** true = sync it again even though it's synced (the old sync is used until the new one is saved). */
    val resync: Boolean,
)

@Dao
interface SyncDao {

    @Query("SELECT * FROM synced_chapters WHERE book_id = :bookId AND audio_chapter = :audioChapter")
    suspend fun syncedChapter(bookId: String, audioChapter: Int): SyncedChapterEntity?

    @Query("SELECT * FROM synced_chapters WHERE book_id = :bookId ORDER BY audio_chapter")
    suspend fun syncedChapters(bookId: String): List<SyncedChapterEntity>

    /** The most recently synced chapters of all books (their timings show how fast this phone syncs). */
    @Query("SELECT * FROM synced_chapters ORDER BY synced_at DESC LIMIT :limit")
    suspend fun latestSynced(limit: Int): List<SyncedChapterEntity>

    @Query("SELECT * FROM prepare_requests WHERE book_id = :bookId ORDER BY audio_chapter")
    suspend fun requests(bookId: String): List<PrepareRequestEntity>

    @Query("SELECT * FROM prepare_requests WHERE book_id = :bookId ORDER BY audio_chapter")
    fun observeRequests(bookId: String): kotlinx.coroutines.flow.Flow<List<PrepareRequestEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRequests(requests: List<PrepareRequestEntity>)

    @Query("DELETE FROM prepare_requests WHERE book_id = :bookId AND audio_chapter = :audioChapter")
    suspend fun deleteRequest(bookId: String, audioChapter: Int)

    @Query(
        "SELECT * FROM sync_map WHERE book_id = :bookId AND chapter BETWEEN :firstChapter AND :lastChapter ORDER BY chapter, sentence",
    )
    suspend fun sentenceStarts(bookId: String, firstChapter: Int, lastChapter: Int): List<SyncMapEntity>

    @Query("DELETE FROM sync_map WHERE book_id = :bookId AND chapter BETWEEN :firstChapter AND :lastChapter")
    suspend fun deleteStarts(bookId: String, firstChapter: Int, lastChapter: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStarts(starts: List<SyncMapEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChapter(chapter: SyncedChapterEntity)

    /** Saves one chapter's sync in one go (all or nothing), replacing what was there for those pages. */
    @Transaction
    suspend fun saveChapter(chapter: SyncedChapterEntity, firstPage: Int, lastPage: Int, starts: List<SyncMapEntity>) {
        deleteStarts(chapter.bookId, firstPage, lastPage)
        insertStarts(starts)
        upsertChapter(chapter)
    }
}
