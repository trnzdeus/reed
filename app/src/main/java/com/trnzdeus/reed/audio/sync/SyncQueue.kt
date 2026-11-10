package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.audio.ChapterSync
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.SyncedChapter
import com.trnzdeus.reed.sync.align.PauseRhythmAligner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Prepares (syncs) audio chapters before you reach them (Step 30), one chapter at a time, in the order [SyncPlan]
 * decides. Each finished chapter is saved at once, so a stop halfway loses only the chapter in progress.
 *
 * - Chapters you're waiting for (playing, just opened, the next one) are done straight away ([SyncPlan.Kind.NOW]).
 * - The rest only while the background work ([PrepareSyncWorker]) runs: it pauses on low battery and keeps going when
 *   the app is closed. Those use low-priority threads and fewer decoders at once, so playback keeps its room.
 * - A new chapter to wait for stops a chapter in progress that isn't it (that one is simply done again later).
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
        /** Syncs one chapter and saves it at once. [waitedFor]: you're waiting for it (full speed), else low priority. */
        suspend fun sync(bookId: String, audioChapter: Int, waitedFor: Boolean, post: (SyncStatus) -> Unit): SyncStatus
    }

    private val lock = Any()

    // The book you're in (all guarded by [lock])
    private var focusBook: String? = null
    private var playing: Int? = null
    private var reading: Int? = null

    private var loop: Job? = null
    private var again = false // something changed while the loop was deciding it was done
    private var running: Pair<SyncPlan.Pick, Deferred<SyncStatus>>? = null
    private var aheadRunners = 0
    private val skip = mutableSetOf<Pair<String, Int>>()
    private val removed = mutableSetOf<String>()
    private var lastFinished: SyncPlan.Pick? = null
    @Volatile private var posts = 0 // how many statuses a running sync has posted (newer than a worked-out guess)

    private val _state = MutableStateFlow<ChapterSyncState?>(null)
    /** How the sync of the chapter playing stands (what the player pill shows). */
    val state: StateFlow<ChapterSyncState?> = _state.asStateFlow()

    private val _idle = MutableStateFlow(true)
    /** True when nothing is left to do (for the background work: then it can finish). */
    val idle: StateFlow<Boolean> = _idle.asStateFlow()

    /** The chapter playing in [bookId] changed (or playback started): sync it now if needed, then the next one. */
    fun playing(bookId: String, audioChapter: Int) = changeFocus(bookId) { playing = audioChapter }

    /** You opened [bookId], or jumped to another chapter of it while reading: that chapter goes to the front. */
    fun reading(bookId: String, audioChapter: Int?) = changeFocus(bookId) { reading = audioChapter }

    /** Stops [bookId]'s chapter in progress and never prepares it again (it's being removed). */
    fun cancel(bookId: String) {
        synchronized(lock) {
            removed += bookId
            if (focusBook == bookId) { focusBook = null; playing = null; reading = null }
            running?.takeIf { it.first.bookId == bookId }?.second?.cancel()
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
     * Used by [PrepareSyncWorker]: also prepares the chapters ahead until nothing is left (returns then), or until the
     * caller is stopped (low battery, or Android's time limit): then a chapter in progress that was only being prepared
     * ahead is stopped too.
     */
    suspend fun prepareAhead() {
        synchronized(lock) { aheadRunners++ }
        try {
            kick()
            idle.first { it }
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
                scope.launch { if (needsSync(bookId, play) || needsSync(bookId, read)) r.second.cancel() }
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
            if (r != null && r.first.bookId == bookId && r.first.audioChapter == chapter) return@launch // it posts itself
            val seen = posts // if a sync posts meanwhile, its news is newer than what's worked out here
            val chapters = source.chapters(bookId)
            val failed = synchronized(lock) { (bookId to chapter) in skip }
            val status = when {
                !SyncPlan.hasText(chapters, chapter) -> SyncStatus.NoText
                failed -> SyncStatus.Failed("Couldn't sync this chapter")
                !needsSync(bookId, chapter) -> SyncStatus.Synced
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

    private class Snapshot(val focus: String?, val playing: Int?, val reading: Int?, val ahead: Boolean, val skip: Set<Pair<String, Int>>, val removed: Set<String>)

    private suspend fun nextPick(): SyncPlan.Pick? {
        val now = synchronized(lock) {
            again = false
            Snapshot(focusBook, playing, reading, aheadRunners > 0, skip.toSet(), removed.toSet())
        }
        val books = source.books()
            .filter { it.id !in now.removed }
            .sortedWith(compareByDescending<Book> { it.id == now.focus }.thenByDescending { maxOf(it.bookmarkAt ?: 0, it.listenedAt ?: 0) })
        val states = books.mapNotNull { book ->
            val chapters = source.chapters(book.id).ifEmpty { return@mapNotNull null }
            val synced = source.synced(book.id)
            // A saved sync counts only for the same stretch of audio (if the chapter finder moved a chapter, it's redone)
            val matching = synced.filter { s -> chapters.getOrNull(s.audioChapter)?.let { it.startMs == s.startMs && it.endMs == s.endMs } == true }
            val inIt = book.id == now.focus
            SyncPlan.BookState(
                book.id, chapters,
                upToDate = matching.filter { it.engineVersion == PauseRhythmAligner.ENGINE_VERSION }.map { it.audioChapter }.toSet(),
                saved = matching.map { it.audioChapter }.toSet(),
                playing = if (inIt) now.playing else null,
                reading = if (inIt) now.reading else null,
                bookmark = book.bookmark?.let { ChapterSync.audioChapterFor(chapters, it.chapter) },
            )
        }
        return SyncPlan.next(states, ahead = now.ahead, skip = now.skip)
    }

    private suspend fun prepare(pick: SyncPlan.Pick) {
        val isPlaying = { synchronized(lock) { focusBook == pick.bookId && playing == pick.audioChapter } }
        // Only the chapter you're in (and waiting for) gets full speed; the rest is prepared ahead at low priority
        val waitedFor = synchronized(lock) { focusBook == pick.bookId && (playing == pick.audioChapter || reading == pick.audioChapter) }
        val post: (SyncStatus) -> Unit = { s ->
            synchronized(lock) {
                if (focusBook == pick.bookId && playing == pick.audioChapter) {
                    posts++
                    _state.value = ChapterSyncState(pick.bookId, pick.audioChapter, s)
                }
            }
        }
        log("Preparing audio chapter ${pick.audioChapter} of ${pick.bookId} (${if (waitedFor) "waited for" else "ahead"})")
        val status = coroutineScope {
            val job = async { source.sync(pick.bookId, pick.audioChapter, waitedFor, post) }
            synchronized(lock) { running = pick to job }
            try {
                job.await()
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive() // the queue itself stopping: stop
                log("Stopped audio chapter ${pick.audioChapter} (something more urgent, or the background work paused)")
                null
            } finally {
                synchronized(lock) { running = null }
            }
        }
        status?.let(post) // how it ended (also if the sync itself didn't say)
        when (status) {
            // Not tried again this session (an unreadable chapter mustn't loop forever)
            is SyncStatus.Failed, SyncStatus.NoText -> synchronized(lock) { skip += pick.bookId to pick.audioChapter }
            null -> if (isPlaying()) postPlayingStatus()
            else -> {}
        }
        lastFinished = if (status == null) null else pick
    }
}
