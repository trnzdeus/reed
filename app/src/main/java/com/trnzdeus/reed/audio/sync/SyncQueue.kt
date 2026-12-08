package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.audio.ChapterSync
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.SyncedChapter
import com.trnzdeus.reed.sync.align.PauseRhythmAligner
import kotlinx.coroutines.CancellationException
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

/**
 * Prepares (syncs) audio chapters before you reach them (Step 30), one chapter at a time, in the order [SyncPlan]
 * decides. Each finished chapter is saved at once, so a stop halfway loses only the chapter in progress.
 *
 * - Chapters you're waiting for (playing, just opened, the next one) are done straight away ([SyncPlan.Kind.NOW]).
 * - The rest only while the background work ([PrepareSyncWorker]) runs: it pauses on low battery and keeps going when
 *   the app is closed. Those use low-priority threads and fewer decoders at once, so playback keeps its room.
 * - A new chapter to wait for stops a chapter in progress that isn't it (that one is simply done again later).
 * - Step 41h: a chapter that fails is tried again after [RETRY_WAITS_MS] (30 s, 2 min, 10 min); if the last try fails
 *   too it waits for "Retry" in the Chapters panel ([failed], [retry]). An app restart forgets failures, as before.
 */
class SyncQueue(
    private val source: Source,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit = {},
) {
    /** What the queue needs from the rest of Reed (a fake one in tests). */
    interface Source {
        /** The books to prepare: with audio, not being removed. */
        suspend fun books(): List<Book>
        suspend fun chapters(bookId: String): List<BookChapter>
        suspend fun synced(bookId: String): List<SyncedChapter>
        /**
         * Syncs one chapter and saves it at once. [waitedFor]: you're waiting for it (full speed), else low priority.
         * [force]: even if it's synced (a re-sync; the old sync stays until the new one is saved).
         */
        suspend fun sync(bookId: String, audioChapter: Int, waitedFor: Boolean, force: Boolean, post: (SyncStatus) -> Unit): SyncStatus
        /** Chapters you asked for ("Prepare…" = false, "Re-sync" = true). */
        suspend fun requests(bookId: String): Map<Int, Boolean> = emptyMap()
        suspend fun clearRequest(bookId: String, audioChapter: Int) {}
        /** May chapters be prepared ahead right now (the battery switches)? Never asked for the chapter you're in. */
        suspend fun aheadAllowed(): Boolean = true
        /** Step 45: do synced chapters get a landmark pass (the speech model)? */
        val landmarksOn: Boolean get() = false
        /** Step 45: the landmark pass of a synced chapter (saved in one go; its timings stay until then). */
        suspend fun landmarks(bookId: String, audioChapter: Int, waitedFor: Boolean): SyncStatus = SyncStatus.Synced
        /** Step 46: do synced chapters get word timings? */
        val wordsOn: Boolean get() = false

        /** Step 47: whether word-timed chapters get their sentence starts corrected (done by the word pick). */
        val startsOn: Boolean get() = false
        /** Step 46: the word pass of a chapter, or with [fromMs]..[toMs] (whole-book ms) a catch-up burst of that stretch. */
        suspend fun words(bookId: String, audioChapter: Int, fromMs: Long?, toMs: Long?, waitedFor: Boolean): SyncStatus = SyncStatus.Synced
        /** Step 46: the stretches of an audio chapter that already have word times (whole-book ms). */
        suspend fun wordCoverage(bookId: String, audioChapter: Int): List<LongRange> = emptyList()
        /** Step 46: may a catch-up burst run now? ("Pause below 20%"; "Only while charging" doesn't stop it: playback is waiting.) */
        suspend fun burstAllowed(): Boolean = true
        /** Step 52: do synced chapters get a picture pass (the words in their pictures)? */
        val picturesOn: Boolean get() = false
        /** Step 52: the audio chapters of [bookId] whose picture pass is done with the current versions. */
        suspend fun picturesDone(bookId: String): Set<Int> = emptySet()
        /** Step 52: the picture pass of a synced chapter (saved in one go). */
        suspend fun pictures(bookId: String, audioChapter: Int, waitedFor: Boolean): SyncStatus = SyncStatus.Synced
        /** R3: does [bookId] have chapter openings the listening check hasn't heard yet? */
        suspend fun openingNeeded(bookId: String): Boolean = false
        /** R3: the book's listening check (may pair its chapters again). */
        suspend fun opening(bookId: String, waitedFor: Boolean): SyncStatus = SyncStatus.Synced
        /** R3: is [status] of [bookId]'s chapter [chapter] doubted by the listening check (then Unsure)? */
        fun doubted(bookId: String, chapter: BookChapter?, status: SyncStatus): SyncStatus = status
    }

    /** The chapter being prepared right now, and how far it got (0…1), for the Chapters panel. */
    data class Working(val bookId: String, val audioChapter: Int, val progress: Float)

    private val lock = Any()

    // The book you're in (all guarded by [lock])
    private var focusBook: String? = null
    private var playing: Int? = null
    private var reading: Int? = null

    private var loop: Job? = null
    private var again = false // something changed while the loop was deciding it was done
    private var running: Pair<SyncPlan.Pick, Deferred<SyncStatus>>? = null
    private var aheadRunners = 0
    private val skip = mutableSetOf<Pair<String, Int>>() // no text, or "still unsynced after syncing": not this session
    /** Step 41h: chapters that failed; [Failure.waiting] = its next try isn't due yet (or it gave up). */
    private val failures = mutableMapOf<Pair<String, Int>, Failure>()
    private val retryTimers = mutableMapOf<Pair<String, Int>, Job>()

    private class Failure(val tries: Int, val waiting: Boolean) {
        val gaveUp get() = tries > RETRY_WAITS_MS.size
    }
    private val removed = mutableSetOf<String>()
    private var lastFinished: SyncPlan.Pick? = null
    @Volatile private var posts = 0 // how many statuses a running sync has posted (newer than a worked-out guess)
    private var heldBack = false // chapters ahead were waiting for the battery switches

    private val _working = MutableStateFlow<Working?>(null)
    val working: StateFlow<Working?> = _working.asStateFlow()

    private val _finished = MutableStateFlow(0)
    /** Goes up by one every time a chapter is saved (screens showing which chapters are ready look again). */
    val finished: StateFlow<Int> = _finished.asStateFlow()

    private val _state = MutableStateFlow<ChapterSyncState?>(null)
    /** How the sync of the chapter playing stands (what the player pill shows). */
    val state: StateFlow<ChapterSyncState?> = _state.asStateFlow()

    private val _failed = MutableStateFlow<Set<Pair<String, Int>>>(emptySet())
    /** Step 41h: chapters (book, audio chapter) whose every try failed: the Chapters panel shows "Couldn't prepare". */
    val failed: StateFlow<Set<Pair<String, Int>>> = _failed.asStateFlow()

    private val _idle = MutableStateFlow(true)
    /** True when nothing is left to do (for the background work: then it can finish). */
    val idle: StateFlow<Boolean> = _idle.asStateFlow()

    /** The chapter playing in [bookId] changed (or playback started): sync it now if needed, then the next one. */
    fun playing(bookId: String, audioChapter: Int) = changeFocus(bookId) { playing = audioChapter }

    // ---- Step 46: the playhead, for catch-up bursts ----

    private class Playhead(val bookId: String, val audioChapter: Int, val positionMs: Long, val isPlaying: Boolean)
    private var playhead: Playhead? = null // (guarded by [lock])
    private var lastBurstCheckMs = Long.MIN_VALUE

    /**
     * Step 46: where playback is (whole-book ms), told by the player several times a second. On a jump (a seek, a
     * chapter change, play or pause) or every [BURST_CHECK_MS] of listening, the queue looks whether the next minutes have
     * word times; if not, a catch-up burst goes first (a word pass running ahead of the playhead is stopped for it; what
     * it finished is kept).
     */
    fun playhead(bookId: String, audioChapter: Int, positionMs: Long, isPlaying: Boolean) {
        if (!source.wordsOn) return
        val (look, stopBurst) = synchronized(lock) {
            val prev = playhead
            playhead = Playhead(bookId, audioChapter, positionMs, isPlaying)
            val jumped = prev == null || prev.bookId != bookId || prev.audioChapter != audioChapter || prev.isPlaying != isPlaying ||
                abs(positionMs - prev.positionMs) > JUMP_MS
            val due = isPlaying && positionMs - lastBurstCheckMs >= BURST_CHECK_MS
            if (jumped || due) lastBurstCheckMs = positionMs
            // a burst for a place you've left (a seek, a chapter change, a pause) stops; the next one starts where you are
            val r = running
            val leftBurst = jumped && r != null && r.first.burst && (r.first.bookId != bookId || r.first.audioChapter != audioChapter ||
                !isPlaying || positionMs !in (r.first.fromMs ?: 0)..(r.first.toMs ?: 0))
            (jumped || due) to (if (leftBurst) r else null)
        }
        stopBurst?.let { log("Stopped the catch-up burst of audio chapter ${it.first.audioChapter} (you moved)"); it.second.cancel() }
        if (!look) return
        scope.launch {
            val need = burstFor(bookId, audioChapter) ?: return@launch
            if (!source.burstAllowed()) return@launch
            synchronized(lock) {
                val r = running
                // the burst can't wait for work prepared ahead: stop it (it resumes after, keeping what it finished)
                if (r != null && r.first.kind == SyncPlan.Kind.AHEAD) {
                    log("Paused ${r.first.kind} work on audio chapter ${r.first.audioChapter} for a catch-up burst at ${need.fromMs / 1000} s")
                    r.second.cancel()
                }
            }
            kick()
        }
    }

    /** The stretch ahead of the playhead that needs a burst, or null (it's timed, not playing, or not this chapter). */
    private suspend fun burstFor(bookId: String, audioChapter: Int): SyncPlan.Burst? {
        val p = synchronized(lock) { playhead }?.takeIf { it.bookId == bookId && it.audioChapter == audioChapter && it.isPlaying } ?: return null
        val chapter = source.chapters(bookId).getOrNull(audioChapter) ?: return null
        // only a chapter ready for word times: synced now, its landmark pass done (or landmarks off), its word pass not
        // complete. (Found in Step 46's playback check: asking for a burst before the landmarks were done stopped the
        // landmark pass every 15 s, and the burst it waited for could never start.)
        val synced = source.synced(bookId).firstOrNull { it.audioChapter == audioChapter && it.startMs == chapter.startMs && it.endMs == chapter.endMs }
            ?: return null
        if (synced.engineVersion != PauseRhythmAligner.ENGINE_VERSION) return null
        if (source.landmarksOn && synced.landmarkVersion != com.trnzdeus.reed.sync.landmarks.Landmarks.VERSION) return null
        if (synced.wordVersion == com.trnzdeus.reed.sync.words.WordAligner.VERSION) return null
        val end = minOf(p.positionMs + BURST_AHEAD_MS, chapter.endMs)
        if (end <= p.positionMs) return null
        // how far from the playhead the word times reach with no gap
        var at = p.positionMs
        for (r in source.wordCoverage(bookId, audioChapter).sortedBy { it.first }) if (r.first <= at + COVER_SLACK_MS && r.last >= at) at = r.last + 1
        if (at >= end) return null
        val from = maxOf(p.positionMs, at - COVER_SLACK_MS)
        return SyncPlan.Burst(audioChapter, from, minOf(from + BURST_MS, chapter.endMs))
    }

    /** You opened [bookId], or jumped to another chapter of it while reading: that chapter goes to the front. */
    fun reading(bookId: String, audioChapter: Int?) = changeFocus(bookId) { reading = audioChapter }

    /** Stops [bookId]'s chapter in progress and never prepares it again (it's being removed). */
    fun cancel(bookId: String) {
        synchronized(lock) {
            removed += bookId
            if (focusBook == bookId) { focusBook = null; playing = null; reading = null }
            running?.takeIf { it.first.bookId == bookId }?.second?.cancel()
            failures.keys.filter { it.first == bookId }.forEach { forget(it) }
            publishFailed()
        }
    }

    /**
     * RW2: a "Narrator is here" anchor was saved for [audioChapter] (and its re-sync asked for). If that chapter's sentences
     * are being synced right now, that sync read the corrections before the anchor existed: it stops (its request stays),
     * so the chapter is synced again from the start with the anchor. Its other passes (landmarks, words…) aren't touched.
     */
    fun restartSync(bookId: String, audioChapter: Int) {
        val stopped = synchronized(lock) {
            running?.takeIf { (p, _) -> p.bookId == bookId && p.audioChapter == audioChapter && !p.landmarks && !p.words && !p.pictures && !p.opening }
                ?.second?.cancel() != null
        }
        if (stopped) log("Audio chapter $audioChapter of $bookId: its sync stopped for a new correction; it starts again with it")
        kick()
    }

    /** Step 41h: "Retry" in the Chapters panel: tries a chapter that gave up (or is waiting for its next try) now. */
    fun retry(bookId: String, audioChapter: Int) {
        synchronized(lock) {
            forget(bookId to audioChapter)
            publishFailed()
        }
        log("Retry asked for audio chapter $audioChapter of $bookId")
        postPlayingStatus()
        kick()
    }

    private fun forget(key: Pair<String, Int>) { // (under [lock])
        failures.remove(key)
        retryTimers.remove(key)?.cancel()
    }

    /** Step 46: a word pass or a catch-up burst; quiet like a landmark pass (the chapter is already usable). */
    private suspend fun words(pick: SyncPlan.Pick) {
        val waitedFor = pick.burst || synchronized(lock) { focusBook == pick.bookId && playing == pick.audioChapter }
        log(if (pick.burst) "Catch-up burst for audio chapter ${pick.audioChapter} of ${pick.bookId}, ${(pick.fromMs ?: 0) / 1000}–${(pick.toMs ?: 0) / 1000} s"
            else "Words for audio chapter ${pick.audioChapter} of ${pick.bookId}")
        val status = coroutineScope {
            val job = async { source.words(pick.bookId, pick.audioChapter, pick.fromMs, pick.toMs, waitedFor) }
            synchronized(lock) { running = pick to job }
            try {
                job.await()
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                log("Stopped the word work of audio chapter ${pick.audioChapter} (something more urgent, or the background work paused)")
                null
            } finally {
                synchronized(lock) { running = null }
            }
        }
        when (status) {
            null -> {}
            is SyncStatus.Failed -> {
                log("Words for audio chapter ${pick.audioChapter} failed (${status.reason}); its sweep keeps the estimate")
                synchronized(lock) { wordSkip += pick.bookId to pick.audioChapter }
            }
            else -> _finished.value++
        }
        // a burst done: look again soon (the playhead may be near the next untimed stretch)
        if (pick.burst && status != null) synchronized(lock) { lastBurstCheckMs = Long.MIN_VALUE }
        lastFinished = if (status == null || status is SyncStatus.Failed) null else pick
    }

    /** R3: a book's listening check; quiet (nothing waits for it). A failure is logged and not tried again this session. */
    private suspend fun opening(pick: SyncPlan.Pick) {
        val waitedFor = synchronized(lock) { focusBook == pick.bookId && playing != null }
        log("Listening check of ${pick.bookId}")
        val status = coroutineScope {
            val job = async { source.opening(pick.bookId, waitedFor) }
            synchronized(lock) { running = pick to job }
            try {
                job.await()
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                log("Stopped the listening check of ${pick.bookId} (something more urgent, or the background work paused)")
                null
            } finally {
                synchronized(lock) { running = null }
            }
        }
        when (status) {
            null -> {}
            is SyncStatus.Failed -> {
                log("Listening check of ${pick.bookId} failed (${status.reason}); its chapters stay as they are")
                synchronized(lock) { openingSkip += pick.bookId }
            }
            else -> {
                // Done for the chapters known now; a one-file book is heard again once more of its chapters are found
                val known = source.chapters(pick.bookId).count { it.startFound }
                synchronized(lock) { openingDone[pick.bookId] = known }
                _finished.value++
                postPlayingStatus() // the chapter playing may be paired again or doubted now
            }
        }
        // (never [lastFinished]: its "picked again right after finishing" guard is about chapter syncs, and this pick's
        // chapter number 0 isn't a chapter)
        lastFinished = null
    }

    /** R3: books whose listening check failed this session (tried again after a restart). */
    private val openingSkip = HashSet<String>()

    /** R3: books whose listening check is done this session, with how many chapter starts were known then. */
    private val openingDone = HashMap<String, Int>()

    /** Step 52: a chapter's picture pass; quiet like a landmark pass (the chapter is already usable). */
    private suspend fun pictures(pick: SyncPlan.Pick) {
        val waitedFor = synchronized(lock) { focusBook == pick.bookId && (playing == pick.audioChapter || reading == pick.audioChapter) }
        log("Pictures for audio chapter ${pick.audioChapter} of ${pick.bookId}")
        val status = coroutineScope {
            val job = async { source.pictures(pick.bookId, pick.audioChapter, waitedFor) }
            synchronized(lock) { running = pick to job }
            try {
                job.await()
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                log("Stopped the picture pass of audio chapter ${pick.audioChapter} (something more urgent, or the background work paused)")
                null
            } finally {
                synchronized(lock) { running = null }
            }
        }
        when (status) {
            null -> {}
            is SyncStatus.Failed -> {
                log("Pictures for audio chapter ${pick.audioChapter} failed (${status.reason}); its sync stays as it is")
                synchronized(lock) { pictureSkip += pick.bookId to pick.audioChapter }
            }
            else -> _finished.value++
        }
        lastFinished = if (status == null || status is SyncStatus.Failed) null else pick
    }

    private fun publishFailed() { // (under [lock])
        _failed.value = failures.filterValues { it.gaveUp }.keys.toSet()
    }

    /** A try failed: wait a little longer each time before the next one, and give up after the last. */
    private fun failedOnce(pick: SyncPlan.Pick, reason: String) {
        val key = pick.bookId to pick.audioChapter
        synchronized(lock) {
            val tries = (failures[key]?.tries ?: 0) + 1
            failures[key] = Failure(tries, waiting = true)
            retryTimers.remove(key)?.cancel()
            val wait = RETRY_WAITS_MS.getOrNull(tries - 1)
            if (wait == null) {
                log("Audio chapter ${pick.audioChapter} of ${pick.bookId} failed again (try $tries of $MAX_TRIES): $reason; gave up until Retry")
            } else {
                log("Audio chapter ${pick.audioChapter} of ${pick.bookId} failed (try $tries of $MAX_TRIES): $reason; trying again in ${wait / 1000} s")
                retryTimers[key] = scope.launch {
                    delay(wait)
                    synchronized(lock) {
                        if (failures[key]?.tries == tries) failures[key] = Failure(tries, waiting = false)
                        retryTimers.remove(key)
                    }
                    log("Trying audio chapter ${pick.audioChapter} of ${pick.bookId} again (try ${tries + 1} of $MAX_TRIES)")
                    kick()
                }
            }
            publishFailed()
        }
    }

    /** Starts preparing what's needed now (if the loop isn't running already). */
    fun kick() {
        synchronized(lock) {
            again = true
            if (loop?.isActive == true) return
            _idle.value = false
            loop = scope.launch { run() }
        }
    }

    /**
     * Used by [PrepareSyncWorker]: also prepares the chapters ahead until nothing is left, or until the caller is stopped
     * (Android's constraints or time limit): then a chapter in progress that was only being prepared ahead is stopped too.
     * Returns false if chapters ahead are still waiting for the battery switches (then the worker tries again later).
     * Step 41h: it also waits for a failed chapter's next try, so tries 30 s and 2 min later happen while the work runs.
     */
    suspend fun prepareAhead(): Boolean {
        synchronized(lock) { aheadRunners++; heldBack = false }
        try {
            while (true) {
                kick()
                idle.first { it }
                // Step 41h: a failed chapter has a try to come (30 s, 2 min, 10 min): stay for it, then carry on. (If
                // Android's time limit stops the work first, WorkManager runs it again and the try happens then.)
                val waits = synchronized(lock) { retryTimers.values.toList() }
                if (waits.isEmpty()) break
                waits.joinAll()
            }
            return !synchronized(lock) { heldBack }
        } finally {
            synchronized(lock) {
                aheadRunners--
                if (aheadRunners == 0) running?.takeIf { it.first.kind == SyncPlan.Kind.AHEAD }?.second?.cancel()
            }
        }
    }

    private fun changeFocus(bookId: String, change: () -> Unit) {
        synchronized(lock) {
            if (focusBook != bookId) { focusBook = bookId; playing = null; reading = null }
            change()
            // Something you'll wait for came up: stop a chapter in progress that isn't it (one prepared ahead, or of a
            // chapter you've left); the loop then picks the right one first. If what you're in is already done, nothing stops.
            val r = running
            val (play, read) = playing to reading
            if (r != null && (r.first.bookId != bookId || (r.first.audioChapter != play && r.first.audioChapter != read))) {
                scope.launch {
                    if (needsSync(bookId, play) || needsSync(bookId, read)) {
                        // (Step 39b: everything it decodes stops at once, so the chapter you're in starts straight away)
                        log("Paused ${r.first.kind} work on audio chapter ${r.first.audioChapter} for the chapter you're in; it resumes after")
                        r.second.cancel()
                    }
                }
            }
        }
        postPlayingStatus()
        kick()
    }

    private suspend fun needsSync(bookId: String, audioChapter: Int?): Boolean {
        audioChapter ?: return false
        val chapters = source.chapters(bookId)
        val chapter = chapters.getOrNull(audioChapter) ?: return false
        if (!SyncPlan.hasText(chapters, audioChapter)) return false
        return !ChapterText.isUpToDate(source.synced(bookId).firstOrNull { it.audioChapter == audioChapter }, chapter)
    }

    /** What the pill shows for the chapter playing: synced, nothing to sync, being synced, or waiting its turn. */
    private fun postPlayingStatus() {
        val (bookId, chapter) = synchronized(lock) { (focusBook ?: return) to (playing ?: return) }
        scope.launch {
            val r = synchronized(lock) { running }
            if (r != null && r.first.bookId == bookId && r.first.audioChapter == chapter && !r.first.opening) return@launch // it posts itself
            val seen = posts // if a sync posts meanwhile, its news is newer than what's worked out here
            val chapters = source.chapters(bookId)
            val failed = synchronized(lock) { (bookId to chapter).let { it in skip || it in failures } }
            val status = when {
                !SyncPlan.hasText(chapters, chapter) -> SyncStatus.NoText
                failed -> SyncStatus.Failed("Couldn't sync this chapter")
                !needsSync(bookId, chapter) -> chapters.getOrNull(chapter)?.let { c ->
                    source.doubted(bookId, c, ChapterText.statusOf(source.synced(bookId).firstOrNull { it.audioChapter == chapter }, c))
                } ?: SyncStatus.Synced
                else -> SyncStatus.Syncing(0f)
            }
            synchronized(lock) {
                if (focusBook == bookId && playing == chapter && posts == seen) _state.value = ChapterSyncState(bookId, chapter, status)
            }
        }
    }

    private suspend fun run() {
        while (true) {
            val pick = try {
                nextPick()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("Couldn't plan the next chapter: $e")
                null
            }
            if (pick == null) {
                synchronized(lock) {
                    if (!again) {
                        _idle.value = true
                        loop = null
                        return
                    }
                }
                continue
            }
            if (pick == lastFinished) {
                // Just finished, yet still wanted: something is off (it would loop forever); leave it for this session
                log("Audio chapter ${pick.audioChapter} of ${pick.bookId} is still unsynced after syncing; skipped")
                synchronized(lock) { skip += pick.bookId to pick.audioChapter }
                continue
            }
            prepare(pick)
        }
    }

    private class Snapshot(val focus: String?, val playing: Int?, val reading: Int?, val ahead: Boolean, val skip: Set<Pair<String, Int>>, val removed: Set<String>, val skipLandmarks: Set<Pair<String, Int>>, val skipWords: Set<Pair<String, Int>>, val skipPictures: Set<Pair<String, Int>>, val skipOpenings: Set<String> = emptySet(), val openingDone: Map<String, Int> = emptyMap())

    /** Step 45: chapters whose landmark pass failed this session (tried again after a restart; their sync is fine). */
    private val landmarkSkip = HashSet<Pair<String, Int>>()

    /** Step 46: chapters whose word pass failed this session (the same). */
    private val wordSkip = HashSet<Pair<String, Int>>()

    /** Step 52: chapters whose picture pass failed this session (the same). */
    private val pictureSkip = HashSet<Pair<String, Int>>()

    private suspend fun nextPick(): SyncPlan.Pick? {
        val now = synchronized(lock) {
            again = false
            // A failed chapter waits for its next try (or for Retry, once it gave up)
            val notNow = skip + failures.filterValues { it.waiting }.keys
            Snapshot(focusBook, playing, reading, aheadRunners > 0, notNow, removed.toSet(), landmarkSkip.toSet(), wordSkip.toSet(), pictureSkip.toSet(), openingSkip.toSet(), openingDone.toMap())
        }
        val ahead = now.ahead && source.aheadAllowed()
        val books = source.books()
            .filter { it.id !in now.removed }
            .sortedWith(compareByDescending<Book> { it.id == now.focus }.thenByDescending { maxOf(it.bookmarkAt ?: 0, it.listenedAt ?: 0) })
        val states = books.mapNotNull { book ->
            val chapters = source.chapters(book.id).ifEmpty { return@mapNotNull null }
            val synced = source.synced(book.id)
            // A saved sync counts only for the same stretch of audio and the same text (if the chapter finder moved a
            // chapter, or its sentences changed, it's redone; W8d: the same rule as the pill's)
            val matching = synced.filter { s -> chapters.getOrNull(s.audioChapter)?.let { ChapterText.samePairing(s, it) } == true }
            val inIt = book.id == now.focus
            SyncPlan.BookState(
                book.id, chapters,
                upToDate = matching.filter { it.engineVersion == PauseRhythmAligner.ENGINE_VERSION }.map { it.audioChapter }.toSet(),
                needsLandmarks = if (!source.landmarksOn) emptySet() else matching.filter {
                    it.engineVersion == PauseRhythmAligner.ENGINE_VERSION && it.landmarkVersion != com.trnzdeus.reed.sync.landmarks.Landmarks.VERSION
                }.map { it.audioChapter }.toSet(),
                needsWords = if (!source.wordsOn) emptySet() else matching.filter {
                    it.engineVersion == PauseRhythmAligner.ENGINE_VERSION &&
                        (!source.landmarksOn || it.landmarkVersion == com.trnzdeus.reed.sync.landmarks.Landmarks.VERSION) &&
                        (it.wordVersion != com.trnzdeus.reed.sync.words.WordAligner.VERSION ||
                            // Step 47: a chapter whose starts were corrected with older rules (or not yet): the word pick
                            // finds every piece done and only corrects the starts (no model, no decoding)
                            (source.startsOn && it.startVersion != com.trnzdeus.reed.sync.words.StartRule.VERSION))
                }.map { it.audioChapter }.toSet(),
                needsPictures = if (!source.picturesOn) emptySet() else source.picturesDone(book.id).let { done ->
                    matching.filter {
                        it.engineVersion == PauseRhythmAligner.ENGINE_VERSION && it.audioChapter !in done &&
                            (!source.landmarksOn || it.landmarkVersion == com.trnzdeus.reed.sync.landmarks.Landmarks.VERSION) &&
                            (!source.wordsOn || it.wordVersion == com.trnzdeus.reed.sync.words.WordAligner.VERSION)
                    }.map { it.audioChapter }.toSet()
                },
                burst = if (inIt && source.wordsOn && now.playing != null && source.burstAllowed()) burstFor(book.id, now.playing) else null,
                saved = matching.map { it.audioChapter }.toSet(),
                playing = if (inIt) now.playing else null,
                reading = if (inIt) now.reading else null,
                bookmark = book.bookmark?.let { ChapterSync.audioChapterFor(chapters, it) },
                mode = book.prepareMode,
                requests = source.requests(book.id),
                needsOpening = now.openingDone[book.id] != chapters.count { it.startFound } && source.openingNeeded(book.id),
            )
        }
        val pick = SyncPlan.next(states, ahead = ahead, skip = now.skip, skipLandmarks = now.skipLandmarks, skipWords = now.skipWords, skipPictures = now.skipPictures, skipOpenings = now.skipOpenings)
        if (pick == null && now.ahead && !ahead && SyncPlan.next(states, ahead = true, skip = now.skip, skipLandmarks = now.skipLandmarks, skipWords = now.skipWords, skipPictures = now.skipPictures, skipOpenings = now.skipOpenings) != null) {
            synchronized(lock) { heldBack = true } // there's work ahead, but the battery switches say wait
        }
        return pick
    }

    private suspend fun prepare(pick: SyncPlan.Pick) {
        if (pick.landmarks) return landmarks(pick)
        if (pick.words) return words(pick)
        if (pick.pictures) return pictures(pick)
        if (pick.opening) return opening(pick)
        val isPlaying = { synchronized(lock) { focusBook == pick.bookId && playing == pick.audioChapter } }
        // Only the chapter you're in (and waiting for) gets full speed; the rest is prepared ahead at low priority
        val waitedFor = synchronized(lock) { focusBook == pick.bookId && (playing == pick.audioChapter || reading == pick.audioChapter) }
        val post: (SyncStatus) -> Unit = { s ->
            synchronized(lock) {
                if (s is SyncStatus.Syncing) _working.value = Working(pick.bookId, pick.audioChapter, s.progress)
                // A re-sync of the chapter playing: it still has its old sync, so the pill keeps showing it as synced
                if (pick.resync && s is SyncStatus.Syncing) return@synchronized
                if (focusBook == pick.bookId && playing == pick.audioChapter) {
                    posts++
                    _state.value = ChapterSyncState(pick.bookId, pick.audioChapter, s)
                }
            }
        }
        log(
            "Preparing audio chapter ${pick.audioChapter} of ${pick.bookId} " +
                "(${if (waitedFor) "waited for" else "ahead"}${if (pick.resync) ", re-sync" else ""})",
        )
        _working.value = Working(pick.bookId, pick.audioChapter, 0f)
        val status = coroutineScope {
            val job = async { source.sync(pick.bookId, pick.audioChapter, waitedFor, pick.resync, post) }
            synchronized(lock) { running = pick to job }
            try {
                job.await()
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive() // the queue itself stopping: stop
                log("Stopped audio chapter ${pick.audioChapter} (something more urgent, or the background work paused)")
                null
            } finally {
                synchronized(lock) { running = null }
                _working.value = null
            }
        }
        status?.let(post) // how it ended (also if the sync itself didn't say)
        if (status == SyncStatus.Synced || status == SyncStatus.NoText || status is SyncStatus.Unsure) {
            try {
                source.clearRequest(pick.bookId, pick.audioChapter)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                log("Couldn't clear the request for audio chapter ${pick.audioChapter}: $e")
            }
            _finished.value++
            synchronized(lock) { forget(pick.bookId to pick.audioChapter); publishFailed() } // (it worked on a later try)
        }
        when (status) {
            is SyncStatus.Failed -> failedOnce(pick, status.reason)
            // Not tried again this session (nothing to sync)
            SyncStatus.NoText -> synchronized(lock) { skip += pick.bookId to pick.audioChapter }
            null -> if (isPlaying()) postPlayingStatus()
            else -> {}
        }
        lastFinished = if (status == null || status is SyncStatus.Failed) null else pick
    }

    /**
     * Step 45: a chapter's landmark pass. Quiet: the chapter is already synced (the pill and the Chapters panel keep
     * showing it as ready; its timings improve when the pass is saved). A failure is only logged and skipped this session.
     */
    private suspend fun landmarks(pick: SyncPlan.Pick) {
        val waitedFor = synchronized(lock) { focusBook == pick.bookId && (playing == pick.audioChapter || reading == pick.audioChapter) }
        log("Landmarks for audio chapter ${pick.audioChapter} of ${pick.bookId}")
        val status = coroutineScope {
            val job = async { source.landmarks(pick.bookId, pick.audioChapter, waitedFor) }
            synchronized(lock) { running = pick to job }
            try {
                job.await()
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                log("Stopped the landmarks of audio chapter ${pick.audioChapter} (something more urgent, or the background work paused)")
                null
            } finally {
                synchronized(lock) { running = null }
            }
        }
        when (status) {
            null -> {}
            is SyncStatus.Failed -> {
                log("Landmarks for audio chapter ${pick.audioChapter} failed (${status.reason}); its sync stays as it is")
                synchronized(lock) { landmarkSkip += pick.bookId to pick.audioChapter }
            }
            else -> _finished.value++
        }
        lastFinished = if (status == null || status is SyncStatus.Failed) null else pick
    }

    companion object {
        /** Step 41h: the waits before the 2nd, 3rd and 4th try of a chapter that failed (then: "Retry"). */
        val RETRY_WAITS_MS = listOf(30_000L, 120_000L, 600_000L)
        /** Step 46: a catch-up burst when the next [BURST_AHEAD_MS] aren't timed; it times [BURST_MS] from there. */
        const val BURST_AHEAD_MS = 120_000L
        const val BURST_MS = 180_000L
        /** How often (in listening) the queue looks again, and what counts as a jump of the playhead. */
        const val BURST_CHECK_MS = 15_000L
        const val JUMP_MS = 5_000L
        /** Gaps this small between timed stretches don't count (piece edges). */
        const val COVER_SLACK_MS = 2_000L
        val MAX_TRIES = RETRY_WAITS_MS.size + 1
    }
}
