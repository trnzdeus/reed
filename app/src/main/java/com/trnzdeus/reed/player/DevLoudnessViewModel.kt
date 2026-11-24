package com.trnzdeus.reed.player

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.audio.AudioOutput
import com.trnzdeus.reed.audio.AudioFiles
import com.trnzdeus.reed.audio.analysis.LoudnessMeter
import com.trnzdeus.reed.audio.analysis.LoudnessResult
import com.trnzdeus.reed.audio.sync.ChapterSyncState
import com.trnzdeus.reed.audio.sync.ChapterSyncer
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.data.SyncStore
import com.trnzdeus.reed.data.SyncedChapter
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.sync.align.PauseMap
import com.trnzdeus.reed.sync.align.Pauses
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.map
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

/** One row of the developer screen's sentence list. */
data class DevSentence(val id: SentenceId, val text: String, val startMs: Long?)

/** The sync of the chapter on the developer screen: its saved details and every sentence with its time. */
data class DevSync(
    val chapter: SyncedChapter?,
    val sentences: List<DevSentence>,
    val range: com.trnzdeus.reed.data.TextRange?,
    /** Step 45: what the chapter's last landmark pass heard: used, rejected (with why) and clips that gave none. */
    val landmarks: List<com.trnzdeus.reed.data.AutoLandmark> = emptyList(),
    /** Step 46: the chapter's word times and the pieces its word pass has done (or that failed). */
    val wordTimings: List<com.trnzdeus.reed.data.WordTiming> = emptyList(),
    val wordPieces: List<com.trnzdeus.reed.data.WordPiece> = emptyList(),
    /** Step 47: the sync map's rows with the aligner's start beside each start moved to its first word. */
    val startRows: List<com.trnzdeus.reed.data.StartRow> = emptyList(),
) {
    /** Step 47: starts moved to their first word (sentence ID, ms moved: new minus the aligner's), largest first. */
    val movedStarts: List<Pair<SentenceId, Long>> get() =
        startRows.mapNotNull { r -> r.alignedMs?.let { r.id to r.startMs - it } }.sortedByDescending { kotlin.math.abs(it.second) }

    /** Step 46: every word of the chapter's text (as the word pass counts them). */
    val totalWords: Int get() = sentences.sumOf { s -> com.trnzdeus.reed.sync.landmarks.SpokenWords.of(s.text).distinctBy { it.char }.size }

    /**
     * Step 46: sentences whose first word starts more than 0.3 s from the sentence's start (sentence ID, ms: first word
     * minus sentence start), largest first; logged for Step 47, the sync map isn't changed by them.
     */
    val firstWordGaps: List<Pair<SentenceId, Long>> get() {
        val byId = wordTimings.groupBy { it.id }
        return sentences.mapNotNull { s ->
            val start = s.startMs ?: return@mapNotNull null
            val firstChar = com.trnzdeus.reed.sync.landmarks.SpokenWords.of(s.text).firstOrNull()?.char ?: return@mapNotNull null
            val w = byId[s.id]?.firstOrNull { it.char == firstChar } ?: return@mapNotNull null
            (s.id to w.startMs - start).takeIf { kotlin.math.abs(it.second) > 300 }
        }.sortedByDescending { kotlin.math.abs(it.second) }
    }

    /** Step 46: sentences with a timed first word (what [firstWordGaps] is out of). */
    val sentencesWithFirstWord: Int get() {
        val ids = wordTimings.groupBy { it.id }
        return sentences.count { s ->
            val firstChar = com.trnzdeus.reed.sync.landmarks.SpokenWords.of(s.text).firstOrNull()?.char
            s.startMs != null && firstChar != null && ids[s.id]?.any { it.char == firstChar } == true
        }
    }
}

/** Runs the loudness measurement for the developer screen, in the background; it can be cancelled. */
class DevLoudnessViewModel(
    private val repository: LibraryRepository,
    private val syncer: ChapterSyncer,
    private val syncStore: SyncStore,
    /** How the chapter playing stands in the sync queue (Step 30). */
    val queueState: StateFlow<ChapterSyncState?> = MutableStateFlow(null),
    /** The audio output and its reported delay, for the live readout. */
    val audioOutput: StateFlow<AudioOutput?> = MutableStateFlow(null),
    /** "Narrator is here" corrections (Step 38): counted, and cleared with the button. */
    private val narratorHere: com.trnzdeus.reed.audio.sync.NarratorHere? = null,
    private val landmarks: com.trnzdeus.reed.data.LandmarkStore? = null,
) : ViewModel() {

    /** How many of my corrections [bookId] has. */
    fun corrections(bookId: String): kotlinx.coroutines.flow.Flow<Int> =
        landmarks?.observe(bookId)?.map { all -> all.count { it.source == com.trnzdeus.reed.data.Landmark.USER } }
            ?: kotlinx.coroutines.flow.flowOf(0)

    /** "Clear my corrections for this book": undoes them all (newest first), so the timings are as they were. */
    fun clearCorrections(bookId: String, audioChapter: Int, chapter: BookChapter) {
        val n = narratorHere ?: return
        viewModelScope.launch {
            n.clearAll(bookId)
            loadSync(bookId, audioChapter, chapter)
        }
    }

    private val _state = MutableStateFlow(DevLoudnessState())
    val state: StateFlow<DevLoudnessState> = _state.asStateFlow()
    private var job: Job? = null

    private val _sync = MutableStateFlow<DevSync?>(null)
    val sync: StateFlow<DevSync?> = _sync.asStateFlow()

    /** The sync status of whichever chapter is being synced (from the syncer). */
    val syncState: StateFlow<ChapterSyncState?> = syncer.state

    /** Loads the saved sync of [audioChapter] (its details and the sentences with their times). */
    fun loadSync(bookId: String, audioChapter: Int, chapter: BookChapter) {
        viewModelScope.launch {
            if (chapter.text == null) return@launch run { _sync.value = DevSync(null, emptyList(), null) }
            val text = syncer.chapterSentences(bookId, chapter)
            val starts = text?.let { syncStore.sentenceStarts(bookId, it.range) }.orEmpty().associate { it.id to it.startMs }
            _sync.value = DevSync(
                syncStore.syncedChapter(bookId, audioChapter),
                text?.sentences.orEmpty().map { DevSentence(it.id, it.text, starts[it.id]) },
                text?.range,
                syncStore.autoLandmarks(bookId, audioChapter),
                syncStore.wordTimings(bookId, audioChapter),
                syncStore.wordPieces(bookId, audioChapter),
                text?.let { syncStore.startRows(bookId, it.range) }.orEmpty(),
            )
        }
    }

    /** Syncs the chapter again now (even if it's up to date), e.g. to time it. */
    fun syncAgain(bookId: String, audioChapter: Int) = syncer.ensureSynced(bookId, audioChapter, force = true)

    /** Measures [startMs]…[endMs] (whole-book audio time) of [bookId]. */
    fun measure(bookId: String, startMs: Long, endMs: Long) {
        job?.cancel()
        _state.value = DevLoudnessState(running = true)
        job = viewModelScope.launch {
            try {
                val book = repository.bookForListening(bookId) ?: error("Book not found")
                val durations = withContext(Dispatchers.IO) { book.audioFiles.map { AudioFiles.durationOf(it) ?: error("Unknown length: ${it.name}") } }
                val result = LoudnessMeter().measure(book.audioFiles, durations, startMs, endMs) { p ->
                    val rounded = (p * 100).toInt() / 100f // once per percent (each update redraws the screen)
                    if (rounded > _state.value.progress) _state.update { it.copy(progress = rounded) }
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
            initializer {
                val app = this[APPLICATION_KEY] as ReedApplication
                DevLoudnessViewModel(
                    app.libraryRepository, app.chapterSyncer, app.syncStore, app.syncQueue.state, app.audioOutput.output,
                    app.narratorHere, app.landmarkStore,
                )
            }
        }
    }
}
