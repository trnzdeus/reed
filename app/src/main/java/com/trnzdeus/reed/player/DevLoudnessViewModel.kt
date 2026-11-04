package com.trnzdeus.reed.player

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.audio.AudioFiles
import com.trnzdeus.reed.audio.analysis.LoudnessMeter
import com.trnzdeus.reed.audio.analysis.LoudnessResult
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.sync.align.PauseMap
import com.trnzdeus.reed.sync.align.Pauses
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the developer screen shows. */
data class DevLoudnessState(
    val running: Boolean = false,
    val progress: Float = 0f,
    val result: LoudnessResult? = null,
    val pauses: PauseMap? = null,
    val thresholdDb: Float? = null,
    val message: String? = null,
)

/** Runs the loudness measurement for the developer screen, in the background; it can be cancelled. */
class DevLoudnessViewModel(private val repository: LibraryRepository) : ViewModel() {

    private val _state = MutableStateFlow(DevLoudnessState())
    val state: StateFlow<DevLoudnessState> = _state.asStateFlow()
    private var job: Job? = null

    /** Measures [startMs]…[endMs] (whole-book audio time) of [bookId]. */
    fun measure(bookId: String, startMs: Long, endMs: Long) {
        job?.cancel()
        _state.value = DevLoudnessState(running = true)
        job = viewModelScope.launch {
            try {
                val book = repository.bookForListening(bookId) ?: error("Book not found")
                val durations = withContext(Dispatchers.IO) { book.audioFiles.map { AudioFiles.durationOf(it) ?: error("Unknown length: ${it.name}") } }
                val result = LoudnessMeter().measure(book.audioFiles, durations, startMs, endMs) { p ->
                    _state.update { it.copy(progress = p) }
                }
                val pauses = withContext(Dispatchers.Default) { Pauses.detect(result.frames) }
                _state.value = DevLoudnessState(result = result, pauses = pauses, thresholdDb = Pauses.threshold(result.frames), progress = 1f)
                Log.i(TAG, "Measured ${result.audioMs} ms of audio in ${result.decodeMs} ms: ${result.frames.size} frames, " +
                    "${pauses.pauses.size} pauses, heap ${result.startJavaHeapBytes / 1024} → peak ${result.peakJavaHeapBytes / 1024} KB, " +
                    "native ${result.startNativeHeapBytes / 1024} → peak ${result.peakNativeHeapBytes / 1024} KB")
            } catch (e: CancellationException) {
                _state.update { it.copy(running = false, message = "Cancelled") }
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Measuring failed", e)
                _state.value = DevLoudnessState(message = "Failed: ${e.message}")
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        _state.update { it.copy(running = false, message = "Cancelled") }
    }

    companion object {
        private const val TAG = "DevLoudness"

        val Factory = viewModelFactory {
            initializer { DevLoudnessViewModel((this[APPLICATION_KEY] as ReedApplication).libraryRepository) }
        }
    }
}
