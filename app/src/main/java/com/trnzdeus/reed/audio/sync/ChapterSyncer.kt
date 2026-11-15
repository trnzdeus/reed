package com.trnzdeus.reed.audio.sync

import android.os.SystemClock
import android.util.Log
import com.trnzdeus.reed.audio.AudioFiles
import com.trnzdeus.reed.audio.ChapterLoader
import com.trnzdeus.reed.audio.analysis.LoudnessMeter
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.data.ClauseStart
import com.trnzdeus.reed.data.SentenceStart
import com.trnzdeus.reed.data.SyncStore
import com.trnzdeus.reed.data.SyncedChapter
import com.trnzdeus.reed.epub.EpubFile
import com.trnzdeus.reed.epub.TableOfContents
import com.trnzdeus.reed.sync.align.PauseRhythmAligner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** How the sync of one audio chapter stands. */
sealed interface SyncStatus {
    /** Measuring + aligning; [progress] 0…1. */
    data class Syncing(val progress: Float) : SyncStatus
    data object Synced : SyncStatus
    /** Nothing to sync: an audio-only chapter (credits, intro). */
    data object NoText : SyncStatus
    data class Failed(val reason: String) : SyncStatus
}

/** [status] of audio chapter [audioChapter] of [bookId]. */
data class ChapterSyncState(val bookId: String, val audioChapter: Int, val status: SyncStatus)

/** An audio chapter's text: the pages it reads and their sentences. */
class ChapterSentences(val pages: IntRange, val sentences: List<BookSentence>)

/**
 * Syncs one audio chapter at a time: measures its loudness (Step 19), aligns its sentences to the pauses (Step 18) and
 * saves every sentence's start in the sync map. Runs in the background on [scope]; asking for another chapter cancels
 * the one in progress.
 */
class ChapterSyncer(
    private val repository: LibraryRepository,
    private val chapterLoader: ChapterLoader,
    private val store: SyncStore,
    private val scope: CoroutineScope,
    /** The book's landmarks ("Narrator is here", Step 38): a re-sync keeps them as anchors. Null in tests without them. */
    private val landmarks: com.trnzdeus.reed.data.LandmarkStore? = null,
    /** One audio file without markers (Step 39): finds a chapter's breaks before it's synced. Null in tests without it. */
    private val refiner: com.trnzdeus.reed.audio.ChapterRefiner? = null,
    /** How long each word takes to say (Step 40, phonemes). Null in tests without the dictionary: syllables. */
    private val wordLengths: WordLengths? = null,
) {
    private val _state = MutableStateFlow<ChapterSyncState?>(null)
    /** The chapter asked for most recently, and how its sync stands. */
    val state: StateFlow<ChapterSyncState?> = _state.asStateFlow()

    private var job: Job? = null
    private var jobKey: Pair<String, Int>? = null

    /** Stops syncing [bookId] if that's what is running (the book is being removed). */
    fun cancel(bookId: String) {
        if (jobKey?.first != bookId) return
        job?.cancel()
        job = null
        jobKey = null
    }

    /** Makes sure [audioChapter] of [bookId] is synced (does nothing if it already is, or is being synced). [force] = redo. */
    fun ensureSynced(bookId: String, audioChapter: Int, force: Boolean = false) {
        val key = bookId to audioChapter
        if (!force && key == jobKey && job?.isActive == true) return
        job?.cancel()
        jobKey = key
        job = scope.launch {
            syncOne(bookId, audioChapter, force) { status -> if (jobKey == key) _state.value = ChapterSyncState(bookId, audioChapter, status) }
        }
    }

    /**
     * Syncs one audio chapter now and saves it straight away (in one go, so a stop halfway loses nothing finished).
     * [post] hears how it goes. Returns how it ended. [dispatcher] runs the decoding and aligning (a low-priority pool
     * for chapters prepared ahead).
     */
    suspend fun syncOne(
        bookId: String,
        audioChapter: Int,
        force: Boolean = false,
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
        decodeDispatcher: CoroutineDispatcher = Dispatchers.IO,
        maxDecoders: Int = LoudnessMeter.MAX_PARTS,
        post: (SyncStatus) -> Unit = {},
    ): SyncStatus {
        val status = try {
            // (a one-file book without markers: this chapter's start and end are listened for first)
            val chapters = refiner?.ensure(bookId, audioChapter) ?: chapterLoader.chapters(bookId)
            val chapter = chapters.getOrNull(audioChapter)
            when {
                chapter == null || chapter.epubChapter == null -> SyncStatus.NoText
                !force && ChapterText.isUpToDate(store.syncedChapter(bookId, audioChapter), chapter) -> SyncStatus.Synced
                else -> {
                    post(SyncStatus.Syncing(0f))
                    when (val r = compute(bookId, chapters, audioChapter, dispatcher, decodeDispatcher, maxDecoders, post)) {
                        is Computed.Done -> {
                            store.save(
                                bookId,
                                SyncedChapter(
                                    audioChapter, chapter.startMs, chapter.endMs, PauseRhythmAligner.ENGINE_VERSION,
                                    System.currentTimeMillis(), r.starts.size, r.timings.decodeMs, r.timings.alignMs,
                                ),
                                r.pages,
                                r.starts,
                                r.clauses,
                                r.habits?.let { NarratorHabitsMapping.toStore(audioChapter, it) },
                            )
                            Log.i(TAG, r.timings.logLine("Synced audio chapter $audioChapter (pages ${r.pages}, ${r.starts.size} sentences)"))
                            SyncStatus.Synced
                        }
                        is Computed.Stopped -> r.status
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't sync audio chapter $audioChapter", e)
            SyncStatus.Failed(e.message ?: e.javaClass.simpleName)
        }
        post(status)
        return status
    }

    /**
     * Times syncing [audioChapter] without saving anything (developer dry run, Step 30): the same work as a real sync,
     * so the numbers can be compared before and after a speed-up, on chapters that are or aren't synced yet.
     */
    suspend fun timeDryRun(
        bookId: String,
        audioChapter: Int,
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
        decodeDispatcher: CoroutineDispatcher = Dispatchers.IO,
        maxDecoders: Int = LoudnessMeter.MAX_PARTS,
        label: String = "Dry run",
    ): SyncTimings? {
        val chapters = chapterLoader.chapters(bookId)
        if (chapters.getOrNull(audioChapter)?.epubChapter == null) return null
        val r = compute(bookId, chapters, audioChapter, dispatcher, decodeDispatcher, maxDecoders) {} as? Computed.Done ?: return null
        Log.i(TAG, r.timings.logLine("$label, audio chapter $audioChapter (pages ${r.pages}, ${r.starts.size} sentences, not saved)"))
        return r.timings
    }

    private sealed interface Computed {
        class Done(
            val pages: IntRange,
            val starts: List<SentenceStart>,
            val timings: SyncTimings,
            val clauses: List<ClauseStart> = emptyList(),
            val habits: com.trnzdeus.reed.sync.align.NarratorHabits? = null,
        ) : Computed
        class Stopped(val status: SyncStatus) : Computed
    }

    /** Reads the chapter's text, measures its loudness and aligns them. Saves nothing. */
    private suspend fun compute(
        bookId: String,
        chapters: List<BookChapter>,
        audioChapter: Int,
        dispatcher: CoroutineDispatcher,
        decodeDispatcher: CoroutineDispatcher,
        maxDecoders: Int,
        post: (SyncStatus) -> Unit,
    ): Computed {
        val chapter = chapters[audioChapter]
        val textStart = SystemClock.elapsedRealtime()
        val text = chapterSentences(bookId, chapter.epubChapter!!) ?: return Computed.Stopped(SyncStatus.Failed("Couldn't read the book"))
        if (text.sentences.isEmpty()) return Computed.Stopped(SyncStatus.NoText)
        val book = repository.bookForListening(bookId) ?: return Computed.Stopped(SyncStatus.Failed("Book not found"))
        val durations = withContext(Dispatchers.IO) {
            book.audioFiles.map { AudioFiles.durationOf(it) ?: error("Unknown length: ${it.name}") }
        }
        val textMs = SystemClock.elapsedRealtime() - textStart

        // 1. Loudness every 10 ms (most of the time)
        // Progress at most once per whole percent: every update redraws the Player, and drawing competes with the
        // decoding for the processor (measured: redrawing all the time halved the speed)
        var shownPercent = 0
        val loudness = LoudnessMeter().measure(
            book.audioFiles, durations, chapter.startMs, chapter.endMs, dispatcher, decodeDispatcher, maxDecoders,
        ) { p ->
            val percent = (p * 97).toInt()
            if (percent > shownPercent) {
                shownPercent = percent
                post(SyncStatus.Syncing(percent / 100f))
            }
        }
        // 2. Sentences ↔ pauses, keeping the listener's corrections (and later automatic landmarks) as anchors
        val alignStart = SystemClock.elapsedRealtime()
        val indexOf = text.sentences.withIndex().associate { it.value.id to it.index }
        val anchors = landmarks?.forPages(bookId, text.pages).orEmpty()
            .filter { it.sentence in indexOf && it.audioMs in chapter.startMs..chapter.endMs }
            .map { com.trnzdeus.reed.sync.align.Anchor(indexOf.getValue(it.sentence), it.audioMs - chapter.startMs, NarratorHereRules.SLACK_MS) }
        if (anchors.isNotEmpty()) Log.i(TAG, "Audio chapter $audioChapter: keeping ${anchors.size} correction(s) as anchors")
        val length = wordLengths?.forTexts(text.sentences.map(ChapterText::spoken))
        // Step 41: the narrator habits the book's other chapters taught so far start this chapter's learning
        val prior = com.trnzdeus.reed.sync.align.NarratorLearning.typical(
            store.habits(bookId).filter { it.audioChapter != audioChapter }.map(NarratorHabitsMapping::fromStore),
        )
        val learned = withContext(dispatcher) {
            PauseRhythmAligner.alignLearning(
                loudness.frames,
                ChapterText.forAligner(text.sentences, length),
                firstStartWindowMs = ChapterText.firstStartWindowMs(chapters, audioChapter, durations.runningFold(0L) { a, d -> a + d }.dropLast(1)),
                anchors = anchors,
                prior = prior,
            )
        }
        val aligned = learned.aligned
        learned.pauses?.let { m ->
            Log.i(TAG, "Audio chapter $audioChapter pauses: noise floor " + (m.noiseFloorDb?.let { "%.0f dB".format(it) } ?: "none (muted)") +
                ", quiet below %.0f dB, shortest pause %d ms, %d pauses".format(m.thresholdDb, m.minPauseFrames * 10, m.pauses.size))
        }
        Log.i(TAG, "Audio chapter $audioChapter narrator: " + (learned.own?.let(NarratorHabitsMapping::describe) ?: "too few confident sentences to learn from") +
            (if (prior != null) "; the book's other chapters: ${NarratorHabitsMapping.describe(prior)}" else ""))
        val alignMs = SystemClock.elapsedRealtime() - alignStart
        // Each correction kept: does its sentence still contain its moment? (logged, for checking re-syncs)
        for (a in anchors) {
            val from = aligned[a.sentenceIndex].startMs
            val to = aligned.getOrNull(a.sentenceIndex + 1)?.startMs ?: (chapter.endMs - chapter.startMs)
            val holds = from <= a.atMs + a.slackMs && to >= a.atMs - a.slackMs
            Log.i(TAG, "Correction in ${text.sentences[a.sentenceIndex].id} at ${chapter.startMs + a.atMs} ms: the sentence now runs " +
                "${chapter.startMs + from}–${chapter.startMs + to} ms ${if (holds) "(kept)" else "(NOT kept)"}")
        }
        // 3. Audio time of the whole book = the chapter's start + where the aligner placed the sentence
        val starts = aligned.map { SentenceStart(it.id, chapter.startMs + it.startMs) }
        // Step 40c: where each clause after a ; or : starts (extra time points inside sentences)
        val clauses = aligned.flatMap { a -> a.clauses.map { ClauseStart(a.id, it.char, chapter.startMs + it.startMs) } }
        return Computed.Done(text.pages, starts, SyncTimings(loudness.audioMs, textMs, loudness.decodeMs, alignMs), clauses, learned.own)
    }

    /** The pages and sentences an audio chapter starting at EPUB page [firstPage] reads (null if the EPUB can't be read). */
    suspend fun chapterSentences(bookId: String, firstPage: Int): ChapterSentences? = withContext(Dispatchers.IO) {
        val epubFile = repository.bookForReading(bookId)?.epubFile?.takeIf(File::exists) ?: return@withContext null
        EpubFile.open(epubFile).use { epub ->
            val chapters = epub.chapters().toList()
            val toc = epub.tableOfContents().ifEmpty { TableOfContents.fromSpine(chapters) }
            val pages = ChapterText.pagesFor(firstPage, ChapterText.sectionStarts(chapters, toc), chapters.size)
            ChapterSentences(pages, ChapterText.sentences(chapters, pages))
        }
    }

    private companion object {
        const val TAG = "ChapterSyncer"
    }
}
