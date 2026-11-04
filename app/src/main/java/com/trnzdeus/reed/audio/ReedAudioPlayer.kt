package com.trnzdeus.reed.audio

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import com.trnzdeus.reed.data.AudioPosition
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.data.ListenableBook
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
    /** null while the length isn't known yet. */
    val durationMs: Long? = null,
) {
    val isLoaded: Boolean get() = bookId != null
}

/**
 * Reed's one audio player for the whole app (so audio keeps going while you move between screens).
 * Wraps a Media3 ExoPlayer and remembers where you stopped listening, per book.
 *
 * Must be created and used on the main thread (ExoPlayer's rule).
 */
class ReedAudioPlayer(
    private val context: Context,
    private val repository: LibraryRepository,
    /** App-wide scope for saving, so a save started while closing still finishes. */
    private val appScope: CoroutineScope,
) {
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private var book: ListenableBook? = null
    private var bookTime = BookTime(emptyList())
    private var ticker: Job? = null
    private var loadJob: Job? = null

    private val player: ExoPlayer = buildPlayer().apply { addListener(PlayerListener()) }

    init {
        // No notification or background playback yet: when the whole app goes to the background, pause
        // (otherwise there'd be no way to stop the sound). The next step replaces this with a proper service.
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                player.pause()
                savePosition()
            }
        })
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun buildPlayer(): ExoPlayer {
        // MP3s have no exact "table of contents" for seeking; index seeking builds one, so jumps land on the right time
        val extractors = DefaultExtractorsFactory().setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()
        return ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(context, extractors))
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true) // pause for calls, other apps' sound…
            .setHandleAudioBecomingNoisy(true) // …and when headphones are unplugged
            .build()
    }

    /** Loads [bookId] (resuming where listening stopped) and, if [play], starts playing. Same book: just plays. */
    fun load(bookId: String, play: Boolean = true) {
        if (book?.id == bookId) {
            if (play) player.play()
            return
        }
        savePosition() // the book that was loaded before
        loadJob?.cancel()
        loadJob = mainScope.launch {
            val next = repository.bookForListening(bookId) ?: return@launch
            val files = next.audioFiles.filter { it.exists() }
            if (files.isEmpty()) return@launch
            val durations = withContext(Dispatchers.IO) { files.map(::durationOf) }
            book = next.copy(audioFiles = files)
            bookTime = BookTime(durations)
            val start = next.position?.takeIf { it.fileIndex in files.indices } ?: AudioPosition(0, 0L)
            player.setMediaItems(files.map { MediaItem.fromUri(Uri.fromFile(it)) }, start.fileIndex, start.positionMs)
            player.prepare()
            player.playWhenReady = play
            _state.value = PlayerState(
                bookId = next.id,
                title = next.title,
                author = next.author,
                coverImagePath = next.coverImagePath,
                positionMs = bookTime.bookPosition(start),
                durationMs = bookTime.totalMs,
                isBuffering = true,
            )
        }
    }

    fun playPause() {
        if (player.isPlaying) player.pause() else player.play()
    }

    /** Jumps forward (positive) or back (negative) by [deltaMs], staying inside the book. */
    fun skipBy(deltaMs: Long) = seekToBookPosition(currentBookPosition() + deltaMs)

    fun seekToBookPosition(positionMs: Long) {
        val total = bookTime.totalMs
        val target = bookTime.filePosition(if (total != null) positionMs.coerceIn(0L, total) else positionMs.coerceAtLeast(0L))
        player.seekTo(target.fileIndex, target.positionMs)
        refreshPosition()
        savePosition()
    }

    /** Stops and forgets the book (the mini player disappears). */
    fun unload() {
        savePosition()
        player.stop()
        player.clearMediaItems()
        book = null
        _state.value = PlayerState()
    }

    // ---- inside ----

    private fun currentBookPosition(): Long =
        bookTime.bookPosition(AudioPosition(player.currentMediaItemIndex, player.currentPosition.coerceAtLeast(0L)))

    private fun refreshPosition() {
        _state.update { it.copy(positionMs = currentBookPosition()) }
    }

    /** Saves where listening is now (in the background; safe to call often). */
    private fun savePosition() {
        val id = book?.id ?: return
        val position = AudioPosition(player.currentMediaItemIndex, player.currentPosition.coerceAtLeast(0L))
        appScope.launch {
            try {
                repository.saveListeningPosition(id, position)
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't save the listening position", e)
            }
        }
    }

    /** While playing: update the time on screen 4× a second, and save the position every 5 seconds. */
    private fun startTicker() {
        ticker?.cancel()
        ticker = mainScope.launch {
            var sinceSave = 0L
            while (isActive) {
                refreshPosition()
                delay(TICK_MS)
                sinceSave += TICK_MS
                if (sinceSave >= SAVE_EVERY_MS) {
                    savePosition()
                    sinceSave = 0L
                }
            }
        }
    }

    private inner class PlayerListener : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) {
                startTicker()
            } else {
                ticker?.cancel()
                refreshPosition()
                savePosition()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            _state.update { it.copy(isBuffering = playbackState == Player.STATE_BUFFERING) }
            if (playbackState == Player.STATE_READY) fillInDuration()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = refreshPosition()
    }

    /** If a file's length couldn't be read up front, take it from the player once that file is ready. */
    private fun fillInDuration() {
        if (bookTime.totalMs != null) return
        val files = book?.audioFiles ?: return
        val index = player.currentMediaItemIndex
        val known = player.duration.takeIf { it != C.TIME_UNSET } ?: return
        bookTime = BookTime(files.indices.map { i -> if (i == index) known else bookTimeDuration(i) })
        _state.update { it.copy(durationMs = bookTime.totalMs) }
    }

    private fun bookTimeDuration(index: Int): Long? =
        (bookTime.bookPosition(AudioPosition(index + 1, 0)) - bookTime.bookPosition(AudioPosition(index, 0))).takeIf { it > 0 }

    private fun durationOf(file: File): Long? = try {
        MediaMetadataRetriever().use { retriever ->
            retriever.setDataSource(file.path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        }
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't read the length of ${file.name}", e)
        null
    }

    private companion object {
        const val TAG = "ReedAudioPlayer"
        const val TICK_MS = 250L
        const val SAVE_EVERY_MS = 5_000L
    }
}
