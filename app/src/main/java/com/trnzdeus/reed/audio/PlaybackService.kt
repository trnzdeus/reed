package com.trnzdeus.reed.audio

import android.app.PendingIntent
import com.google.common.util.concurrent.Futures
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionCommand
import androidx.media3.common.PlaybackParameters
import android.os.SystemClock
import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.ListenableFuture
import com.trnzdeus.reed.MainActivity
import com.trnzdeus.reed.R
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.data.AudioPosition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Reed's background audio. A "service" is the part of an app that keeps working without a screen; Android lets a
 * media-playback service keep running (and keeps the phone from killing it) as long as it shows a media notification.
 *
 * It owns the ExoPlayer and a MediaSession. The session is what the notification, lock screen, headphone buttons,
 * Bluetooth controls and Reed's own screens all talk to, so they always agree.
 */
class PlaybackService : MediaSessionService() {

    private val app get() = application as ReedApplication
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: MediaSession? = null
    private var saver: Job? = null
    private var sleep: SleepTimer? = null
    private var sleepJob: Job? = null
    /**
     * The player is lent out: a word for the word card (Step 34) or the click track of "Match the pulse" (Step 37).
     * Nothing is saved while it is (no place, no speed).
     */
    private var clipping = false
    /** While "Match the pulse" plays its clicks: how to put the book's player back exactly as it was. */
    private var pulseRestore: PulseRestore? = null

    private data class PulseRestore(val bookId: String?, val index: Int, val positionMs: Long, val wasPlaying: Boolean, val pauseAtEnd: Boolean)

    override fun onCreate() {
        super.onCreate()
        val player = buildPlayer()
        player.addListener(SaveWhenItMatters(player))
        player.addAnalyticsListener(PlaybackSmoothness)
        player.addListener(SpeedAndSleepRules(player))
        session = MediaSession.Builder(this, player)
            .setCallback(LoadBookCallback())
            .setSessionActivity(openPlayerIntent())
            // The notification's and lock screen's extra buttons: back 15 s, forward 30 s, and Bookmark (Step 32)
            .setMediaButtonPreferences(
                listOf(
                    CommandButton.Builder(CommandButton.ICON_SKIP_BACK_15)
                        .setPlayerCommand(Player.COMMAND_SEEK_BACK)
                        .setDisplayName(getString(R.string.player_back_15))
                        .setSlots(CommandButton.SLOT_BACK)
                        .build(),
                    CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_30)
                        .setPlayerCommand(Player.COMMAND_SEEK_FORWARD)
                        .setDisplayName(getString(R.string.player_forward_30))
                        .setSlots(CommandButton.SLOT_FORWARD)
                        .build(),
                    CommandButton.Builder(CommandButton.ICON_BOOKMARK_UNFILLED)
                        .setSessionCommand(SessionCommand(COMMAND_BOOKMARK, Bundle.EMPTY))
                        .setDisplayName(getString(R.string.bookmark))
                        .setSlots(CommandButton.SLOT_OVERFLOW)
                        .build(),
                ),
            )
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** Reed swiped away from recent apps: keep playing if it's playing; otherwise stop the service. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0 || player.playbackState == Player.STATE_ENDED) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        stopSleepTimer()
        session?.let { s ->
            savePosition(s.player)
            s.player.release()
            s.release()
        }
        session = null
        scope.cancel()
        super.onDestroy()
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun buildPlayer(): ExoPlayer {
        // MP3s have no exact "table of contents" for seeking; index seeking builds one, so jumps land on the right time
        val extractors = DefaultExtractorsFactory().setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH) // speech: pause for interruptions instead of just getting quieter
            .build()
        return ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this, extractors))
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true) // pause for calls and other apps' audio
            .setHandleAudioBecomingNoisy(true) // pause when headphones are unplugged or Bluetooth audio disconnects
            .setWakeMode(C.WAKE_MODE_LOCAL) // keep the processor awake while playing with the screen off
            .setSeekBackIncrementMs(15_000)
            .setSeekForwardIncrementMs(30_000)
            .build()
    }

    /** Tapping the notification opens Reed straight on the Player screen. */
    private fun openPlayerIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN_PLAYER, true)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /**
     * The app asks to play a book by sending ONE item whose id is the book's id. Here that becomes the book's real
     * audio files, with its title, author and cover, starting where listening stopped last time.
     */
    private inner class LoadBookCallback : MediaSession.Callback {
        /** Reed's own screens may also set and cancel the sleep timer (other controllers, like the notification, may not). */
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            // The notification (and the lock screen, which shows the same controls) may also bookmark
            if (session.isMediaNotificationController(controller)) {
                val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                    .add(SessionCommand(COMMAND_BOOKMARK, Bundle.EMPTY))
                    .build()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session).setAvailableSessionCommands(commands).build()
            }
            if (controller.packageName != packageName) return super.onConnect(session, controller)
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(SessionCommand(COMMAND_BOOKMARK, Bundle.EMPTY))
                .add(SessionCommand(COMMAND_WORD_CLIP, Bundle.EMPTY))
                .add(SessionCommand(COMMAND_PULSE_START, Bundle.EMPTY))
                .add(SessionCommand(COMMAND_PULSE_STOP, Bundle.EMPTY))
                .add(SessionCommand(COMMAND_SLEEP_SET, Bundle.EMPTY))
                .add(SessionCommand(COMMAND_SLEEP_CANCEL, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session).setAvailableSessionCommands(commands).build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                COMMAND_SLEEP_SET -> startSleepTimer(
                    when {
                        args.getBoolean(ARG_END_OF_TRACK) -> SleepTimer.EndOfTrack
                        args.containsKey(ARG_AT_POSITION_MS) ->
                            SleepTimer.AtPosition(args.getInt(ARG_AT_FILE_INDEX), args.getLong(ARG_AT_POSITION_MS))
                        else -> SleepTimer.Minutes(SystemClock.elapsedRealtime() + args.getLong(ARG_DURATION_MS))
                    },
                )
                COMMAND_SLEEP_CANCEL -> stopSleepTimer()
                COMMAND_BOOKMARK -> bookmarkNarrator(session.player)
                COMMAND_WORD_CLIP -> playWordClip(
                    session.player, args.getString(ARG_BOOK_ID).orEmpty(), args.getLong(ARG_FROM_MS), args.getLong(ARG_TO_MS),
                )
                COMMAND_PULSE_START -> startPulse(session.player)
                COMMAND_PULSE_STOP -> stopPulse(session.player)
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future { itemsFor(mediaItems.first().mediaId) }
    }

    /** A book's audio files as the player's items, with its title, author and cover, from where listening stopped. */
    private suspend fun itemsFor(bookId: String): MediaSession.MediaItemsWithStartPosition {
        run {
            val book = app.libraryRepository.bookForListening(bookId)
            val queue = book?.let { PlaybackQueue.from(it.copy(audioFiles = it.audioFiles.filter(File::exists))) }
            if (queue == null) {
                // Step 42: a book with no audio (an ebook alone) has nothing to play: an empty queue, not a crash. The
                // screens never ask (no pill, no Play from here), so this is only a safety net.
                Log.w(TAG, "Book $bookId has no audio to play")
                return MediaSession.MediaItemsWithStartPosition(emptyList(), C.INDEX_UNSET, C.TIME_UNSET)
            }
            val metadata = MediaMetadata.Builder()
                .setTitle(book.title)
                .setArtist(book.author.ifBlank { null })
                .setAlbumTitle(book.title)
                .setArtworkUri(book.coverImagePath?.let { Uri.fromFile(File(it)) })
                .setMediaType(MediaMetadata.MEDIA_TYPE_AUDIO_BOOK_CHAPTER)
                // The book's remembered speed travels with its items; it's applied when the book starts (see below)
                .setExtras(Bundle().apply { putFloat(EXTRA_SPEED, Speed.nearestStep(book.speed)) })
                .build()
            val items = queue.filePaths.mapIndexed { i, path ->
                MediaItem.Builder()
                    .setMediaId(queue.mediaId(i))
                    .setUri(Uri.fromFile(File(path)))
                    .setMediaMetadata(metadata)
                    .build()
            }
            return MediaSession.MediaItemsWithStartPosition(items, queue.start.fileIndex, queue.start.positionMs)
        }
    }

    /** Saves the listening position every 5 s while playing, and on pause and seek, even with Reed's screens closed. */
    private inner class SaveWhenItMatters(private val player: Player) : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            saver?.cancel()
            if (isPlaying) {
                saver = scope.launch {
                    while (isActive) {
                        delay(5_000)
                        savePosition(player)
                    }
                }
            } else {
                savePosition(player)
            }
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) savePosition(player)
        }
    }

    /** Applies each book's remembered speed, saves speed changes, and stops a fading sleep timer if you press play or pause. */
    private inner class SpeedAndSleepRules(private val player: Player) : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                mediaItem?.mediaMetadata?.extras?.getFloat(EXTRA_SPEED, 1f)?.let { player.setPlaybackSpeed(it) }
            }
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            if (clipping) return
            val bookId = player.currentMediaItem?.mediaId?.let(PlaybackQueue::bookIdOf) ?: return
            app.appScope.launch {
                try {
                    app.libraryRepository.saveSpeed(bookId, playbackParameters.speed)
                } catch (e: Exception) {
                    Log.w(TAG, "Couldn't save the speed", e)
                }
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (playWhenReady) PlaybackSmoothness.playPressedAt = System.currentTimeMillis()
            // You pressed play (or pause) while the sound was fading: the timer is over, full volume again
            if (sleep != null && player.volume < 1f && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) stopSleepTimer()
        }
    }

    /** Starts (or replaces) the sleep timer. It runs here in the service, so it also works with Reed's screens closed. */
    private fun startSleepTimer(timer: SleepTimer) {
        val s = session ?: return
        val player = s.player
        stopSleepTimer()
        sleep = timer
        // Stop at the end of this file instead of rolling into the next (also for a chapter that ends where its file ends)
        if (timer !is SleepTimer.Minutes) (player as? ExoPlayer)?.pauseAtEndOfMediaItems = true
        publishSleepTimer(timer)
        sleepJob = scope.launch {
            while (isActive) {
                val fileDuration = player.duration.takeIf { it != C.TIME_UNSET }
                val remaining = SleepMath.remainingMs(
                    timer, SystemClock.elapsedRealtime(), fileDuration, player.currentPosition, player.playbackParameters.speed,
                    player.currentMediaItemIndex,
                )
                if (remaining == null && timer is SleepTimer.AtPosition) {
                    stopSleepTimer() // you jumped to another chapter: this timer isn't for where you are now
                    return@launch
                }
                if (remaining != null) {
                    player.volume = SleepMath.fadeVolume(remaining) // full until the last 5 s, then fading
                    val reachedEnd = remaining <= 0 || (timer !is SleepTimer.Minutes && !player.playWhenReady && remaining < 1_000)
                    if (reachedEnd) {
                        player.pause()
                        stopSleepTimer()
                        return@launch
                    }
                }
                delay(100)
            }
        }
    }

    private fun stopSleepTimer() {
        sleepJob?.cancel()
        sleepJob = null
        sleep = null
        session?.player?.let { player ->
            player.volume = 1f
            (player as? ExoPlayer)?.pauseAtEndOfMediaItems = false
        }
        publishSleepTimer(null)
    }

    /** Tells Reed's screens about the timer (they show the countdown), and whether a word is being played. */
    private fun publishSleepTimer(timer: SleepTimer?) {
        session?.setSessionExtras(
            Bundle().apply {
                if (clipping) putBoolean(EXTRA_WORD_CLIP, true)
                if (pulseRestore != null) putBoolean(EXTRA_PULSE, true)
                when (timer) {
                    is SleepTimer.Minutes -> putLong(EXTRA_SLEEP_ENDS_AT, timer.endsAtMs)
                    SleepTimer.EndOfTrack -> putBoolean(EXTRA_SLEEP_END_OF_TRACK, true)
                    is SleepTimer.AtPosition -> {
                        putInt(EXTRA_SLEEP_AT_FILE_INDEX, timer.fileIndex)
                        putLong(EXTRA_SLEEP_AT_POSITION_MS, timer.positionMs)
                    }
                    null -> Unit
                }
            },
        )
    }

    /**
     * The word card's Narrator chip: plays book [bookId] from [fromMs] to [toMs] (whole-book audio time), then puts the
     * player back exactly as it was (the same book at the same place, playing or paused; another book reloaded where it
     * was; or empty). Nothing is saved meanwhile, so no reading or listening place moves.
     */
    private fun playWordClip(player: Player, bookId: String, fromMs: Long, toMs: Long) {
        if (clipping || bookId.isEmpty() || toMs <= fromMs) return
        val loaded = player.currentMediaItem?.mediaId?.let(PlaybackQueue::bookIdOf)
        val wasPlaying = player.playWhenReady
        val index = player.currentMediaItemIndex
        val position = player.currentPosition.coerceAtLeast(0L)
        if (loaded != null) savePosition(player) // where it really is, before anything moves
        clipping = true
        publishSleepTimer(sleep)
        scope.launch {
            try {
                val book = app.libraryRepository.bookForListening(bookId) ?: return@launch
                val time = BookTime(withContext(Dispatchers.IO) { book.audioFiles.map(AudioFiles::durationOf) })
                if (loaded != bookId) {
                    if (wasPlaying) player.pause()
                    val items = itemsFor(bookId)
                    player.setMediaItems(items.mediaItems, items.startIndex, items.startPositionMs)
                    player.prepare()
                }
                val start = time.filePosition(fromMs)
                player.seekTo(start.fileIndex, start.positionMs)
                player.play()
                val began = SystemClock.elapsedRealtime()
                val limit = ((toMs - fromMs) / player.playbackParameters.speed).toLong() + 3_000
                while (SystemClock.elapsedRealtime() - began < limit) {
                    delay(15)
                    val now = time.bookPosition(AudioPosition(player.currentMediaItemIndex, player.currentPosition.coerceAtLeast(0L)))
                    if (player.isPlaying && now >= toMs) break
                }
                player.pause()
                Log.i(TAG, "Word clip ${fromMs}–$toMs ms of $bookId played; back to " +
                    (if (loaded == null) "an empty player" else "$loaded file $index at $position ms, ${if (wasPlaying) "playing" else "paused"}"))
                when {
                    loaded == bookId -> {
                        player.seekTo(index, position)
                        if (wasPlaying) player.play()
                    }
                    loaded != null -> {
                        val items = itemsFor(loaded) // from its saved place: saved just before the clip
                        player.setMediaItems(items.mediaItems, items.startIndex, items.startPositionMs)
                        player.prepare()
                        if (wasPlaying) player.play()
                    }
                    else -> {
                        player.stop()
                        player.clearMediaItems()
                    }
                }
                delay(150) // let the seek back settle before saving is allowed again
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't play the word", e)
            } finally {
                clipping = false
                publishSleepTimer(sleep)
            }
        }
    }

    /**
     * "Match the pulse" (Step 37): lends the player to the click track (one soft click every 0.8 s, looping, at 1×), so
     * the clicks come out through the same player, output and clock as the book. The book is paused and nothing is saved;
     * [stopPulse] puts it back exactly: the same file and position, playing or paused, its own speed.
     */
    private fun startPulse(player: Player) {
        if (clipping || pulseRestore != null) return
        val loaded = player.currentMediaItem?.mediaId?.takeIf { it != PULSE_MEDIA_ID }?.let(PlaybackQueue::bookIdOf)
        val exo = player as? ExoPlayer
        pulseRestore = PulseRestore(loaded, player.currentMediaItemIndex, player.currentPosition.coerceAtLeast(0L), player.playWhenReady,
            exo?.pauseAtEndOfMediaItems == true)
        clipping = true
        publishSleepTimer(sleep)
        player.pause()
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) { ClickTrack.file(cacheDir) }
                if (pulseRestore == null) return@launch // closed meanwhile
                exo?.pauseAtEndOfMediaItems = false
                player.setMediaItem(
                    MediaItem.Builder()
                        .setMediaId(PULSE_MEDIA_ID)
                        .setUri(Uri.fromFile(file))
                        .setMediaMetadata(MediaMetadata.Builder().setTitle("Timing check").setArtist("Reed").build())
                        .build(),
                )
                player.repeatMode = Player.REPEAT_MODE_ONE
                player.setPlaybackSpeed(1f)
                player.prepare()
                player.play()
                Log.i(TAG, "Match the pulse: clicks playing; the book (${loaded ?: "none"}) waits at file ${pulseRestore?.index} " +
                    "${pulseRestore?.positionMs} ms, ${if (pulseRestore?.wasPlaying == true) "playing" else "paused"}")
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't start the clicks", e)
            }
        }
    }

    private fun stopPulse(player: Player) {
        val r = pulseRestore ?: return
        player.pause()
        player.repeatMode = Player.REPEAT_MODE_OFF
        scope.launch {
            try {
                if (r.bookId != null) {
                    val items = itemsFor(r.bookId)
                    // Exactly where it was (not the saved place): the book's own speed comes back with its items
                    player.setMediaItems(items.mediaItems, r.index, r.positionMs)
                    player.prepare()
                    if (r.wasPlaying) player.play()
                } else {
                    player.stop()
                    player.clearMediaItems()
                }
                (player as? ExoPlayer)?.pauseAtEndOfMediaItems = r.pauseAtEnd
                Log.i(TAG, "Match the pulse closed: back to ${r.bookId ?: "an empty player"} file ${r.index} at ${r.positionMs} ms, " +
                    if (r.wasPlaying) "playing" else "paused")
                delay(150) // let it settle before saving is allowed again
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't put the book back after the clicks", e)
            } finally {
                pulseRestore = null
                clipping = false
                publishSleepTimer(sleep)
            }
        }
    }

    /** The Bookmark button: bookmarks the sentence the narrator is reading (Reed's screens show the toast if open). */
    private fun bookmarkNarrator(player: Player) {
        val bookId = player.currentMediaItem?.mediaId?.let(PlaybackQueue::bookIdOf) ?: return
        val position = AudioPosition(player.currentMediaItemIndex, player.currentPosition.coerceAtLeast(0L))
        app.appScope.launch {
            try {
                val book = app.libraryRepository.bookForListening(bookId) ?: return@launch
                val time = BookTime(withContext(Dispatchers.IO) { book.audioFiles.map(AudioFiles::durationOf) })
                val chapters = app.chapterLoader.chapters(bookId)
                val at = time.bookPosition(position)
                // Step 42b: an audiobook alone has no sentence to bookmark: the audio time is the bookmark
                if (app.libraryRepository.bookForReading(bookId) == null) {
                    app.audioBookmarkStore.add(bookId, at)
                    Log.i(TAG, "Bookmarked ${formatTime(at)} (audio time) from the notification or lock screen")
                    return@launch
                }
                val sentence = NarratorSentence.at(app.syncStore, bookId, at, chapters) ?: return@launch
                app.bookmarkStore.add(bookId, sentence)
                Log.i(TAG, "Bookmarked $sentence from the notification or lock screen")
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't bookmark", e)
            }
        }
    }

    private fun savePosition(player: Player) {
        if (clipping) return // playing one word for the word card: no place moves
        val mediaId = player.currentMediaItem?.mediaId ?: return
        val position = AudioPosition(player.currentMediaItemIndex, player.currentPosition.coerceAtLeast(0L))
        val bookId = PlaybackQueue.bookIdOf(mediaId)
        app.appScope.launch {
            try {
                app.libraryRepository.saveListeningPosition(bookId, position)
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't save the listening position", e)
            }
        }
    }

    companion object {
        private const val TAG = "PlaybackService"
        private const val EXTRA_SPEED = "reed.speed"

        /** Play one word (the word card's Narrator chip): [ARG_BOOK_ID], [ARG_FROM_MS], [ARG_TO_MS] (whole-book audio ms). */
        const val COMMAND_WORD_CLIP = "reed.WORD_CLIP"
        const val ARG_BOOK_ID = "book_id"
        const val ARG_FROM_MS = "from_ms"
        const val ARG_TO_MS = "to_ms"
        /** In the session extras while a word is being played (also while the pulse check has the player). */
        const val EXTRA_WORD_CLIP = "reed.word_clip"
        /** "Match the pulse" (Step 37): start / stop the click track; in the session extras while it plays. */
        const val COMMAND_PULSE_START = "reed.PULSE_START"
        const val COMMAND_PULSE_STOP = "reed.PULSE_STOP"
        const val EXTRA_PULSE = "reed.pulse"
        /** The click track's item (never a book). */
        const val PULSE_MEDIA_ID = "reed:timing-check"

        /** Bookmark the narrator's sentence (the notification's and lock screen's Bookmark button). */
        const val COMMAND_BOOKMARK = "reed.BOOKMARK"

        // Sleep timer: commands from Reed's screens, and what the service tells them back
        const val COMMAND_SLEEP_SET = "reed.SLEEP_SET"
        const val COMMAND_SLEEP_CANCEL = "reed.SLEEP_CANCEL"
        const val ARG_DURATION_MS = "duration_ms"
        const val ARG_END_OF_TRACK = "end_of_track"
        const val EXTRA_SLEEP_ENDS_AT = "reed.sleep.ends_at"
        const val EXTRA_SLEEP_END_OF_TRACK = "reed.sleep.end_of_track"
        const val ARG_AT_FILE_INDEX = "at_file_index"
        const val ARG_AT_POSITION_MS = "at_position_ms"
        const val EXTRA_SLEEP_AT_FILE_INDEX = "reed.sleep.at_file_index"
        const val EXTRA_SLEEP_AT_POSITION_MS = "reed.sleep.at_position_ms"
    }
}

/**
 * Logs every audio underrun (tag PlaybackSmoothness): the sound card ran out of sound to play, which you hear as a
 * stutter. Step 30 checks that syncing in the background never causes one. [underruns] counts them since Reed started.
 */
@androidx.annotation.OptIn(UnstableApi::class)
object PlaybackSmoothness : androidx.media3.exoplayer.analytics.AnalyticsListener {
    @Volatile var underruns = 0
        private set

    /** When play was last pressed (wall clock ms), for the Step 35 check below. */
    @Volatile var playPressedAt = 0L

    /** The output latency Android reports now (set by the app; logged next to Media3's measurement). */
    @Volatile var reportedLatencyMs: Int? = null

    /**
     * Step 35 check (debug builds): Media3 tells us when the sound actually started coming out of the output (from
     * AudioTrack timestamps). Its position only moves from then on, so it already means "what's being heard".
     */
    override fun onAudioPositionAdvancing(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, playoutStartSystemTimeMs: Long) {
        if (!com.trnzdeus.reed.BuildConfig.DEBUG || playPressedAt == 0L) return
        android.util.Log.i(
            "Timing",
            "Sound started coming out ${playoutStartSystemTimeMs - playPressedAt} ms after play; the position moves from then " +
                "(Android reports ${reportedLatencyMs?.let { "$it ms" } ?: "no"} output latency)",
        )
    }

    override fun onAudioUnderrun(
        eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
        bufferSize: Int,
        bufferSizeMs: Long,
        elapsedSinceLastFeedMs: Long,
    ) {
        underruns++
        android.util.Log.w("PlaybackSmoothness", "Audio underrun #$underruns (buffer $bufferSizeMs ms, last fed $elapsedSinceLastFeedMs ms ago)")
    }
}
