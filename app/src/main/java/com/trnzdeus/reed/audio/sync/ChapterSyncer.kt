package com.trnzdeus.reed.audio.sync

import android.os.SystemClock
import android.util.Log
import com.trnzdeus.reed.audio.AudioFiles
import com.trnzdeus.reed.audio.ChapterLoader
import com.trnzdeus.reed.audio.analysis.ClipDecoder
import com.trnzdeus.reed.audio.analysis.LoudnessMeter
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.data.ClauseStart
import com.trnzdeus.reed.data.SentenceStart
import com.trnzdeus.reed.data.SyncStore
import com.trnzdeus.reed.data.SyncedChapter
import com.trnzdeus.reed.data.TextRange
import com.trnzdeus.reed.epub.EpubFile
import com.trnzdeus.reed.sync.align.PauseRhythmAligner
import com.trnzdeus.reed.sync.chapters.SectionCheck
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
    /**
     * Step 41e: synced, but its text and audio don't fit at any narrator's pace ([reason], see SectionCheck): the page
     * follows at chapter level, with no sentence highlight, and the pill says "Sync unsure".
     */
    data class Unsure(val reason: String) : SyncStatus
    /** Nothing to sync: an audio-only chapter (credits, intro). */
    data object NoText : SyncStatus
    data class Failed(val reason: String) : SyncStatus
}

/** [status] of audio chapter [audioChapter] of [bookId]. */
data class ChapterSyncState(val bookId: String, val audioChapter: Int, val status: SyncStatus)

/** An audio chapter's text: the pages it reads and their sentences. */
/** The text an audio chapter reads (Step 41e: a range of sentences) and its sentences. */
class ChapterSentences(val range: TextRange, val sentences: List<BookSentence>)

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
    /** Step 45: the speech model for landmarks. Null = no landmarks (tests, or switched off). */
    private val speech: com.trnzdeus.reed.speech.Speech? = null,
    /**
     * Step 45: where a chapter's loudness is kept between its normal sync and its landmark pass (so the pass needn't decode
     * the whole chapter again; about 1.4 MB an hour of audio, deleted after the pass). Null = always measure again.
     */
    private val loudnessCache: File? = null,
    /** Step 46: word timings on (docs/results-words.md decides; off = landmarks only). */
    private val wordsEnabled: Boolean = true,
    /** Step 47: sentence starts corrected from the word times (docs/results-starts.md decides). */
    private val startsEnabled: Boolean = true,
) {
    /** Step 45: whether chapters get a landmark pass after their normal sync. */
    val landmarksOn: Boolean get() = speech != null

    /** Step 46: whether synced chapters get word timings (the same speech model). */
    val wordsOn: Boolean get() = speech != null && wordsEnabled

    /** Step 47: whether word-timed chapters get their sentence starts corrected from the first words. */
    val startsOn: Boolean get() = wordsOn && startsEnabled
    private val _state = MutableStateFlow<ChapterSyncState?>(null)
    /** The chapter asked for most recently, and how its sync stands. */
    val state: StateFlow<ChapterSyncState?> = _state.asStateFlow()

    private var job: Job? = null
    private var jobKey: Pair<String, Int>? = null

    /**
     * R2: chapters whose aligner found no placement that fits and spread the sentences out evenly (a guess). Their sync
     * is saved as before, but reported as unsure (no sweep) while the app runs. Not saved: kept in memory until a
     * database item can store it (key: book, audio chapter, start, end, engine version).
     */
    private val guesses = java.util.Collections.synchronizedSet(HashSet<List<Any>>())

    private fun guessKey(bookId: String, chapter: BookChapter, audioChapter: Int): List<Any> =
        listOf(bookId, audioChapter, chapter.startMs, chapter.endMs, PauseRhythmAligner.ENGINE_VERSION)

    /** RW2: was [audioChapter]'s saved sync an aligner guess (sentences spread evenly), as far as this run of the app knows? */
    fun isGuess(bookId: String, chapter: BookChapter, audioChapter: Int): Boolean = guessKey(bookId, chapter, audioChapter) in guesses

    private fun guessStatus(bookId: String, chapter: BookChapter, audioChapter: Int, status: SyncStatus): SyncStatus =
        if (status is SyncStatus.Synced && guessKey(bookId, chapter, audioChapter) in guesses) SyncStatus.Unsure(GUESS_REASON)
        else OpeningDoubts.apply(bookId, chapter, status) // R3: the listening check heard other text at its opening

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
                !force && ChapterText.isUpToDate(store.syncedChapter(bookId, audioChapter), chapter) ->
                    guessStatus(bookId, chapter, audioChapter, ChapterText.statusOf(store.syncedChapter(bookId, audioChapter), chapter))
                else -> {
                    post(SyncStatus.Syncing(0f))
                    when (val r = compute(bookId, chapters, audioChapter, dispatcher, decodeDispatcher, maxDecoders, post)) {
                        is Computed.Done -> {
                            store.save(
                                bookId,
                                SyncedChapter(
                                    audioChapter, chapter.startMs, chapter.endMs, PauseRhythmAligner.ENGINE_VERSION,
                                    System.currentTimeMillis(), r.starts.size, r.timings.decodeMs, r.timings.alignMs, words = r.words,
                                ),
                                r.range,
                                r.starts,
                                r.clauses,
                                r.habits?.let { NarratorHabitsMapping.toStore(audioChapter, it) },
                            )
                            Log.i(TAG, r.timings.logLine("Synced audio chapter $audioChapter (text ${r.range}, ${r.starts.size} sentences)"))
                            val check = SectionCheck.check(r.words, chapter.endMs - chapter.startMs)
                            if (r.fellBack) guesses += guessKey(bookId, chapter, audioChapter) else guesses -= guessKey(bookId, chapter, audioChapter)
                            if (check.unsure) {
                                Log.w(TAG, "Audio chapter $audioChapter: sync unsure: ${check.describe()}; following at chapter level")
                                SyncStatus.Unsure(check.describe())
                            } else if (r.fellBack) {
                                Log.w(TAG, "Audio chapter $audioChapter: no placement fitted, sentences spread evenly (a guess): ${check.describe()}; following at chapter level")
                                SyncStatus.Unsure(GUESS_REASON)
                            } else {
                                Log.i(TAG, "Audio chapter $audioChapter: ${check.describe()}")
                                OpeningDoubts.apply(bookId, chapter, SyncStatus.Synced)
                            }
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
        Log.i(TAG, r.timings.logLine("$label, audio chapter $audioChapter (text ${r.range}, ${r.starts.size} sentences, not saved)"))
        return r.timings
    }

    private sealed interface Computed {
        class Done(
            /** The words of its text (Step 41e: for the "Sync unsure" check) */
            val words: Int,
            val range: TextRange,
            val starts: List<SentenceStart>,
            val timings: SyncTimings,
            val clauses: List<ClauseStart> = emptyList(),
            val habits: com.trnzdeus.reed.sync.align.NarratorHabits? = null,
            /** R2: the aligner found no placement that fits and spread the sentences evenly (a guess). */
            val fellBack: Boolean = false,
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
        val text = chapterSentences(bookId, chapter) ?: return Computed.Stopped(SyncStatus.Failed("Couldn't read the book"))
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
        if (landmarksOn) keepLoudness(bookId, chapter, loudness.frames)
        // 2. Sentences ↔ pauses, keeping the listener's corrections (and later automatic landmarks) as anchors
        val alignStart = SystemClock.elapsedRealtime()
        val indexOf = text.sentences.withIndex().associate { it.value.id to it.index }
        val anchors = landmarks?.forRange(bookId, text.range).orEmpty()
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
            Log.i(TAG, "Audio chapter $audioChapter pauses: noise floor " + (m.noiseFloorDb?.let { "%.0f dB (measured, not used for quiet)".format(it) } ?: "none (muted)") +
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
        return Computed.Done(ChapterText.words(text.sentences), text.range, starts, SyncTimings(loudness.audioMs, textMs, loudness.decodeMs, alignMs), clauses, learned.own, learned.fellBack)
    }

    /**
     * The text [chapter] reads (Step 41e: its section, from its table-of-contents entry to the next; part of a file, a
     * file, or several) and its sentences. Null if it's audio only or the EPUB can't be read.
     */
    suspend fun chapterSentences(bookId: String, chapter: BookChapter): ChapterSentences? = withContext(Dispatchers.IO) {
        val range = chapter.text ?: return@withContext null
        val epubFile = repository.bookForReading(bookId)?.epubFile?.takeIf(File::exists) ?: return@withContext null
        EpubFile.open(epubFile).use { epub -> ChapterSentences(range, ChapterText.sentences(epub.chapters().toList(), range)) }
    }

    // ---- Step 46: word timings ---------------------------------------------------------------------------------------

    /**
     * Step 46: when each word of a synced chapter is spoken (forced alignment with the speech model). After the chapter's
     * landmark pass. In 15 s pieces, a batch at a time: the batch's pieces are decoded first (into a scratch file), then the
     * model is loaded only to score them and closed again (short memory peaks, as in Step 45), and every piece is saved
     * as soon as it's done, so a stopped pass keeps what it finished and pieces already done are never done twice.
     *
     * [fromMs]..[toMs] (whole-book ms): only that stretch, a catch-up burst ahead of the playhead; null = the whole chapter,
     * after which the chapter's word pass counts as complete. A piece that fails is recorded (the developer screen shows
     * it) and its words keep the estimate.
     */
    suspend fun wordPass(
        bookId: String,
        audioChapter: Int,
        fromMs: Long? = null,
        toMs: Long? = null,
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
        decodeDispatcher: CoroutineDispatcher = Dispatchers.IO,
        /** Decoders at once (each on its own piece); a burst and a chapter you wait for get all of them. */
        maxDecoders: Int = LoudnessMeter.MAX_PARTS,
    ): SyncStatus {
        val model = speech ?: return SyncStatus.Synced
        val began = SystemClock.elapsedRealtime()
        val burst = fromMs != null
        return try {
            val chapters = chapterLoader.chapters(bookId)
            val chapter = chapters.getOrNull(audioChapter) ?: return SyncStatus.NoText
            val synced = store.syncedChapter(bookId, audioChapter)
            if (!ChapterText.isUpToDate(synced, chapter)) return SyncStatus.Synced // its normal sync comes first
            val text = chapterSentences(bookId, chapter) ?: return SyncStatus.Failed("Couldn't read the book")
            val chapterMs = chapter.endMs - chapter.startMs
            // W8c: a chapter with no audio length (its end found before its start; one-file books before W8c) has nothing to
            // hear, and the ranges below would be empty: treated like "sync unsure"
            if (chapterMs <= 0 || SectionCheck.check(ChapterText.words(text.sentences), chapterMs).unsure) {
                // no sentence highlight in a "sync unsure" chapter, so no word times either
                if (!burst) {
                    store.setWordVersion(bookId, audioChapter, com.trnzdeus.reed.sync.words.WordAligner.VERSION)
                    if (startsOn) store.saveStartCorrections(bookId, audioChapter, emptyList(), com.trnzdeus.reed.sync.words.StartRule.VERSION)
                }
                return SyncStatus.Synced
            }
            val book = repository.bookForListening(bookId) ?: return SyncStatus.Failed("Book not found")
            val durations = withContext(Dispatchers.IO) { book.audioFiles.map { AudioFiles.durationOf(it) ?: error("Unknown length: ${it.name}") } }
            // Step 47: word times from older word rules (no confidence or onset) are done again from scratch
            if (store.hasOldWordTimings(bookId, audioChapter)) store.forgetOldWords(bookId, audioChapter)
            // the pieces' text windows come from the aligner's starts (before any correction from the word times), except a
            // start the picture pass moved (Step 52c): that one is where the sentence really starts
            val startRows = store.startRows(bookId, text.range).associateBy { it.id }
            val moved = store.pictureStarts(bookId, audioChapter, startRows)
            val saved = startRows.mapValues { (id, it) -> (moved[id] ?: it.alignedMs ?: it.startMs) - chapter.startMs }
            val starts = text.sentences.map { saved[it.id] ?: return SyncStatus.Synced }
            val texts = text.sentences.map { it.text }
            // what's done already (pieces that worked): never done twice
            val done = store.wordPieces(bookId, audioChapter).filter { it.failed == null }.map { (it.startMs - chapter.startMs) until (it.endMs - chapter.startMs) }
            val from = ((fromMs ?: chapter.startMs) - chapter.startMs).coerceIn(0, chapterMs)
            val to = ((toMs ?: chapter.endMs) - chapter.startMs).coerceIn(from, chapterMs)
            val pieces = com.trnzdeus.reed.sync.words.WordPlan.pieces(chapterMs, starts, fromMs = from, toMs = to)
                .filter { p -> done.none { p.keepFromMs >= it.first && p.keepToMs <= it.last + 1 } }
            var timed = 0
            var failed = 0
            var decodeMs = 0L
            var scoreMs = 0L
            var loadMs = 0L
            var batches = 0
            // one scratch file per piece, so several decoders can fill them at once (deleted at the end)
            val spool = (loudnessCache ?: File(System.getProperty("java.io.tmpdir") ?: ".")).resolve("words-$bookId-$audioChapter")
            try {
                withContext(dispatcher) {
                    spool.mkdirs()
                    for (batch in pieces.chunked(WORD_BATCH)) {
                        // 1. decode the batch's pieces, [maxDecoders] at once (a piece that can't be decoded is recorded as failed)
                        val sizes = IntArray(batch.size) { -1 }
                        val next = java.util.concurrent.atomic.AtomicInteger(0)
                        val d0 = SystemClock.elapsedRealtime()
                        kotlinx.coroutines.coroutineScope {
                            repeat(maxDecoders.coerceIn(1, batch.size)) {
                                launch(decodeDispatcher) {
                                    ClipDecoder().use { decoder ->
                                        while (true) {
                                            val i = next.getAndIncrement()
                                            if (i >= batch.size) break
                                            val p = batch[i]
                                            try {
                                                val x = decoder.decode(book.audioFiles, durations, chapter.startMs + p.startMs, chapter.startMs + p.endMs)
                                                val bytes = java.nio.ByteBuffer.allocate(x.size * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                                                bytes.asFloatBuffer().put(x)
                                                spool.resolve("$i.f32").writeBytes(bytes.array())
                                                sizes[i] = x.size
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                Log.w(TAG, "Words: piece at ${(chapter.startMs + p.startMs) / 1000} s couldn't be decoded: $e")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        decodeMs += SystemClock.elapsedRealtime() - d0
                        for ((i, p) in batch.withIndex()) if (sizes[i] < 0) {
                            failed++
                            store.saveWordPiece(bookId, audioChapter, com.trnzdeus.reed.data.WordPiece(chapter.startMs + p.keepFromMs,
                                chapter.startMs + p.keepToMs, 0, "couldn't decode", System.currentTimeMillis()), emptyList())
                        }
                        // 2. the model only for scoring them, then closed (a burst, which playback waits for, gets 4 threads)
                        model.open(if (burst) com.trnzdeus.reed.speech.ModelSpeech.BURST_THREADS else com.trnzdeus.reed.speech.ModelSpeech.THREADS).use { session ->
                            loadMs += session.loadMs
                            batches++
                            for ((i, p) in batch.withIndex()) {
                                if (sizes[i] < 0) continue
                                val file = spool.resolve("$i.f32")
                                val x = FloatArray(sizes[i])
                                java.nio.ByteBuffer.wrap(file.readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(x)
                                file.delete()
                                val s0 = SystemClock.elapsedRealtime()
                                val r = com.trnzdeus.reed.sync.words.WordAligner.align(p, texts, x, session.scores(x), session.tokens)
                                scoreMs += SystemClock.elapsedRealtime() - s0
                                val rows = com.trnzdeus.reed.sync.words.WordAligner.merge(r.words).map { w ->
                                    com.trnzdeus.reed.data.WordTiming(text.sentences[w.sentenceIndex].id, w.char,
                                        chapter.startMs + w.startMs, w.endMs?.let { chapter.startMs + it }, w.confidence,
                                        w.onsetMs?.let { chapter.startMs + it })
                                }
                                timed += rows.size
                                store.saveWordPiece(bookId, audioChapter, com.trnzdeus.reed.data.WordPiece(chapter.startMs + p.keepFromMs,
                                    chapter.startMs + p.keepToMs, rows.size, null, System.currentTimeMillis()), rows, announce = burst)
                            }
                        }
                    }
                }
            } finally {
                spool.deleteRecursively()
            }
            if (!burst) store.setWordVersion(bookId, audioChapter, com.trnzdeus.reed.sync.words.WordAligner.VERSION)
            // Step 47: sentence starts from the first words (after a burst too, so a place you jumped to gets them at once)
            if (startsOn) correctStarts(bookId, audioChapter, chapter, text, complete = !burst)
            val totalMs = SystemClock.elapsedRealtime() - began
            val audioMs = pieces.sumOf { it.keepToMs - it.keepFromMs }
            Log.i(TAG, "Words for audio chapter $audioChapter${if (burst) " (catch-up ${from / 1000}–${to / 1000} s)" else ""}: " +
                "${pieces.size} pieces, $timed words timed, $failed pieces failed | decode $decodeMs ms | model load $loadMs ms " +
                "($batches batches) | score+align $scoreMs ms | total $totalMs ms | %.1f× real time | peak memory %d MB".format(
                    audioMs.toDouble() / totalMs.coerceAtLeast(1), com.trnzdeus.reed.speech.ModelSpeech.peakMemoryMb()))
            SyncStatus.Synced
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Words for audio chapter $audioChapter failed", e)
            SyncStatus.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * Step 47 (docs/results-starts.md): moves sentence starts to their first spoken words where the word times are sure
     * (sync-engine `StartRule`), always from the aligner's own starts (`aligned_ms`), so it can be redone. The listener's
     * corrections (and the sentences next to them) and kept landmarks keep their starts. Only the starts change; [complete]
     * (a whole word pass, not a burst) also marks the chapter done with these rules. No model, no decoding: database and
     * maths only.
     */
    suspend fun correctStarts(bookId: String, audioChapter: Int, chapter: BookChapter, text: ChapterSentences, complete: Boolean) {
        val t0 = SystemClock.elapsedRealtime()
        val rows = store.startRows(bookId, text.range).associateBy { it.id }
        // Step 52c: a start the picture pass moved is kept like a landmark (its moved start, never moved back or crossed)
        val pictureMoved = store.pictureStarts(bookId, audioChapter, rows)
        val base = text.sentences.map { (rows[it.id] ?: return).let { r -> (pictureMoved[it.id] ?: r.alignedMs ?: r.startMs) - chapter.startMs } }
        val index = text.sentences.withIndex().associate { it.value.id to it.index }
        val words = store.wordTimings(bookId, audioChapter).mapNotNull { w ->
            index[w.id]?.let { k ->
                com.trnzdeus.reed.sync.words.WordTime(k, w.char, w.startMs - chapter.startMs, w.endMs?.minus(chapter.startMs), w.confidence,
                    w.onsetMs?.minus(chapter.startMs))
            }
        }
        val firstClause = store.clauseStarts(bookId, text.range).groupBy { it.id }.mapValues { (_, c) -> c.minOf { it.startMs } - chapter.startMs }
        val fixed = HashSet<Int>()
        // the listener's corrections win (and keep the sentences on either side), landmarks stay anchors
        for (l in landmarks?.forRange(bookId, text.range).orEmpty()) index[l.sentence]?.let { k -> fixed += (k - 1)..(k + 1) }
        for (l in store.autoLandmarks(bookId, audioChapter)) if (l.kept) l.sentence?.let { index[it] }?.let { fixed += it }
        for (id in pictureMoved.keys) index[id]?.let { fixed += it }
        val result = com.trnzdeus.reed.sync.words.StartRule.apply(
            com.trnzdeus.reed.sync.words.StartRule.Input(
                base,
                text.sentences.map { s -> com.trnzdeus.reed.sync.landmarks.SpokenWords.of(s.text).map { it.char }.distinct() },
                words,
                text.sentences.map { firstClause[it.id] },
                fixed,
            ),
        )
        val changed = text.sentences.mapIndexedNotNull { k, s ->
            val moved = result.why[k] == com.trnzdeus.reed.sync.words.StartRule.Why.MOVED
            // a picture move keeps its own row as it is (the moved start, the aligner's start beside it)
            val row = rows[s.id]?.takeIf { s.id in pictureMoved }
                ?: com.trnzdeus.reed.data.StartRow(s.id, chapter.startMs + result.starts[k], if (moved) chapter.startMs + base[k] else null)
            row.takeIf { rows[s.id] != it }
        }
        if (changed.isNotEmpty() || complete) {
            store.saveStartCorrections(bookId, audioChapter, changed, if (complete) com.trnzdeus.reed.sync.words.StartRule.VERSION else null)
        }
        val shifts = text.sentences.indices.filter { result.why[it] == com.trnzdeus.reed.sync.words.StartRule.Why.MOVED }
            .map { kotlin.math.abs(result.starts[it] - base[it]) }
        Log.i(TAG, "Starts for audio chapter $audioChapter${if (complete) "" else " (after a catch-up)"}: ${result.moved} of " +
            "${text.sentences.size} moved to their first word (${shifts.count { it > 300 }} by > 0.3 s, largest ${shifts.maxOrNull() ?: 0} ms), " +
            "${changed.size} rows saved; " + result.why.groupingBy { it }.eachCount().entries.joinToString { "${it.key} ${it.value}" } +
            " | ${SystemClock.elapsedRealtime() - t0} ms")
    }

    /** The word times of an audio chapter, and the stretches already done (whole-book ms), for the queue and the screen. */
    suspend fun wordCoverage(bookId: String, audioChapter: Int): List<LongRange> =
        store.wordPieces(bookId, audioChapter).filter { it.failed == null }.map { it.startMs until it.endMs }

    // ---- Step 45: landmarks ------------------------------------------------------------------------------------------

    private fun cacheFile(bookId: String, chapter: BookChapter) =
        loudnessCache?.resolve("$bookId-${chapter.startMs}-${chapter.endMs}.f32")

    private fun keepLoudness(bookId: String, chapter: BookChapter, frames: FloatArray) {
        val f = cacheFile(bookId, chapter) ?: return
        try {
            f.parentFile?.mkdirs()
            val bytes = java.nio.ByteBuffer.allocate(frames.size * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            bytes.asFloatBuffer().put(frames)
            f.writeBytes(bytes.array())
        } catch (e: java.io.IOException) {
            Log.w(TAG, "Couldn't keep the loudness for the landmark pass: $e")
        }
    }

    private fun keptLoudness(bookId: String, chapter: BookChapter, frames: Int): FloatArray? {
        val f = cacheFile(bookId, chapter)?.takeIf(File::exists) ?: return null
        val bytes = java.nio.ByteBuffer.wrap(f.readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        if (bytes.remaining() != frames) return null
        return FloatArray(frames).also { bytes.get(it) }
    }

    /**
     * Step 45: improves a chapter that is already synced with landmarks (CLAUDE.md "Step 4"): listens to its opening, a
     * piece every 3 minutes and where the aligner is least sure (ClipPlan), matches what the speech model heard to the text,
     * filters and snaps it (Landmarks), aligns the chapter again with them as anchors (the user's own corrections always
     * win) and saves the new timings with what was heard, in one go. Until then the chapter keeps its timings. Never runs
     * before the chapter's normal sync, so opening a chapter is no slower.
     */
    suspend fun landmarkPass(
        bookId: String,
        audioChapter: Int,
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
        decodeDispatcher: CoroutineDispatcher = Dispatchers.IO,
        maxDecoders: Int = LoudnessMeter.MAX_PARTS,
    ): SyncStatus {
        val model = speech ?: return SyncStatus.Synced
        val began = SystemClock.elapsedRealtime()
        var cache: File? = null
        var stopped = false
        return try {
            val chapters = chapterLoader.chapters(bookId)
            val chapter = chapters.getOrNull(audioChapter) ?: return SyncStatus.NoText
            cache = cacheFile(bookId, chapter)
            val synced = store.syncedChapter(bookId, audioChapter)
            if (!ChapterText.isUpToDate(synced, chapter)) return SyncStatus.Synced // its normal sync comes first
            synced!!
            val text = chapterSentences(bookId, chapter) ?: return SyncStatus.Failed("Couldn't read the book")
            val book = repository.bookForListening(bookId) ?: return SyncStatus.Failed("Book not found")
            val durations = withContext(Dispatchers.IO) { book.audioFiles.map { AudioFiles.durationOf(it) ?: error("Unknown length: ${it.name}") } }
            val chapterMs = chapter.endMs - chapter.startMs
            val saved = store.sentenceStarts(bookId, text.range).associate { it.id to it.startMs - chapter.startMs }
            val starts = text.sentences.map { saved[it.id] ?: return SyncStatus.Synced }
            val check = SectionCheck.check(ChapterText.words(text.sentences), chapterMs)
            val heard = ArrayList<com.trnzdeus.reed.data.AutoLandmark>()
            val now = System.currentTimeMillis()

            // 1. the loudness (kept from the normal sync, or measured again for a chapter synced before Step 45)
            val frameCount = ((chapterMs + 9) / 10).toInt()
            val loudnessStart = SystemClock.elapsedRealtime()
            val frames = keptLoudness(bookId, chapter, frameCount) ?: LoudnessMeter().measure(
                book.audioFiles, durations, chapter.startMs, chapter.endMs, dispatcher, decodeDispatcher, maxDecoders,
            ).frames
            val loudnessMs = SystemClock.elapsedRealtime() - loudnessStart
            val length = wordLengths?.forTexts(text.sentences.map(ChapterText::spoken))
            val toAlign = ChapterText.forAligner(text.sentences, length)
            val window = ChapterText.firstStartWindowMs(chapters, audioChapter, durations.runningFold(0L) { a, d -> a + d }.dropLast(1))
            var outcome: com.trnzdeus.reed.sync.landmarks.LandmarkAlign.Outcome<com.trnzdeus.reed.epub.SentenceId>? = null
            var found: com.trnzdeus.reed.sync.landmarks.Landmarks.Result? = null
            var decodeMs = 0L
            var recogniseMs = 0L
            var loadMs = 0L
            var pieces = 0
            if (!check.unsure) {
                // 2. listen: the planned 15 s pieces. All are decoded first (into a scratch file, 960 KB a piece), and
                //    only then is the model loaded, for the listening alone, and closed straight after: the model is
                //    the big part of the memory, and decoding takes 4–5× longer than listening (measured in Step 45).
                val plan = com.trnzdeus.reed.sync.landmarks.ClipPlan.plan(chapterMs, starts, toAlign.map { it.units ?: 0.0 })
                val clips = ArrayList<com.trnzdeus.reed.sync.landmarks.Landmarks.Clip>()
                val spool = (loudnessCache ?: File(System.getProperty("java.io.tmpdir") ?: ".")).resolve("clips-$bookId-$audioChapter.f32")
                try {
                    withContext(dispatcher) {
                        spool.parentFile?.mkdirs()
                        val sizes = ArrayList<Int>()
                        ClipDecoder().use { decoder ->
                            java.io.BufferedOutputStream(spool.outputStream()).use { out ->
                                for (p in plan) {
                                    val d0 = SystemClock.elapsedRealtime()
                                    val samples = decoder.decode(book.audioFiles, durations, chapter.startMs + p.startMs, chapter.startMs + p.endMs)
                                    val bytes = java.nio.ByteBuffer.allocate(samples.size * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                                    bytes.asFloatBuffer().put(samples)
                                    out.write(bytes.array())
                                    sizes += samples.size
                                    decodeMs += SystemClock.elapsedRealtime() - d0
                                }
                            }
                        }
                        model.open().use { session ->
                            loadMs = session.loadMs
                            java.io.DataInputStream(java.io.BufferedInputStream(spool.inputStream())).use { input ->
                                for ((i, p) in plan.withIndex()) {
                                    val bytes = ByteArray(sizes[i] * 4)
                                    input.readFully(bytes)
                                    val samples = FloatArray(sizes[i])
                                    java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(samples)
                                    val r0 = SystemClock.elapsedRealtime()
                                    val words = session.recognise(samples).flatMap { w ->
                                        com.trnzdeus.reed.sync.landmarks.SpokenWords.heard(w.text).map { x ->
                                            com.trnzdeus.reed.sync.landmarks.LandmarkMatcher.Heard(x, p.startMs + w.startMs)
                                        }
                                    }
                                    recogniseMs += SystemClock.elapsedRealtime() - r0
                                    clips += com.trnzdeus.reed.sync.landmarks.Landmarks.Clip(p.startMs, p.endMs, words)
                                    pieces++
                                }
                            }
                        }
                    }
                } finally {
                    spool.delete()
                }
                // 3. match, filter, snap; then align again with them (the user's own corrections always win)
                val indexOf = text.sentences.withIndex().associate { it.value.id to it.index }
                val user = landmarks?.forRange(bookId, text.range).orEmpty().filter { it.sentence in indexOf && it.audioMs in chapter.startMs..chapter.endMs }
                val userAnchors = user.map { com.trnzdeus.reed.sync.align.Anchor(indexOf.getValue(it.sentence), it.audioMs - chapter.startMs, NarratorHereRules.SLACK_MS) }
                val pauses = com.trnzdeus.reed.sync.align.Pauses.detect(frames)
                val result = com.trnzdeus.reed.sync.landmarks.Landmarks.find(
                    text.sentences.map { it.text }, starts, pauses, chapterMs, clips,
                    user = userAnchors.map { com.trnzdeus.reed.sync.landmarks.Landmarks.UserPoint(it.sentenceIndex, it.atMs) },
                    fileStart = window > 10_000,
                )
                found = result
                val prior = com.trnzdeus.reed.sync.align.NarratorLearning.typical(
                    store.habits(bookId).filter { it.audioChapter != audioChapter }.map(NarratorHabitsMapping::fromStore),
                )
                outcome = withContext(dispatcher) {
                    com.trnzdeus.reed.sync.landmarks.LandmarkAlign.align(frames, toAlign, window, com.trnzdeus.reed.sync.align.AlignerSettings(), userAnchors, result, prior)
                }
                val leftOut = outcome!!.leftOut.map { it.sentenceIndex }.toSet()
                fun row(l: com.trnzdeus.reed.sync.landmarks.Landmarks.Landmark, kept: Boolean, reason: String?) = com.trnzdeus.reed.data.AutoLandmark(
                    text.sentences[l.sentenceIndex].id, chapter.startMs + l.atMs, chapter.startMs + l.heardMs, l.inside, kept, reason, l.score,
                    chapter.startMs + l.clipStartMs, now,
                )
                for (l in result.kept) {
                    val notUsed = outcome!!.how == com.trnzdeus.reed.sync.landmarks.LandmarkAlign.How.NOT_USED || l.sentenceIndex in leftOut
                    heard += row(l, !notUsed, if (notUsed) "the aligner couldn't fit it" else null)
                }
                for (l in result.rejected) heard += row(l, false, l.reason)
                for (r in result.refused) heard += com.trnzdeus.reed.data.AutoLandmark(null, null, null, false, false, r.reason, r.score, chapter.startMs + r.clipStartMs, now)
            }
            // 4. save: the improved timings (or the same ones, when nothing could be used) with what was heard
            val learned = outcome?.learned
            val alignStart = SystemClock.elapsedRealtime()
            val newStarts = learned?.aligned?.map { SentenceStart(it.id, chapter.startMs + it.startMs) }
                ?: text.sentences.map { SentenceStart(it.id, chapter.startMs + saved.getValue(it.id)) }
            val clauses = learned?.aligned?.flatMap { a -> a.clauses.map { ClauseStart(a.id, it.char, chapter.startMs + it.startMs) } }
                ?: store.clauseStarts(bookId, text.range)
            val habits = learned?.own?.let { NarratorHabitsMapping.toStore(audioChapter, it) }
                ?: store.habits(bookId).firstOrNull { it.audioChapter == audioChapter }
            store.saveLandmarkPass(
                bookId,
                synced.copy(syncedAt = if (learned != null) now else synced.syncedAt, landmarkVersion = com.trnzdeus.reed.sync.landmarks.Landmarks.VERSION),
                text.range, newStarts, clauses, habits, heard,
            )
            val totalMs = SystemClock.elapsedRealtime() - began
            val moved = if (learned == null) 0 else newStarts.count { kotlin.math.abs(it.startMs - chapter.startMs - saved.getValue(it.id)) > 500 }
            Log.i(TAG, "Landmarks for audio chapter $audioChapter: ${if (check.unsure) "sync unsure, none tried" else
                "$pieces pieces (${pieces * 15} s heard), ${found?.kept?.size ?: 0} kept, ${found?.rejected?.size ?: 0} rejected, " +
                    "${found?.refused?.size ?: 0} clips gave none; ${outcome?.how}"}; $moved sentences moved > 0.5 s | " +
                "loudness $loudnessMs ms | model load $loadMs ms | decode $decodeMs ms | recognise $recogniseMs ms | " +
                "align+save ${SystemClock.elapsedRealtime() - alignStart} ms | total $totalMs ms | %.1f× real time | peak memory %d MB".format(
                    chapterMs.toDouble() / totalMs.coerceAtLeast(1), com.trnzdeus.reed.speech.ModelSpeech.peakMemoryMb()))
            if (check.unsure) SyncStatus.Unsure(check.describe()) else SyncStatus.Synced
        } catch (e: CancellationException) {
            stopped = true // (stopped for something more urgent: the kept loudness waits for the pass to resume)
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Landmarks for audio chapter $audioChapter failed", e)
            SyncStatus.Failed(e.message ?: e.javaClass.simpleName)
        } finally {
            if (!stopped) cache?.delete() // the kept loudness is only for this pass
        }
    }

    private companion object {
        const val TAG = "ChapterSyncer"
        const val GUESS_REASON = "no placement fitted the pauses: the sentences were spread evenly"
        /** Step 46: pieces decoded per batch before the model is loaded to score them (~3.5 min of audio, ~15 MB of scratch). */
        const val WORD_BATCH = 16
    }
}
