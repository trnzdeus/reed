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
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            val bookId = mediaItems.first().mediaId
            val book = app.libraryRepository.bookForListening(bookId)
            val queue = book?.let { PlaybackQueue.from(it.copy(audioFiles = it.audioFiles.filter(File::exists))) }
                ?: throw IllegalArgumentException("Book $bookId has no audio to play")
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
            MediaSession.MediaItemsWithStartPosition(items, queue.start.fileIndex, queue.start.positionMs)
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

    /** Tells Reed's screens about the timer (they show the countdown). */
    private fun publishSleepTimer(timer: SleepTimer?) {
        session?.setSessionExtras(
            Bundle().apply {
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

    /** The Bookmark button: bookmarks the sentence the narrator is reading (Reed's screens show the toast if open). */
    private fun bookmarkNarrator(player: Player) {
        val bookId = player.currentMediaItem?.mediaId?.let(PlaybackQueue::bookIdOf) ?: return
        val position = AudioPosition(player.currentMediaItemIndex, player.currentPosition.coerceAtLeast(0L))
        app.appScope.launch {
            try {
                val book = app.libraryRepository.bookForListening(bookId) ?: return@launch
                val time = BookTime(withContext(Dispatchers.IO) { book.audioFiles.map(AudioFiles::durationOf) })
                val chapters = app.chapterLoader.chapters(bookId)
                val sentence = NarratorSentence.at(app.syncStore, bookId, time.bookPosition(position), chapters) ?: return@launch
                app.bookmarkStore.add(bookId, sentence)
                Log.i(TAG, "Bookmarked $sentence from the notification or lock screen")
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't bookmark", e)
            }
        }
    }

    private fun savePosition(player: Player) {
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
