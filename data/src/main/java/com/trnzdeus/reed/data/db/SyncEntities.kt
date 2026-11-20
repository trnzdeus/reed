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
 * Step 40c: where a clause inside a sentence starts (after a ; or :), in the same audio time as the sync map. Extra time
 * points only: a sentence's ID and start stay in [SyncMapEntity]; the eye-flow sweep and the Narrator chip use these as
 * anchors inside long sentences. [charStart] = where the clause begins in the sentence's text. Table "sync_clauses",
 * version 20.
 */
@Entity(
    tableName = "sync_clauses",
    primaryKeys = ["book_id", "chapter", "sentence", "char_start"],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("book_id")],
)
data class SyncClauseEntity(
    @ColumnInfo(name = "book_id") val bookId: String,
    val chapter: Int,
    val sentence: Int,
    @ColumnInfo(name = "char_start") val charStart: Int,
    @ColumnInfo(name = "start_ms") val startMs: Long,
)

/**
 * Step 41: the narrator's habits learned in one audio chapter (pauses in frames of 10 ms, pace in frames per unit), so
 * the book's other chapters can start from them and "Narrator is here" re-aligns with the same expectations. Saved and
 * replaced with the chapter's sync. Table "narrator_habits", version 21.
 */
@Entity(
    tableName = "narrator_habits",
    primaryKeys = ["book_id", "audio_chapter"],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE)],
)
data class NarratorHabitsEntity(
    @ColumnInfo(name = "book_id") val bookId: String,
    @ColumnInfo(name = "audio_chapter") val audioChapter: Int,
    @ColumnInfo(name = "sentence_pause") val sentencePause: Double,
    @ColumnInfo(name = "paragraph_pause") val paragraphPause: Double?,
    @ColumnInfo(name = "clause_pause") val clausePause: Double?,
    @ColumnInfo(name = "breath_pause") val breathPause: Double?,
    @ColumnInfo(name = "frames_per_unit") val framesPerUnit: Double,
    @ColumnInfo(name = "learned_from") val learnedFrom: Int,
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
    /**
     * Version 22 (Step 41e): the text it was synced with, from sentence (first_chapter, first_sentence) up to (end_chapter,
     * end_sentence). first_chapter null = synced before version 22, when a chapter was always whole files; end_chapter
     * null = up to the book's end.
     */
    @ColumnInfo(name = "first_chapter") val firstChapter: Int? = null,
    @ColumnInfo(name = "first_sentence") val firstSentence: Int? = null,
    @ColumnInfo(name = "end_chapter") val endChapter: Int? = null,
    @ColumnInfo(name = "end_sentence") val endSentence: Int? = null,
    /** Version 22: the words of that text (for the "Sync unsure" check, Step 41e); null = synced before version 22. */
    val words: Int? = null,
    /**
     * Version 26 (Step 45): the landmark rules' version (sync-engine `Landmarks.VERSION`) this chapter's timings were
     * improved with; null = not yet (only the pause-rhythm pass).
     */
    @ColumnInfo(name = "landmark_version") val landmarkVersion: Int? = null,
)

/**
 * Step 45, version 26: what the landmark pass heard in a chapter, for the developer screen and for knowing what was used.
 * Kept apart from the user's own corrections (`landmarks`), so those (and their Undo) are never touched. Replaced each
 * time the chapter is prepared. A row with no sentence is a clip that gave no landmark ([reason] says why).
 */
@Entity(
    tableName = "auto_landmarks",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["book_id", "audio_chapter"])],
)
data class AutoLandmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "book_id") val bookId: String,
    @ColumnInfo(name = "audio_chapter") val audioChapter: Int,
    /** The sentence (EPUB file index and sentence index), or null for a clip that gave nothing. */
    val chapter: Int?,
    val sentence: Int?,
    /** Where it puts that sentence (whole-book audio ms): its start, or ([inside]) a moment while it's being read. */
    @ColumnInfo(name = "at_ms") val atMs: Long?,
    @ColumnInfo(name = "heard_ms") val heardMs: Long?,
    val inside: Boolean,
    /** Used as an anchor (true), or why not. */
    val kept: Boolean,
    val reason: String?,
    val score: Int,
    @ColumnInfo(name = "clip_start_ms") val clipStartMs: Long,
    @ColumnInfo(name = "created_at") val createdAt: Long,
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

    // Step 41e: a chapter is a range of sentences (part of a file, a file, or several), so rows are read and replaced by
    // sentence range: from (c0, s0) included to (c1, s1) not included.

    @Query(
        "SELECT * FROM sync_map WHERE book_id = :bookId AND (chapter > :c0 OR (chapter = :c0 AND sentence >= :s0)) " +
            "AND (chapter < :c1 OR (chapter = :c1 AND sentence < :s1)) ORDER BY chapter, sentence",
    )
    suspend fun sentenceStarts(bookId: String, c0: Int, s0: Int, c1: Int, s1: Int): List<SyncMapEntity>

    @Query(
        "DELETE FROM sync_map WHERE book_id = :bookId AND (chapter > :c0 OR (chapter = :c0 AND sentence >= :s0)) " +
            "AND (chapter < :c1 OR (chapter = :c1 AND sentence < :s1))",
    )
    suspend fun deleteStarts(bookId: String, c0: Int, s0: Int, c1: Int, s1: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStarts(starts: List<SyncMapEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChapter(chapter: SyncedChapterEntity)

    @Query(
        "SELECT * FROM sync_clauses WHERE book_id = :bookId AND (chapter > :c0 OR (chapter = :c0 AND sentence >= :s0)) " +
            "AND (chapter < :c1 OR (chapter = :c1 AND sentence < :s1)) ORDER BY chapter, sentence, char_start",
    )
    suspend fun clauseStarts(bookId: String, c0: Int, s0: Int, c1: Int, s1: Int): List<SyncClauseEntity>

    @Query(
        "DELETE FROM sync_clauses WHERE book_id = :bookId AND (chapter > :c0 OR (chapter = :c0 AND sentence >= :s0)) " +
            "AND (chapter < :c1 OR (chapter = :c1 AND sentence < :s1))",
    )
    suspend fun deleteClauses(bookId: String, c0: Int, s0: Int, c1: Int, s1: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertClauses(clauses: List<SyncClauseEntity>)

    @Query("SELECT * FROM narrator_habits WHERE book_id = :bookId ORDER BY audio_chapter")
    suspend fun habits(bookId: String): List<NarratorHabitsEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHabits(habits: NarratorHabitsEntity)

    @Query("DELETE FROM narrator_habits WHERE book_id = :bookId AND audio_chapter = :audioChapter")
    suspend fun deleteHabits(bookId: String, audioChapter: Int)

    @Query("SELECT * FROM auto_landmarks WHERE book_id = :bookId AND audio_chapter = :audioChapter ORDER BY clip_start_ms, at_ms")
    suspend fun autoLandmarks(bookId: String, audioChapter: Int): List<AutoLandmarkEntity>

    @Query("DELETE FROM auto_landmarks WHERE book_id = :bookId AND audio_chapter = :audioChapter")
    suspend fun deleteAutoLandmarks(bookId: String, audioChapter: Int)

    @Insert
    suspend fun insertAutoLandmarks(rows: List<AutoLandmarkEntity>)

    /**
     * Step 45: a chapter improved by its landmarks, in one go: its new timings ([saveChapter]) and what the landmark pass
     * heard. Until this is saved, the chapter keeps its earlier timings.
     */
    @Transaction
    suspend fun saveLandmarkPass(
        chapter: SyncedChapterEntity,
        c0: Int,
        s0: Int,
        c1: Int,
        s1: Int,
        starts: List<SyncMapEntity>,
        clauses: List<SyncClauseEntity>,
        habits: NarratorHabitsEntity?,
        landmarks: List<AutoLandmarkEntity>,
    ) {
        saveChapter(chapter, c0, s0, c1, s1, starts, clauses, habits)
        insertAutoLandmarks(landmarks)
    }

    /**
     * Saves one chapter's sync in one go (all or nothing), replacing what was there for its sentences, from (c0, s0) up to
     * (c1, s1) (clauses too), and the chapter's learned narrator habits (Step 41; none learned = none kept).
     */
    @Transaction
    suspend fun saveChapter(
        chapter: SyncedChapterEntity,
        c0: Int,
        s0: Int,
        c1: Int,
        s1: Int,
        starts: List<SyncMapEntity>,
        clauses: List<SyncClauseEntity>,
        habits: NarratorHabitsEntity? = null,
    ) {
        deleteStarts(chapter.bookId, c0, s0, c1, s1)
        insertStarts(starts)
        deleteClauses(chapter.bookId, c0, s0, c1, s1)
        insertClauses(clauses)
        deleteHabits(chapter.bookId, chapter.audioChapter)
        habits?.let { upsertHabits(it) }
        // a chapter synced again forgets what an earlier landmark pass heard (its next pass hears it afresh)
        deleteAutoLandmarks(chapter.bookId, chapter.audioChapter)
        upsertChapter(chapter)
    }
}
