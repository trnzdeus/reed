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
    /**
     * Version 28 (Step 47): when the word pass moved this start to the sentence's first spoken word, the start the aligner
     * (and landmarks) gave it, so the correction can always be redone from it; null = not moved.
     */
    @ColumnInfo(name = "aligned_ms") val alignedMs: Long? = null,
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
    /**
     * Version 27 (Step 46): the word-timing rules' version this chapter's word pass finished with; null = not yet (its
     * words may be partly timed: see `word_pieces`).
     */
    @ColumnInfo(name = "word_version") val wordVersion: Int? = null,
    /**
     * Version 28 (Step 47): the start rules' version (sync-engine `StartRule.VERSION`) its sentence starts were corrected
     * with from the word times; null = not yet.
     */
    @ColumnInfo(name = "start_version") val startVersion: Int? = null,
)

/**
 * Step 46, version 27: when one word is spoken (forced alignment with the speech model). The word is the one starting at
 * character [char] of sentence ([chapter], [sentence]) (the stable sentence ID). Times in whole-book audio ms; [endMs]
 * only when a pause follows the word. They belong to the chapter's current sync: syncing the chapter again deletes them.
 */
@Entity(
    tableName = "word_timings",
    primaryKeys = ["book_id", "chapter", "sentence", "char"],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["book_id", "audio_chapter"])],
)
data class WordTimingEntity(
    @ColumnInfo(name = "book_id") val bookId: String,
    @ColumnInfo(name = "audio_chapter") val audioChapter: Int,
    val chapter: Int,
    val sentence: Int,
    val char: Int,
    @ColumnInfo(name = "start_ms") val startMs: Long,
    @ColumnInfo(name = "end_ms") val endMs: Long?,
    /** Version 28 (Step 47): how sure the model is (mean log-probability of the word's pieces); null = found before. */
    val confidence: Float? = null,
    /** Version 28: for a word after a pause, the voice onset there (whole-book ms), else null. */
    @ColumnInfo(name = "onset_ms") val onsetMs: Long? = null,
)

/**
 * Step 46, version 27: one 15 s piece of a chapter that the word pass (or a catch-up burst) has done: how many words it
 * timed, or why it failed ([failed]). The pass's progress, and what the developer screen shows.
 */
@Entity(
    tableName = "word_pieces",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["book_id", "audio_chapter"])],
)
data class WordPieceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "book_id") val bookId: String,
    @ColumnInfo(name = "audio_chapter") val audioChapter: Int,
    /** The stretch of whole-book audio whose words it kept. */
    @ColumnInfo(name = "start_ms") val startMs: Long,
    @ColumnInfo(name = "end_ms") val endMs: Long,
    val words: Int,
    val failed: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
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

    // ---- Step 46: word timings ----

    @Query("SELECT * FROM word_timings WHERE book_id = :bookId AND audio_chapter = :audioChapter ORDER BY chapter, sentence, char")
    suspend fun wordTimings(bookId: String, audioChapter: Int): List<WordTimingEntity>

    @Query("SELECT * FROM word_pieces WHERE book_id = :bookId AND audio_chapter = :audioChapter ORDER BY start_ms")
    suspend fun wordPieces(bookId: String, audioChapter: Int): List<WordPieceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWordTimings(rows: List<WordTimingEntity>)

    @Insert
    suspend fun insertWordPiece(row: WordPieceEntity)

    @Query("DELETE FROM word_timings WHERE book_id = :bookId AND audio_chapter = :audioChapter")
    suspend fun deleteWordTimings(bookId: String, audioChapter: Int)

    @Query("DELETE FROM word_pieces WHERE book_id = :bookId AND audio_chapter = :audioChapter")
    suspend fun deleteWordPieces(bookId: String, audioChapter: Int)

    @Query("UPDATE synced_chapters SET word_version = :version WHERE book_id = :bookId AND audio_chapter = :audioChapter")
    suspend fun setWordVersion(bookId: String, audioChapter: Int, version: Int?)

    // ---- Step 47: sentence starts from word times ----

    /** Word times found by older word rules (no confidence): the chapter's pass is redone from scratch. */
    @Query("SELECT COUNT(*) FROM word_timings WHERE book_id = :bookId AND audio_chapter = :audioChapter AND confidence IS NULL")
    suspend fun oldWordTimings(bookId: String, audioChapter: Int): Int

    @Transaction
    suspend fun forgetOldWords(bookId: String, audioChapter: Int) {
        deleteWordTimings(bookId, audioChapter)
        deleteWordPieces(bookId, audioChapter)
        setWordVersion(bookId, audioChapter, null)
    }

    @Query("UPDATE synced_chapters SET start_version = :version WHERE book_id = :bookId AND audio_chapter = :audioChapter")
    suspend fun setStartVersion(bookId: String, audioChapter: Int, version: Int?)

    /**
     * Step 47: a chapter's sentence starts corrected from its word times, in one go. Only the starts change (and
     * [version], when given): the word times, clauses, habits and landmarks stay.
     */
    @Transaction
    suspend fun saveStartCorrections(bookId: String, audioChapter: Int, starts: List<SyncMapEntity>, version: Int?) {
        insertStarts(starts)
        if (version != null) setStartVersion(bookId, audioChapter, version)
    }

    /** Step 46: one piece's words, in one go (a cancelled pass keeps every piece it finished). */
    @Transaction
    suspend fun saveWordPiece(piece: WordPieceEntity, words: List<WordTimingEntity>) {
        insertWordTimings(words)
        insertWordPiece(piece)
    }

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
        // …and its word times (they belong to the old timings; the word pass does them again)
        deleteWordTimings(chapter.bookId, chapter.audioChapter)
        deleteWordPieces(chapter.bookId, chapter.audioChapter)
        // …and (Step 52c) the starts its picture pass moved: they belonged to the old timings, so its picture pass is done
        // again (the lines read stay until then)
        deletePictureStarts(chapter.bookId, chapter.audioChapter)
        upsertChapter(chapter)
    }

    @Query("SELECT * FROM picture_starts WHERE book_id = :bookId AND audio_chapter = :audioChapter ORDER BY chapter, sentence")
    suspend fun pictureStarts(bookId: String, audioChapter: Int): List<PictureStartEntity>

    @Query("DELETE FROM picture_starts WHERE book_id = :bookId AND audio_chapter = :audioChapter")
    suspend fun deletePictureStartRows(bookId: String, audioChapter: Int)

    @Query(
        "DELETE FROM picture_chapters WHERE book_id = :bookId AND audio_chapter = :audioChapter AND EXISTS " +
            "(SELECT 1 FROM picture_starts WHERE book_id = :bookId AND audio_chapter = :audioChapter)",
    )
    suspend fun forgetPicturePassWithMoves(bookId: String, audioChapter: Int)

    /** Step 52c: a chapter synced again forgets its moved starts, and (only if it had any) its picture pass is redone. */
    @Transaction
    suspend fun deletePictureStarts(bookId: String, audioChapter: Int) {
        forgetPicturePassWithMoves(bookId, audioChapter)
        deletePictureStartRows(bookId, audioChapter)
    }
}
