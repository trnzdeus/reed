package com.trnzdeus.reed.audio

import android.content.ComponentName
import android.content.Context
import androidx.media3.session.SessionCommand
import android.os.SystemClock
import android.os.Bundle
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.trnzdeus.reed.data.AudioPosition
import com.trnzdeus.reed.audio.sync.SyncQueue
import com.trnzdeus.reed.audio.sync.SentencePlace
import com.trnzdeus.reed.audio.sync.SyncStatus
import com.trnzdeus.reed.audio.sync.SyncTimeline
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.data.SyncStore
import com.trnzdeus.reed.epub.SentenceId
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** What the screens show about the audio. Positions and lengths are for the WHOLE book, in ms of audio time. */
data class PlayerState(
    val bookId: String? = null,
    val title: String = "",
    val author: String = "",
    val coverImagePath: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    /** When [positionMs] was read (System.nanoTime), so screens can predict where the audio is between updates. */
    val positionAtNanos: Long = 0L,
    /** null while the length isn't known yet. */
    val durationMs: Long? = null,
    /** 1.0 = normal speed. */
    val speed: Float = 1f,
    /** The sleep timer, if one is running. */
    val sleep: SleepTimer? = null,
    /** Real-time ms until the sleep timer stops playback (null: no timer, or not known yet). */
    val sleepRemainingMs: Long? = null,
    /** The audio's chapters (empty until found, or if none could be found). */
    val chapters: List<BookChapter> = emptyList(),
    /** How the sync of the chapter playing stands (null = not known yet). */
    val sync: SyncStatus? = null,
    /** A single word is being played for the word card (Step 34): screens neither follow nor save meanwhile. */
    val wordClip: Boolean = false,
    /**
     * "Match the pulse" (Step 37) has the player: the click track plays, [bookId] is null and [positionMs] is the click
     * track's own position (the same clock the highlight uses for a book).
     */
    val pulse: Boolean = false,
) {
    /** The chapter playing now, as a position in [chapters]. */
    val currentChapterIndex: Int? get() = BookChapters.indexAt(chapters, positionMs)

    val isLoaded: Boolean get() = bookId != null

    /** Time left in the book at the current speed (real time), or null while the length isn't known. */
    val timeLeftMs: Long? get() = durationMs?.let { Speed.realTimeMs(it - positionMs, speed) }

    /** The book's whole length at the current speed (real time). */
    val realDurationMs: Long? get() = durationMs?.let { Speed.realTimeMs(it, speed) }
}

/**
 * Reed's screens' remote control for the background [PlaybackService].
 * It connects a Media3 MediaController to the service's session, so the Player screen, the mini player, the notification
 * and the lock screen all control (and show) the very same playback.
 *
 * Must be used on the main thread.
 */
class ReedAudioPlayer(
    private val context: Context,
    private val repository: LibraryRepository,
    private val chapterLoader: ChapterLoader,
    private val syncQueue: SyncQueue,
    private val syncStore: SyncStore,
) {
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val controller = CompletableDeferred<MediaController>()
    private var bookTime = BookTime(emptyList())
    private var timedBookId: String? = null
    private var chapters: List<BookChapter> = emptyList()
    private var ticker: Job? = null
    /** How many screens want frequent position updates (the Listen view): then the ticker runs 10× a second. */
    private var closeFollowers = 0

    init {
        // The sync status of the chapter playing, shown on the Player
        mainScope.launch {
            syncQueue.state.collect { _state.update { it.copy(sync = syncStatusFor(it)) } }
        }
        // A chapter break found (one-file book, Step 39): the loaded book's chapters again
        mainScope.launch {
            chapterLoader.version.collect {
                val bookId = timedBookId ?: return@collect
                val found = chapterLoader.chapters(bookId)
                if (timedBookId != bookId) return@collect
                chapters = found
                controller.await().let(::sync)
            }
        }
        mainScope.launch {
            try {
                val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
                val connected = MediaController.Builder(context, token)
                    .setListener(object : MediaController.Listener {
                        // The service tells us when the sleep timer starts or stops
                        override fun onExtrasChanged(controller: MediaController, extras: Bundle) = sync(controller)
                    })
                    .buildAsync().await()
                connected.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) = sync(player)
                })
                controller.complete(connected)
                sync(connected) // e.g. Reed reopened while the service is still playing
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't connect to the playback service", e)
            }
        }
    }

    /** Plays [bookId], resuming where listening stopped (the service looks that up). Same book: just plays. */
    fun load(bookId: String) = withController { c ->
        if (_state.value.bookId == bookId && c.mediaItemCount > 0) {
            c.play()
        } else {
            c.setMediaItem(MediaItem.Builder().setMediaId(bookId).build())
            c.prepare()
            c.play()
        }
    }

    /**
     * Listen from the Reader: plays [bookId] from the start of the audio chapter for the place you're reading ([at]),
     * unless you were already listening inside that chapter (then it carries on from there). Without known chapters:
     * a plain resume, like [load].
     */
    fun listenFrom(bookId: String, at: SentenceId) {
        mainScope.launch {
            val chapters = chapterLoader.chapters(bookId)
            val target = ChapterSync.audioChapterFor(chapters, at)?.let(chapters::get)
            val book = repository.bookForListening(bookId)
            if (target == null || book == null) return@launch load(bookId)
            val time = BookTime(withContext(Dispatchers.IO) { book.audioFiles.map(AudioFiles::durationOf) })
            val c = controller.await()
            if (_state.value.bookId == bookId && c.mediaItemCount > 0) {
                // This book is already loaded: jump only if it's playing somewhere else
                val now = time.bookPosition(AudioPosition(c.currentMediaItemIndex, c.currentPosition.coerceAtLeast(0L)))
                if (!ChapterSync.contains(target, now)) {
                    val start = time.filePosition(target.startMs)
                    c.seekTo(start.fileIndex, start.positionMs)
                }
                c.play()
            } else {
                // Not loaded: make the chapter's start the saved listening position (unless you were already in it),
                // then load as usual; the service starts from the saved position
                val saved = book.position?.let(time::bookPosition)
                if (saved == null || !ChapterSync.contains(target, saved)) {
                    repository.saveListeningPosition(bookId, time.filePosition(target.startMs))
                }
                load(bookId)
            }
        }
    }

    /**
     * Listen from the exact sentence you're reading ([sentence]) when its chapter is synced: plays from its start, unless
     * the audio is already playing within a few seconds of it. Not synced yet: chapter level, like [listenFrom].
     */
    fun listenFromSentence(bookId: String, sentence: SentenceId) {
        mainScope.launch {
            val start = syncStore.sentenceStarts(bookId, sentence.chapter..sentence.chapter).firstOrNull { it.id == sentence }?.startMs
                ?: return@launch listenFrom(bookId, sentence)
            val book = repository.bookForListening(bookId) ?: return@launch
            val time = BookTime(withContext(Dispatchers.IO) { book.audioFiles.map(AudioFiles::durationOf) })
            val c = controller.await()
            if (_state.value.bookId == bookId && c.mediaItemCount > 0) {
                val now = time.bookPosition(AudioPosition(c.currentMediaItemIndex, c.currentPosition.coerceAtLeast(0L)))
                if (abs(now - start) > NEAR_ENOUGH_MS) {
                    val target = time.filePosition(start)
                    c.seekTo(target.fileIndex, target.positionMs)
                }
                c.play()
            } else {
                repository.saveListeningPosition(bookId, time.filePosition(start))
                load(bookId)
            }
        }
    }

    /**
     * The sentence being spoken now (the shared bookmark, for opening the Reader there): exact if the chapter playing is
     * synced, else the first sentence of its first page. Null when nothing is loaded.
     */
    suspend fun spokenSentence(): SentenceId? {
        val s = _state.value
        val bookId = s.bookId ?: return null
        return NarratorSentence.at(syncStore, bookId, s.positionMs, s.chapters)
    }

    /**
     * A screen that follows the audio closely (the Listen view) is showing ([on] = true) or gone. While one is, the position
     * is updated 10× a second instead of 4× (fresher corrections for its frame-by-frame prediction).
     */
    fun followClosely(on: Boolean) {
        closeFollowers = (closeFollowers + if (on) 1 else -1).coerceAtLeast(0)
    }

    fun playPause() = withController { c -> if (c.isPlaying) c.pause() else c.play() }

    /** If [bookId] is the book in the player: stops it and empties the player (its pill and notification go). */
    fun unload(bookId: String) = withController { c ->
        if (c.currentMediaItem?.mediaId?.let(PlaybackQueue::bookIdOf) != bookId) return@withController
        c.stop()
        c.clearMediaItems()
    }

    /** Jumps forward (positive) or back (negative) by [deltaMs], staying inside the book. */
    fun skipBy(deltaMs: Long) = withController { c -> seek(c, bookPosition(c) + deltaMs) }

    fun seekToBookPosition(positionMs: Long) = withController { c -> seek(c, positionMs) }

    /**
     * Step 42b: moves [bookId]'s listening place to [positionMs] (whole-book audio time): a seek when it's loaded, else
     * its saved place (Play then starts there). Nothing starts playing by itself.
     */
    fun moveTo(bookId: String, positionMs: Long) {
        mainScope.launch {
            val c = controller.await()
            if (_state.value.bookId == bookId && c.mediaItemCount > 0) return@launch seek(c, positionMs)
            val book = repository.bookForListening(bookId) ?: return@launch
            val time = BookTime(withContext(Dispatchers.IO) { book.audioFiles.map(AudioFiles::durationOf) })
            repository.saveListeningPosition(bookId, time.filePosition(positionMs))
        }
    }

    /**
     * R2: a jump on the page (a Chapters panel row, a bookmark, a highlight, a mention) moves the audio with it, to
     * [startMs] or else the start of the audio chapter paired with [at] ([ChapterSync.jumpTarget]; the chapters are
     * found first if the page didn't know them yet). Loaded: a seek; not loaded (another book playing, or none):
     * [bookId]'s saved listening place, so Play starts where the page is. Never silently skipped.
     */
    fun jumpWithPage(bookId: String, startMs: Long?, at: SentenceId?) {
        // W10 detailed log: every jump (from where the audio was, to where)
        com.trnzdeus.reed.audio.sync.SyncLog.record(
            bookId, com.trnzdeus.reed.data.SyncLogKind.JUMP,
            "from_ms" to _state.value.positionMs.takeIf { _state.value.bookId == bookId }, "to_ms" to startMs,
            "to_ch" to at?.chapter, "to_s" to at?.sentence,
        )
        if (startMs != null) return moveTo(bookId, startMs)
        mainScope.launch {
            val target = ChapterSync.jumpTarget(chapterLoader.chapters(bookId), null, at)
            if (target == null) {
                Log.i(TAG, "Jump in $bookId to $at: no audio for that place, the audio stays")
                return@launch
            }
            moveTo(bookId, target)
        }
    }

    /**
     * W8: plays [bookId] from [positionMs] (whole-book audio time): a seek when it's loaded, else its saved listening place
     * first, then it loads and plays from there (as [listenFromSentence] does for a sentence).
     */
    fun playBookFrom(bookId: String, positionMs: Long) {
        mainScope.launch {
            val c = controller.await()
            if (_state.value.bookId == bookId && c.mediaItemCount > 0) {
                seek(c, positionMs)
                c.play()
                return@launch
            }
            val book = repository.bookForListening(bookId) ?: return@launch
            val time = BookTime(withContext(Dispatchers.IO) { book.audioFiles.map(AudioFiles::durationOf) })
            repository.saveListeningPosition(bookId, time.filePosition(positionMs))
            load(bookId)
        }
    }

    /** Jumps to [positionMs] (whole-book audio time) and plays from there. */
    fun playFrom(positionMs: Long) = withController { c ->
        seek(c, positionMs)
        c.play()
    }

    /** Changes the speed (0.5×–3×). The service remembers it for this book. */
    fun setSpeed(speed: Float) {
        com.trnzdeus.reed.audio.sync.SyncLog.record(_state.value.bookId, com.trnzdeus.reed.data.SyncLogKind.PLAYBACK, "speed" to speed)
        withController { c -> c.setPlaybackSpeed(speed) }
    }

    /** Starts the sleep timer: stops after [minutes] of real time. */
    fun setSleepTimer(minutes: Int) = setSleepTimerMs(minutes * 60_000L)

    /** Starts the sleep timer for [durationMs] (used by the quick test option too). */
    fun setSleepTimerMs(durationMs: Long) = sendSleepCommand(
        PlaybackService.COMMAND_SLEEP_SET,
        Bundle().apply { putLong(PlaybackService.ARG_DURATION_MS, durationMs) },
    )

    /** Starts the sleep timer: stops at the end of the current audio file. */
    fun setSleepAtEndOfTrack() = sendSleepCommand(
        PlaybackService.COMMAND_SLEEP_SET,
        Bundle().apply { putBoolean(PlaybackService.ARG_END_OF_TRACK, true) },
    )

    /** Starts the sleep timer: stops at the end of the chapter playing now. */
    fun setSleepAtEndOfChapter() {
        val state = _state.value
        val chapter = state.currentChapterIndex?.let(state.chapters::get) ?: return
        // The chapter's last moment as a file position (so a chapter ending with its file stays in that file)
        val end = bookTime.filePosition(chapter.endMs - 1).let { it.copy(positionMs = it.positionMs + 1) }
        sendSleepCommand(
            PlaybackService.COMMAND_SLEEP_SET,
            Bundle().apply {
                putInt(PlaybackService.ARG_AT_FILE_INDEX, end.fileIndex)
                putLong(PlaybackService.ARG_AT_POSITION_MS, end.positionMs)
            },
        )
    }

    /** Plays book [bookId] from [fromMs] to [toMs] (one word, for the word card), then puts the player back as it was. */
    fun playWordClip(bookId: String, fromMs: Long, toMs: Long) = sendSleepCommand(
        PlaybackService.COMMAND_WORD_CLIP,
        Bundle().apply {
            putString(PlaybackService.ARG_BOOK_ID, bookId)
            putLong(PlaybackService.ARG_FROM_MS, fromMs)
            putLong(PlaybackService.ARG_TO_MS, toMs)
        },
    )

    fun cancelSleepTimer() = sendSleepCommand(PlaybackService.COMMAND_SLEEP_CANCEL, Bundle.EMPTY)

    /** "Match the pulse": lends the player to the click track (the book pauses); [stopPulse] puts the book back as it was. */
    fun startPulse() = sendSleepCommand(PlaybackService.COMMAND_PULSE_START, Bundle.EMPTY)

    fun stopPulse() = sendSleepCommand(PlaybackService.COMMAND_PULSE_STOP, Bundle.EMPTY)

    /**
     * Step 43: [bookId] just gained its other half: its chapters are found again, so the chapter playing is asked for
     * again (even if its number is the same) and the sync status comes back.
     */
    fun joined(bookId: String) {
        if (requestedSync?.first == bookId) requestedSync = null
        _state.value.takeIf { it.bookId == bookId }?.let(::requestSync)
    }

    // ---- inside ----

    private var requestedSync: Pair<String, Int>? = null

    /** The chapter playing changed (opened, picked, or played on into it): it goes first in the queue, then the next one. */
    private fun requestSync(state: PlayerState) {
        val bookId = state.bookId ?: return
        val chapter = state.currentChapterIndex ?: return
        if (state.chapters.isAudioOnly()) return // Step 42b: an audiobook alone has nothing to sync, so it never takes the queue
        // Step 46: where playback is (for catch-up bursts of word times); the queue looks only on a jump or every 15 s
        if (!state.wordClip) syncQueue.playhead(bookId, chapter, state.positionMs, state.isPlaying)
        if (requestedSync == bookId to chapter) return
        requestedSync = bookId to chapter
        syncQueue.playing(bookId, chapter)
    }

    private fun syncStatusFor(state: PlayerState): SyncStatus? {
        val s = syncQueue.state.value ?: return null
        return s.status.takeIf { s.bookId == state.bookId && s.audioChapter == state.currentChapterIndex }
    }

    private fun sendSleepCommand(action: String, args: Bundle) = withController { c ->
        c.sendCustomCommand(SessionCommand(action, Bundle.EMPTY), args)
    }

    /** The timer the service reported in its session extras. */
    private fun sleepTimerOf(c: MediaController): SleepTimer? {
        val extras = c.sessionExtras
        return when {
            extras.getBoolean(PlaybackService.EXTRA_SLEEP_END_OF_TRACK) -> SleepTimer.EndOfTrack
            extras.containsKey(PlaybackService.EXTRA_SLEEP_AT_POSITION_MS) -> SleepTimer.AtPosition(
                extras.getInt(PlaybackService.EXTRA_SLEEP_AT_FILE_INDEX),
                extras.getLong(PlaybackService.EXTRA_SLEEP_AT_POSITION_MS),
            )
            extras.containsKey(PlaybackService.EXTRA_SLEEP_ENDS_AT) -> SleepTimer.Minutes(extras.getLong(PlaybackService.EXTRA_SLEEP_ENDS_AT))
            else -> null
        }
    }

    private fun sleepRemaining(player: Player, timer: SleepTimer?): Long? = timer?.let {
        SleepMath.remainingMs(
            it, SystemClock.elapsedRealtime(), player.duration.takeIf { d -> d != C.TIME_UNSET },
            player.currentPosition, player.playbackParameters.speed, player.currentMediaItemIndex,
        )
    }

    private fun withController(action: (MediaController) -> Unit) {
        mainScope.launch { action(controller.await()) }
    }

    private fun seek(c: MediaController, bookPositionMs: Long) {
        val total = bookTime.totalMs
        val target = bookTime.filePosition(if (total != null) bookPositionMs.coerceIn(0L, total) else bookPositionMs.coerceAtLeast(0L))
        c.seekTo(target.fileIndex, target.positionMs)
        sync(c)
    }

    /** The book's position, or while the pulse check has the player, the click track's own. */
    private fun positionOf(player: Player): Long =
        if (player.currentMediaItem?.mediaId == PlaybackService.PULSE_MEDIA_ID) player.currentPosition.coerceAtLeast(0L) else bookPosition(player)

    private fun bookPosition(player: Player): Long =
        bookTime.bookPosition(AudioPosition(player.currentMediaItemIndex, player.currentPosition.coerceAtLeast(0L)))

    /** Copies the session's state into [state] (called on every player event). */
    private fun sync(player: Player) {
        val mediaId = player.currentMediaItem?.mediaId
        val pulse = mediaId == PlaybackService.PULSE_MEDIA_ID
        val bookId = mediaId?.takeIf { !pulse }?.let(PlaybackQueue::bookIdOf)
        if (bookId != timedBookId) measureBook(bookId)
        val metadata = player.mediaMetadata
        val sleep = (player as? MediaController)?.let(::sleepTimerOf)
        _state.value = PlayerState(
            bookId = bookId,
            title = metadata.title?.toString().orEmpty(),
            author = metadata.artist?.toString().orEmpty(),
            coverImagePath = metadata.artworkUri?.path,
            isPlaying = player.isPlaying,
            isBuffering = player.playbackState == Player.STATE_BUFFERING,
            positionMs = if (bookId != null || pulse) positionOf(player) else 0L,
            positionAtNanos = System.nanoTime(),
            durationMs = if (bookId != null) bookTime.totalMs ?: player.duration.takeIf { it != C.TIME_UNSET } else null,
            speed = player.playbackParameters.speed,
            sleep = sleep,
            sleepRemainingMs = sleepRemaining(player, sleep),
            chapters = if (bookId != null) chapters else emptyList(),
            wordClip = (player as? MediaController)?.sessionExtras?.getBoolean(PlaybackService.EXTRA_WORD_CLIP) == true,
            pulse = pulse,
        ).let { it.copy(sync = if (it.chapters.isAudioOnly()) null else syncStatusFor(it)) }
        if (!_state.value.wordClip) requestSync(_state.value)
        // Tick while playing, or while a timer counts down (so its countdown moves)
        if (player.isPlaying || sleep != null) startTicker(player) else ticker?.cancel()
    }

    /** Reads the lengths of the book's audio files, so the bar can show the whole book. */
    private fun measureBook(bookId: String?) {
        timedBookId = bookId
        bookTime = BookTime(emptyList())
        chapters = emptyList()
        if (bookId == null) return
        // The chapters: from the database, or found the first time (reads the EPUB, so it takes a moment)
        mainScope.launch {
            val found = chapterLoader.chapters(bookId)
            if (timedBookId != bookId) return@launch
            chapters = found
            controller.await().let(::sync)
        }
        mainScope.launch {
            val files = repository.bookForListening(bookId)?.audioFiles?.filter(File::exists) ?: return@launch
            val durations = withContext(Dispatchers.IO) { files.map(AudioFiles::durationOf) }
            if (timedBookId != bookId) return@launch // another book was loaded meanwhile
            bookTime = BookTime(durations)
            controller.await().let(::sync)
        }
    }

    /** While playing: update the time on screen 4× a second (10× while the Listen view shows). (Saving is done by the service.) */
    private fun startTicker(player: Player) {
        if (ticker?.isActive == true) return
        ticker = mainScope.launch {
            while (isActive) {
                delay(if (closeFollowers > 0) 100 else 250)
                _state.update {
                    it.copy(
                        positionMs = positionOf(player), positionAtNanos = System.nanoTime(),
                        sleepRemainingMs = sleepRemaining(player, it.sleep),
                    )
                        .let { s -> s.copy(sync = syncStatusFor(s)) }
                }
                requestSync(_state.value) // playing on into the next chapter
            }
        }
    }

    private companion object {
        const val TAG = "ReedAudioPlayer"
        /** Listening from a sentence doesn't jump if the audio is already this close to it. */
        const val NEAR_ENOUGH_MS = 5_000L
    }
}

/** Step 42b: every chapter is audio with no text (an audiobook alone): no sync, no "PREPARING SYNC". */
internal fun List<com.trnzdeus.reed.data.BookChapter>.isAudioOnly(): Boolean = isNotEmpty() && all { it.epubChapter == null }
