package com.trnzdeus.reed.data

import com.trnzdeus.reed.data.db.AutoLandmarkEntity
import com.trnzdeus.reed.data.db.NarratorHabitsEntity
import com.trnzdeus.reed.data.db.PrepareRequestEntity
import com.trnzdeus.reed.data.db.SyncDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import com.trnzdeus.reed.data.db.SyncClauseEntity
import com.trnzdeus.reed.data.db.SyncMapEntity
import com.trnzdeus.reed.data.db.WordTimingEntity
import com.trnzdeus.reed.data.db.WordPieceEntity
import com.trnzdeus.reed.data.db.SyncedChapterEntity
import com.trnzdeus.reed.epub.SentenceId

/** A synced audio chapter: which stretch of audio, which engine version, when, and how long it took. */
data class SyncedChapter(
    val audioChapter: Int,
    val startMs: Long,
    val endMs: Long,
    val engineVersion: Int,
    val syncedAt: Long,
    val sentenceCount: Int,
    val loudnessMs: Long,
    val alignMs: Long,
    /** Step 41e: the text it was synced with; null = synced before database version 22 (whole files). */
    val text: TextRange? = null,
    /** Step 41e: the words of that text (for the "Sync unsure" check); null = synced before database version 22. */
    val words: Int? = null,
    /** Step 45: the landmark rules' version its timings were improved with; null = not yet. */
    val landmarkVersion: Int? = null,
    /** Step 46: the word-timing rules' version this chapter's word pass finished with; null = not (yet) complete. */
    val wordVersion: Int? = null,
    /** Step 47: the start rules' version its sentence starts were corrected with from the word times; null = not yet. */
    val startVersion: Int? = null,
)

/**
 * Step 45: one thing a landmark pass heard. [sentence] null = a clip that gave no landmark. [atMs] is where it puts that
 * sentence's start, or (when [inside]) a moment while it was being read (whole-book ms). [kept] = used as an anchor.
 */
data class AutoLandmark(
    val sentence: SentenceId?,
    val atMs: Long?,
    val heardMs: Long?,
    val inside: Boolean,
    val kept: Boolean,
    val reason: String?,
    val score: Int,
    val clipStartMs: Long,
    val createdAt: Long,
)

/** One entry of the sync map: a sentence and where it starts (ms of whole-book audio time). */
data class SentenceStart(val id: SentenceId, val startMs: Long)

/**
 * Step 41: the narrator's habits learned in audio chapter [audioChapter] (pauses in frames of 10 ms, pace in frames per
 * unit; see the engine's NarratorHabits).
 */
data class ChapterHabits(
    val audioChapter: Int,
    val sentencePause: Double,
    val paragraphPause: Double?,
    val clausePause: Double?,
    val breathPause: Double?,
    val framesPerUnit: Double,
    val learnedFrom: Int,
)

/**
 * Step 46: when the word starting at character [char] of sentence [id] is spoken (whole-book ms); [endMs] when a pause
 * follows it.
 */
data class WordTiming(
    val id: SentenceId,
    val char: Int,
    val startMs: Long,
    val endMs: Long?,
    /** Step 47: how sure the model is (mean log-probability of the word's pieces); null = found by older word rules. */
    val confidence: Float? = null,
    /** Step 47: for a word after a pause, the voice onset there (whole-book ms). */
    val onsetMs: Long? = null,
)

/** Step 47: a sentence's start in the sync map and, when the word times moved it, the aligner's start ([alignedMs]). */
data class StartRow(val id: SentenceId, val startMs: Long, val alignedMs: Long?)

/** Step 46: one piece of a chapter the word pass has done ([startMs]..[endMs], whole-book), or why it failed. */
data class WordPiece(val startMs: Long, val endMs: Long, val words: Int, val failed: String?, val createdAt: Long)

/** Step 40c: where a clause inside sentence [id] starts: at character [charStart] of its text, at [startMs] (whole-book). */
data class ClauseStart(val id: SentenceId, val charStart: Int, val startMs: Long)

/** Saves and loads the sync map (and which chapters are synced). */
class SyncStore internal constructor(private val dao: SyncDao) {

    private val _version = kotlinx.coroutines.flow.MutableStateFlow(0L)

    /**
     * Goes up whenever the sync map changes here (a chapter saved, "Narrator is here" re-aligned a stretch, an Undo), so a
     * screen showing a chapter's timings can read them again (Step 38).
     */
    val version: kotlinx.coroutines.flow.StateFlow<Long> = _version

    /** Tells screens the sync map changed (also used by [LandmarkStore]). */
    internal fun changed() {
        _version.value++
    }

    /** Step 52c: tells screens the sync map changed elsewhere (the picture pass moved starts in its own transaction). */
    fun announceChange() = changed()

    suspend fun syncedChapter(bookId: String, audioChapter: Int): SyncedChapter? =
        dao.syncedChapter(bookId, audioChapter)?.let(::toSynced)

    /** Every synced chapter of [bookId], in order (one query: what the background sync needs to plan). */
    suspend fun syncedChapters(bookId: String): List<SyncedChapter> = dao.syncedChapters(bookId).map(::toSynced)

    /** The latest synced chapters of all books, newest first (to work out how fast this phone syncs). */
    suspend fun latestSynced(limit: Int): List<SyncedChapter> = dao.latestSynced(limit).map(::toSynced)

    /** Chapters asked for with "Prepare…" or "Re-sync" (audio chapter → re-sync?). */
    suspend fun requests(bookId: String): Map<Int, Boolean> = dao.requests(bookId).associate { it.audioChapter to it.resync }

    fun observeRequests(bookId: String): Flow<Map<Int, Boolean>> =
        dao.observeRequests(bookId).map { rows -> rows.associate { it.audioChapter to it.resync } }

    suspend fun request(bookId: String, audioChapters: Collection<Int>, resync: Boolean) =
        dao.insertRequests(audioChapters.map { PrepareRequestEntity(bookId, it, resync) })

    suspend fun clearRequest(bookId: String, audioChapter: Int) = dao.deleteRequest(bookId, audioChapter)

    private fun toSynced(it: SyncedChapterEntity) = SyncedChapter(
        it.audioChapter, it.startMs, it.endMs, it.engineVersion, it.syncedAt, it.sentenceCount, it.loudnessMs, it.alignMs,
        it.firstChapter?.let { c -> TextRange(SentenceId(c, it.firstSentence ?: 0), it.endChapter?.let { e -> SentenceId(e, it.endSentence ?: 0) }) },
        it.words,
        it.landmarkVersion,
        it.wordVersion,
        it.startVersion,
    )

    /** The sentences of [range] that have a start, in reading order. */
    suspend fun sentenceStarts(bookId: String, range: TextRange): List<SentenceStart> = range.bounds().let { (c0, s0, c1, s1) ->
        dao.sentenceStarts(bookId, c0, s0, c1, s1).map { SentenceStart(SentenceId(it.chapter, it.sentence), it.startMs) }
    }

    /** Where clauses start inside the sentences of [range] (Step 40c), in reading order. */
    suspend fun clauseStarts(bookId: String, range: TextRange): List<ClauseStart> = range.bounds().let { (c0, s0, c1, s1) ->
        dao.clauseStarts(bookId, c0, s0, c1, s1).map { ClauseStart(SentenceId(it.chapter, it.sentence), it.charStart, it.startMs) }
    }

    /** The sentences of whole files [pages] that have a start (e.g. one file, to look up one sentence). */
    suspend fun sentenceStarts(bookId: String, pages: IntRange): List<SentenceStart> = sentenceStarts(bookId, pages.asRange())

    /** Where clauses start inside the sentences of whole files [pages]. */
    suspend fun clauseStarts(bookId: String, pages: IntRange): List<ClauseStart> = clauseStarts(bookId, pages.asRange())

    private fun IntRange.asRange() = TextRange.ofPages(first, if (last == Int.MAX_VALUE) null else last + 1)

    /** (first chapter, first sentence, end chapter, end sentence) for the queries; the book's end = a chapter no book reaches. */
    private fun TextRange.bounds(): List<Int> = listOf(start.chapter, start.sentence, end?.chapter ?: Int.MAX_VALUE, end?.sentence ?: 0)

    /** The narrator habits learned in each of the book's synced chapters (Step 41). */
    suspend fun habits(bookId: String): List<ChapterHabits> = dao.habits(bookId).map {
        ChapterHabits(it.audioChapter, it.sentencePause, it.paragraphPause, it.clausePause, it.breathPause, it.framesPerUnit, it.learnedFrom)
    }

    /**
     * Saves the sync of one audio chapter covering [range] (with its clause starts and learned narrator habits), replacing
     * any older sync of those sentences (and only those: Step 41e, two chapters can share a file). The range is saved with
     * the chapter, so a later change to the chapter's text is noticed.
     */
    suspend fun save(
        bookId: String,
        chapter: SyncedChapter,
        range: TextRange,
        starts: List<SentenceStart>,
        clauses: List<ClauseStart> = emptyList(),
        habits: ChapterHabits? = null,
    ) = saveChapter(bookId, chapter, range, starts, clauses, habits).also { changed() }

    /** [save] for a chapter that reads whole files [pages] (what every chapter was before Step 41e). */
    suspend fun save(
        bookId: String,
        chapter: SyncedChapter,
        pages: IntRange,
        starts: List<SentenceStart>,
        clauses: List<ClauseStart> = emptyList(),
        habits: ChapterHabits? = null,
    ) = save(bookId, chapter, pages.asRange(), starts, clauses, habits)

    private suspend fun saveChapter(bookId: String, chapter: SyncedChapter, range: TextRange, starts: List<SentenceStart>, clauses: List<ClauseStart>, habits: ChapterHabits?) {
        val r = rows(bookId, chapter, range, starts, clauses, habits)
        dao.saveChapter(r.chapter, r.c0, r.s0, r.c1, r.s1, r.starts, r.clauses, r.habits)
    }

    /**
     * Step 45: saves a chapter improved by its landmarks ([chapter] carries the landmark version) together with what the
     * landmark pass heard, all or nothing.
     */
    suspend fun saveLandmarkPass(
        bookId: String,
        chapter: SyncedChapter,
        range: TextRange,
        starts: List<SentenceStart>,
        clauses: List<ClauseStart>,
        habits: ChapterHabits?,
        landmarks: List<AutoLandmark>,
    ) {
        val r = rows(bookId, chapter, range, starts, clauses, habits)
        dao.saveLandmarkPass(r.chapter, r.c0, r.s0, r.c1, r.s1, r.starts, r.clauses, r.habits, landmarks.map {
            AutoLandmarkEntity(0, bookId, chapter.audioChapter, it.sentence?.chapter, it.sentence?.sentence, it.atMs, it.heardMs,
                it.inside, it.kept, it.reason, it.score, it.clipStartMs, it.createdAt)
        })
        changed()
    }

    // ---- Step 46: word timings ----

    /** The word times of an audio chapter, in reading order. */
    suspend fun wordTimings(bookId: String, audioChapter: Int): List<WordTiming> = dao.wordTimings(bookId, audioChapter).map {
        WordTiming(SentenceId(it.chapter, it.sentence), it.char, it.startMs, it.endMs, it.confidence, it.onsetMs)
    }

    /** The pieces the word pass has done in an audio chapter (its progress), in time order. */
    suspend fun wordPieces(bookId: String, audioChapter: Int): List<WordPiece> = dao.wordPieces(bookId, audioChapter).map {
        WordPiece(it.startMs, it.endMs, it.words, it.failed, it.createdAt)
    }

    /** One piece's words, all or nothing. Screens are told only when [announce] (a whole pass at its end, a burst at once). */
    suspend fun saveWordPiece(bookId: String, audioChapter: Int, piece: WordPiece, words: List<WordTiming>, announce: Boolean = false) {
        dao.saveWordPiece(
            WordPieceEntity(0, bookId, audioChapter, piece.startMs, piece.endMs, piece.words, piece.failed, piece.createdAt),
            words.map { WordTimingEntity(bookId, audioChapter, it.id.chapter, it.id.sentence, it.char, it.startMs, it.endMs, it.confidence, it.onsetMs) },
        )
        if (announce) changed()
    }

    /** Marks an audio chapter's word pass complete with rules [version] (null: not complete). */
    suspend fun setWordVersion(bookId: String, audioChapter: Int, version: Int?) {
        dao.setWordVersion(bookId, audioChapter, version)
        changed()
    }

    // ---- Step 47: sentence starts from word times ----

    /** The sync map's rows of [range] with the aligner's start beside each start the word times moved. */
    suspend fun startRows(bookId: String, range: TextRange): List<StartRow> = range.bounds().let { (c0, s0, c1, s1) ->
        dao.sentenceStarts(bookId, c0, s0, c1, s1).map { StartRow(SentenceId(it.chapter, it.sentence), it.startMs, it.alignedMs) }
    }

    /**
     * Saves sentence starts corrected from the word times (only those rows; word times, clauses and landmarks stay), and
     * when [version] isn't null marks the chapter's starts done with those rules. Screens are told.
     */
    suspend fun saveStartCorrections(bookId: String, audioChapter: Int, rows: List<StartRow>, version: Int?) {
        dao.saveStartCorrections(bookId, audioChapter, rows.map { SyncMapEntity(bookId, it.id.chapter, it.id.sentence, it.startMs, it.alignedMs) }, version)
        changed()
    }

    /**
     * Step 52c: the starts the picture pass moved in an audio chapter (sentence → the new start, whole-book ms), only those
     * still standing: the sync map's `aligned_ms` still holds the start the move was made from (anything that re-made the
     * sentence's start since, e.g. "Narrator is here", ends the move).
     */
    suspend fun pictureStarts(bookId: String, audioChapter: Int, rows: Map<SentenceId, StartRow>): Map<SentenceId, Long> =
        dao.pictureStarts(bookId, audioChapter).mapNotNull { p ->
            val id = SentenceId(p.chapter, p.sentence)
            val row = rows[id] ?: return@mapNotNull null
            if (row.alignedMs == p.fromMs) id to p.toMs else null
        }.toMap()

    /** True when an audio chapter has word times from older word rules (they are done again from scratch). */
    suspend fun hasOldWordTimings(bookId: String, audioChapter: Int): Boolean = dao.oldWordTimings(bookId, audioChapter) > 0

    suspend fun forgetOldWords(bookId: String, audioChapter: Int) = dao.forgetOldWords(bookId, audioChapter)

    /** What the last landmark pass heard in an audio chapter (for the developer screen). */
    suspend fun autoLandmarks(bookId: String, audioChapter: Int): List<AutoLandmark> = dao.autoLandmarks(bookId, audioChapter).map {
        AutoLandmark(it.chapter?.let { c -> SentenceId(c, it.sentence ?: 0) }, it.atMs, it.heardMs, it.inside, it.kept, it.reason, it.score, it.clipStartMs, it.createdAt)
    }

    private class Rows(val chapter: SyncedChapterEntity, val c0: Int, val s0: Int, val c1: Int, val s1: Int, val starts: List<SyncMapEntity>, val clauses: List<SyncClauseEntity>, val habits: NarratorHabitsEntity?)

    private fun rows(bookId: String, chapter: SyncedChapter, range: TextRange, starts: List<SentenceStart>, clauses: List<ClauseStart>, habits: ChapterHabits?) = Rows(
        SyncedChapterEntity(
            bookId, chapter.audioChapter, chapter.startMs, chapter.endMs, chapter.engineVersion, chapter.syncedAt,
            chapter.sentenceCount, chapter.loudnessMs, chapter.alignMs,
            range.start.chapter, range.start.sentence, range.end?.chapter, range.end?.sentence, chapter.words, chapter.landmarkVersion,
        ),
        range.start.chapter,
        range.start.sentence,
        range.end?.chapter ?: Int.MAX_VALUE,
        range.end?.sentence ?: 0,
        starts.map { SyncMapEntity(bookId, it.id.chapter, it.id.sentence, it.startMs) },
        clauses.map { SyncClauseEntity(bookId, it.id.chapter, it.id.sentence, it.charStart, it.startMs) },
        habits?.let {
            NarratorHabitsEntity(bookId, chapter.audioChapter, it.sentencePause, it.paragraphPause, it.clausePause, it.breathPause, it.framesPerUnit, it.learnedFrom)
        },
    )
}
