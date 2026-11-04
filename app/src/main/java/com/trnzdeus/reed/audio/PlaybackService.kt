package com.trnzdeus.reed.audio

import android.app.PendingIntent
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

    override fun onCreate() {
        super.onCreate()
        val player = buildPlayer()
        player.addListener(SaveWhenItMatters(player))
        session = MediaSession.Builder(this, player)
            .setCallback(LoadBookCallback())
            .setSessionActivity(openPlayerIntent())
            // The notification's and lock screen's extra buttons: back 15 s and forward 30 s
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

    private companion object {
        const val TAG = "PlaybackService"
    }
}
