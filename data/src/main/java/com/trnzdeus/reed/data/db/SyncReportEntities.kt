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
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * W10, version 33: one sync problem report (docs/plan-sync-reports.md, design.md "Sync problem reports").
 * No foreign key on purpose: a report stays until the reader deletes it, even after its book was removed (the book's own
 * title is copied into [bookTitle] for that case). Sentence IDs and audio times only; [note] is what the reader typed.
 */
@Entity(tableName = "sync_reports", indices = [Index("book_id")])
data class SyncReportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "book_id") val bookId: String,
    /** The book's own title (shown in Settings; fine to export: it's not text from inside the book). */
    @ColumnInfo(name = "book_title") val bookTitle: String,
    /** The reported chapter: its index in the book's sections (as the Chapters panel lists them). */
    val section: Int,
    /** The audio chapter paired with it when reported (null = none). */
    @ColumnInfo(name = "audio_chapter") val audioChapter: Int?,
    /** Whole-book audio ms when reported (null = the book wasn't playing / loaded). */
    @ColumnInfo(name = "audio_ms") val audioMs: Long?,
    /** The sentence the page / highlight was on when reported (file index + sentence index). */
    @ColumnInfo(name = "sentence_chapter") val sentenceChapter: Int?,
    val sentence: Int?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    /** ahead / behind / wrong_text / other (SyncReportChoice). */
    val choice: String,
    val note: String,
    /** What Reed tried, comma-separated step codes in order (listen, repair, resync, tap). */
    val tried: String,
    /** Re-paired from / to which section (null = not re-paired). */
    @ColumnInfo(name = "repaired_from") val repairedFrom: Int?,
    @ColumnInfo(name = "repaired_to") val repairedTo: Int?,
    /** How many sentence starts the re-sync moved by more than 50 ms (null = no re-sync finished). */
    @ColumnInfo(name = "starts_moved") val startsMoved: Int?,
    /** How the fix ended (SyncReportOutcome code; null = still running or cancelled before the end). */
    val outcome: String?,
    /** fixed / still_wrong / exported / trying (SyncReportStatus). */
    val status: String,
)

/**
 * W10, version 33: one detailed sync log entry (only for books whose detailed logging is on). [data] holds numbers only:
 * "key=value" pairs joined with ";" whose keys are fixed names in Reed's code and whose values are numbers (see
 * SyncLog.Event: the type has no place for text). No foreign key: the log stays with its reports.
 */
@Entity(tableName = "sync_log", indices = [Index(value = ["book_id", "id"])])
data class SyncLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "book_id") val bookId: String,
    @ColumnInfo(name = "at_ms") val atMs: Long,
    val kind: String,
    val data: String,
    /** About how much room the entry takes, for the 20 MB cap per book. */
    val bytes: Int,
)

/** W10, version 33: a book's detailed logging switch (a row = on, until [untilMs]). Removing the book removes it. */
@Entity(
    tableName = "sync_logging",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE)],
)
data class SyncLoggingEntity(
    @PrimaryKey @ColumnInfo(name = "book_id") val bookId: String,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "until_ms") val untilMs: Long,
    /** The report that turned it on (null = switched on by hand); marking that report fixed turns logging off. */
    @ColumnInfo(name = "report_id") val reportId: Long?,
)

/** Size of one book's log, for the cap. */
data class SyncLogSize(val entries: Int, val bytes: Long)

@Dao
interface SyncReportDao {
    @Insert
    suspend fun insertReport(report: SyncReportEntity): Long

    @Upsert
    suspend fun upsertReport(report: SyncReportEntity)

    @Query("SELECT * FROM sync_reports WHERE id = :id")
    suspend fun report(id: Long): SyncReportEntity?

    @Query("SELECT * FROM sync_reports ORDER BY created_at DESC, id DESC")
    fun observeReports(): Flow<List<SyncReportEntity>>

    @Query("SELECT * FROM sync_reports ORDER BY created_at DESC, id DESC")
    suspend fun reports(): List<SyncReportEntity>

    @Query("DELETE FROM sync_reports WHERE id = :id")
    suspend fun deleteReport(id: Long)

    @Insert
    suspend fun insertLog(entry: SyncLogEntity): Long

    @Query("SELECT * FROM sync_log WHERE book_id = :bookId ORDER BY id")
    suspend fun log(bookId: String): List<SyncLogEntity>

    @Query("SELECT COUNT(*) AS entries, COALESCE(SUM(bytes), 0) AS bytes FROM sync_log WHERE book_id = :bookId")
    suspend fun logSize(bookId: String): SyncLogSize

    /** The oldest [limit] entries' ids and sizes, for dropping the oldest when over the cap. */
    @Query("SELECT * FROM sync_log WHERE book_id = :bookId ORDER BY id LIMIT :limit")
    suspend fun oldestLog(bookId: String, limit: Int): List<SyncLogEntity>

    @Query("DELETE FROM sync_log WHERE book_id = :bookId AND id <= :upToId")
    suspend fun deleteLogUpTo(bookId: String, upToId: Long)

    @Query("DELETE FROM sync_log WHERE book_id = :bookId")
    suspend fun deleteLog(bookId: String)

    @Query("SELECT * FROM sync_logging")
    fun observeLogging(): Flow<List<SyncLoggingEntity>>

    @Query("SELECT * FROM sync_logging")
    suspend fun loggingAll(): List<SyncLoggingEntity>

    @Query("SELECT * FROM sync_logging WHERE book_id = :bookId")
    suspend fun logging(bookId: String): SyncLoggingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setLogging(row: SyncLoggingEntity)

    @Query("DELETE FROM sync_logging WHERE book_id = :bookId")
    suspend fun stopLogging(bookId: String)
}
