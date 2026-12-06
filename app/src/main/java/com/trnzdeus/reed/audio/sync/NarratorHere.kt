package com.trnzdeus.reed.audio.sync

import android.os.SystemClock
import android.util.Log
import com.trnzdeus.reed.audio.AudioFiles
import com.trnzdeus.reed.audio.ChapterLoader
import com.trnzdeus.reed.audio.analysis.LoudnessMeter
import com.trnzdeus.reed.data.Landmark
import com.trnzdeus.reed.data.LandmarkStore
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.data.ClauseStart
import com.trnzdeus.reed.data.SentenceStart
import com.trnzdeus.reed.data.SyncStore
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.sync.align.Anchor
import com.trnzdeus.reed.sync.align.Anchors
import com.trnzdeus.reed.sync.align.AlignerSettings
import com.trnzdeus.reed.sync.align.NarratorLearning
import com.trnzdeus.reed.sync.align.PauseRhythmAligner
import com.trnzdeus.reed.sync.align.StartPreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * The rules of "Narrator is here" (Step 38), pure so they're tested on the Mac. Sentences are given in reading order
 * with their current starts (whole-book audio ms).
 */
object NarratorHereRules {
    /** Further than this from where the narrator is, a correction is refused ("use Play from here" instead). */
    const val MAX_AWAY_MS = 180_000L
    /** At most this much audio is re-aligned each way of the moment. */
    const val MAX_STRETCH_MS = 180_000L
    /** The slack of a correction: the narrator was inside the sentence then, give or take this (reaction time). */
    const val SLACK_MS = 1_000L
    /** The stretch's other sentences prefer to keep their starts: moving one costs this per second (beyond 150 ms). */
    const val STAY_COST_PER_SECOND = 2.0

    /** Two starts within this of each other agree (the ear check's own precision is ~10–25 ms). */
    const val AGREE_MS = 40L

    /**
     * Keeps only the repair: going outward from [k] (an index in [old] and [new], the stretch's starts before and after
     * re-aligning), the first sentence where old and new agree again is a confirmed point, and everything beyond it keeps
     * its old start. So a correction fixes its own neighbourhood and doesn't re-decide sentences that were already right.
     */
    fun keepRepair(old: List<Long>, new: List<Long>, k: Int): List<Long> {
        fun agree(i: Int) = abs(old[i] - new[i]) <= AGREE_MS
        var after = k + 1
        while (after < new.size && !agree(after)) after++
        var before = k
        while (before > 0 && !agree(before)) before--
        return new.indices.map { i -> if (i in before..after) (if (agree(i)) old[i] else new[i]) else old[i] }
    }

    /** How far [atMs] is from sentence [k] (0 if it's inside it; the next sentence's start, or [endMs], ends it). */
    fun distance(starts: List<Long>, k: Int, atMs: Long, endMs: Long): Long {
        val from = starts[k]
        val to = starts.getOrNull(k + 1) ?: endMs
        return when {
            atMs < from -> from - atMs
            atMs > to -> atMs - to
            else -> 0L
        }
    }

    /**
     * Which sentences to re-align, as indexes [from, until): between the nearest trusted points around [k] (other
     * corrections at [trusted] indexes, or the chapter's edges), and at most [MAX_STRETCH_MS] of audio each way of
     * [atMs]. The sentences at [from] and [until] keep their starts (they're the edges).
     */
    fun window(starts: List<Long>, k: Int, atMs: Long, trusted: Collection<Int>): IntRange {
        var from = trusted.filter { it < k }.maxOrNull() ?: 0
        var until = trusted.filter { it > k }.minOrNull() ?: starts.size
        while (from < k && starts[from] < atMs - MAX_STRETCH_MS) from++
        while (until > k + 1 && starts[until - 1] > atMs + MAX_STRETCH_MS) until--
        return from until until
    }
}

/**
 * "Narrator is here" (Step 38): the listener says the voice they hear now is in a sentence. Saved as a permanent
 * landmark; the stretch around it is re-aligned with it as an anchor (only that stretch's audio is decoded again);
 * the rest of the sync map is untouched; the old rows are kept with the landmark so Undo is exact.
 */
class NarratorHere(
    private val repository: LibraryRepository,
    private val chapterLoader: ChapterLoader,
    private val syncer: ChapterSyncer,
    private val store: SyncStore,
    private val landmarks: LandmarkStore,
    private val now: () -> Long = System::currentTimeMillis,
    /** Sentence lengths as the chapter's sync measured them (Step 40, phonemes); null in tests: syllables. */
    private val wordLengths: WordLengths? = null,
) {
    sealed interface Result {
        /** Saved as landmark [landmarkId]; [changed] sentences got new starts. */
        data class Applied(val landmarkId: Long, val changed: Int) : Result
        /** The sentence is [awayMs] from where the narrator was: nothing changed. */
        data class TooFar(val awayMs: Long) : Result
        /** The chapter isn't synced, or the sentence has no start. */
        data object NotReady : Result
    }

    /** Corrects [sentence] of [bookId] (in audio chapter [audioChapter]): the narrator was inside it at [atMs]. */
    suspend fun apply(bookId: String, audioChapter: Int, sentence: SentenceId, atMs: Long): Result {
        val began = SystemClock.elapsedRealtime()
        val chapters = chapterLoader.chapters(bookId)
        fun notReady(why: String): Result = Result.NotReady.also { Log.i(TAG, "Narrator is here: $sentence not ready ($why)") }
        val chapter = chapters.getOrNull(audioChapter)?.takeIf { it.epubChapter != null } ?: return notReady("audio chapter $audioChapter has no text")
        val synced = store.syncedChapter(bookId, audioChapter) ?: return notReady("audio chapter $audioChapter isn't synced")
        val text = syncer.chapterSentences(bookId, chapter) ?: return notReady("couldn't read the book")
        val startOf = store.sentenceStarts(bookId, text.range).associate { it.id to it.startMs }
        // The chapter's sentences that have a start, in reading order
        val sentences = text.sentences.filter { it.id in startOf }
        val starts = sentences.map { startOf.getValue(it.id) }
        val k = sentences.indexOfFirst { it.id == sentence }.takeIf { it >= 0 }
            ?: return notReady("not in audio chapter $audioChapter (text ${text.range}, ${sentences.size} timed sentences)")
        val away = NarratorHereRules.distance(starts, k, atMs, chapter.endMs)
        // W10 detailed log: where the highlight had this sentence vs where the reader says the narrator was
        val highlighted = starts.indexOfLast { it <= atMs }.takeIf { it >= 0 }?.let { sentences[it].id }
        SyncLog.record(
            bookId, com.trnzdeus.reed.data.SyncLogKind.CORRECTION, "audio_ch" to audioChapter, "at_ms" to atMs,
            "ch" to sentence.chapter, "s" to sentence.sentence, "old_start_ms" to starts[k], "away_ms" to away,
            "hl_ch" to highlighted?.chapter, "hl_s" to highlighted?.sentence,
        )
        if (away > NarratorHereRules.MAX_AWAY_MS) {
            Log.i(TAG, "Narrator is here: $sentence is ${away / 1000} s from the narrator's ${atMs} ms; nothing changed")
            return Result.TooFar(away)
        }

        // The other corrections on these pages: a newer one (this) beats an older one it contradicts
        val indexOf = sentences.withIndex().associate { it.value.id to it.index }
        val existing = landmarks.forRange(bookId, text.range).filter { it.sentence in indexOf }
        val points = existing.map { Anchors.Point<Landmark?>(it, indexOf.getValue(it.sentence).toLong(), it.audioMs, it.createdAt) } +
            Anchors.Point<Landmark?>(null, k.toLong(), atMs, Long.MAX_VALUE)
        val (kept, dropped) = Anchors.consistent(points)
        val trusted = kept.mapNotNull { p -> p.item?.let { indexOf.getValue(it.sentence) } }
        val window = NarratorHereRules.window(starts, k, atMs, trusted)
        val fromMs = starts[window.first]
        val toMs = starts.getOrNull(window.last + 1) ?: chapter.endMs

        // Decode just that stretch and align its sentences with every correction inside it
        val book = repository.bookForListening(bookId) ?: return notReady("the book's audio isn't there")
        val durations = withContext(Dispatchers.IO) { book.audioFiles.map { AudioFiles.durationOf(it) ?: error("Unknown length: ${it.name}") } }
        val loudness = LoudnessMeter().measure(book.audioFiles, durations, fromMs, toMs)
        val part = sentences.subList(window.first, window.last + 1)
        val corrections = kept.map { indexOf.getValue((it.item?.sentence ?: sentence)) to it.atMs }
            .filter { (i, _) -> i in window }
            .map { (i, at) -> Anchor(i - window.first, at - fromMs, NarratorHereRules.SLACK_MS) }
        // Least change: every other sentence of the stretch gently prefers to keep its start, so the correction fixes what
        // it proves without pushing a slip further along the chapter. Free: the corrected sentences and their neighbours
        // (a correction is about where they meet).
        val free = corrections.flatMap { listOf(it.sentenceIndex - 1, it.sentenceIndex, it.sentenceIndex + 1) }.toSet()
        val stayPut = window.map { it - window.first }.filter { it !in free }
            .map { i -> StartPreference(i, starts[window.first + i] - fromMs, NarratorHereRules.STAY_COST_PER_SECOND) }
        val anchors = corrections
        val length = wordLengths?.forTexts(part.map(ChapterText::spoken))
        // Step 41: the same narrator expectations the chapter's sync learned (its habits blended with the book's others)
        val habits = store.habits(bookId)
        val used = NarratorLearning.blend(
            habits.firstOrNull { it.audioChapter == audioChapter }?.let(NarratorHabitsMapping::fromStore),
            NarratorLearning.typical(habits.filter { it.audioChapter != audioChapter }.map(NarratorHabitsMapping::fromStore)),
            NarratorLearning.PRIOR_WEIGHT,
        )
        val settings = used?.let { NarratorLearning.settingsFor(it) } ?: AlignerSettings()
        val aligned = withContext(Dispatchers.Default) {
            PauseRhythmAligner.align(loudness.frames, ChapterText.forAligner(part, length), firstStartWindowMs = 300, settings = settings, anchors = anchors, preferences = stayPut)
        }
        // The first sentence is the window's edge: it keeps its start exactly; and only the repair around the correction is
        // kept (past the first sentences where old and new agree again, the old starts stay)
        val oldMs = part.indices.map { starts[window.first + it] }
        val alignedMs = aligned.mapIndexed { i, a -> if (i == 0) fromMs else fromMs + a.startMs }
        val keptMs = NarratorHereRules.keepRepair(oldMs, alignedMs, k - window.first)
        val newStarts = part.indices.map { SentenceStart(part[it].id, keptMs[it]) }
        val oldStarts = part.indices.map { SentenceStart(part[it].id, oldMs[it]) }
        val changedNew = newStarts.filterIndexed { i, s -> s.startMs != oldStarts[i].startMs }
        val changedOld = oldStarts.filterIndexed { i, s -> s.startMs != newStarts[i].startMs }
        val replaces = dropped.mapNotNull { it.item }
        // Step 40c: a sentence that moved gets the clause starts the re-align found for it (old ones kept for Undo)
        val moved = changedNew.map { it.id }.toSet()
        val newClauses = part.indices.filter { part[it].id in moved }.flatMap { i ->
            val until = keptMs.getOrNull(i + 1) ?: toMs
            aligned[i].clauses.map { ClauseStart(part[i].id, it.char, fromMs + it.startMs) }.filter { it.startMs > keptMs[i] && it.startMs < until }
        }
        val oldClauses = store.clauseStarts(bookId, text.range).filter { it.id in moved }
        val id = landmarks.addUser(bookId, sentence, atMs, now(), changedOld, changedNew, replaces, synced.syncedAt, moved, oldClauses, newClauses)
        val movedBy = changedNew.zip(changedOld).maxOfOrNull { (n, o) -> abs(n.startMs - o.startMs) } ?: 0
        Log.i(
            TAG,
            "Narrator is here: $sentence at $atMs ms (was starting at ${starts[k]} ms). Re-aligned sentences " +
                "${window.first}–${window.last} (${(toMs - fromMs) / 1000} s of audio, ${corrections.size} correction(s)): " +
                "${changedNew.size} moved, by up to $movedBy ms; ${replaces.size} older correction(s) replaced. " +
                "Took ${SystemClock.elapsedRealtime() - began} ms (decoding ${loudness.decodeMs} ms)",
        )
        return Result.Applied(id, changedNew.size)
    }

    /** Undoes landmark [id] exactly (unless its chapter was re-synced since). */
    suspend fun undo(bookId: String, audioChapter: Int, id: Long) {
        val result = landmarks.undo(id, store.syncedChapter(bookId, audioChapter)?.syncedAt)
        Log.i(TAG, "Narrator is here undone: landmark $id, ${result?.sentences ?: 0} timings restored" +
            if (result?.restoredTimings == false) " (the chapter was re-synced since: only the correction removed)" else "")
    }

    /** The developer screen's "Clear my corrections for this book": undoes every user correction, newest first. */
    suspend fun clearAll(bookId: String): Int {
        val all = landmarks.userNewestFirst(bookId)
        // A correction's old timings go back only if its chapter is still the same sync (not re-synced since)
        val syncTimes = store.syncedChapters(bookId).map { it.syncedAt }.toSet()
        all.forEach { landmarks.undo(it.id, it.chapterSyncedAt?.takeIf { at -> at in syncTimes } ?: -1L) }
        Log.i(TAG, "Cleared ${all.size} correction(s) of $bookId")
        return all.size
    }

    private companion object {
        const val TAG = "NarratorHere"
    }
}
