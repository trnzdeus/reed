package com.trnzdeus.reed.reader

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.audio.ChapterSync
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.data.ReaderSettings
import com.trnzdeus.reed.data.SettingsRepository
import com.trnzdeus.reed.epub.Chapter
import com.trnzdeus.reed.epub.EpubFile
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.epub.TocEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

sealed interface ReaderUiState {
    data object Loading : ReaderUiState
    data object CouldNotOpen : ReaderUiState

    /**
     * @param bookId which book this is (positions are saved for it)
     * @param chapters the chapters read so far (more arrive while [loadingMore] is true)
     * @param toc the book's own table of contents (empty if it has none)
     * @param bookmark where to open: the saved position, or null to start at the beginning (or at [jumpTo])
     * @param jumpTo a chapter to show instead (opened from the Player at the chapter playing), or null
     */
    data class Ready(
        val bookId: String,
        val title: String,
        val chapters: List<Chapter>,
        val loadingMore: Boolean,
        val toc: List<TocEntry>,
        val bookmark: SentenceId?,
        val jumpTo: JumpTo? = null,
    ) : ReaderUiState
}

/**
 * "Show page [chapter]" (spine index), or exactly [sentence] when known; [request] tells requests apart, so each one is
 * carried out once.
 */
data class JumpTo(val chapter: Int, val request: Long, val sentence: SentenceId? = null)

/**
 * Open at the audio playing: its chapter's [pages] (spine indexes), or exactly the [sentence] being spoken when the chapter
 * is synced. [request] = a unique number for this request.
 */
data class OpenAt(val pages: IntRange, val request: Long, val sentence: SentenceId? = null)

/**
 * Loads a book's text for the Reader (the first chapters appear as soon as they're read) and saves the
 * reading position. One ViewModel is reused for whichever book is open, so only one book's text is in memory.
 *
 * @param appScope for saving: an app-wide scope, so a save started while leaving the Reader still finishes.
 */
class ReaderViewModel(
    private val repository: LibraryRepository,
    private val settingsRepository: SettingsRepository,
    private val appScope: CoroutineScope,
    private val cacheDir: File,
) : ViewModel() {

    private val _state = MutableStateFlow<ReaderUiState>(ReaderUiState.Loading)
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    /** Text size and theme. null until loaded, so the book is never laid out at the wrong size first. */
    val settings: StateFlow<ReaderSettings?> =
        settingsRepository.readerSettings().stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private var openBookId: String? = null
    private var openEpubFile: File? = null
    private var loadJob: Job? = null
    /** The EPUB kept open while reading, to copy pictures out of it when they're first shown. */
    private var imageSource: EpubFile? = null
    private val imageLock = Mutex()
    private var lastSaved: Triple<String, SentenceId, Float?>? = null
    /** Where you are in the open book: the newest saved position (or the bookmark it opened with). */
    private var latestPosition: SentenceId? = null
    /** Open-at requests already carried out (so rotating the phone doesn't jump again). */
    private val handledRequests = mutableSetOf<Long>()
    /** The chapter to jump to once the book is shown, if any. */
    private var pendingJump: JumpTo? = null

    /**
     * Opens [bookId], unless it's already open (e.g. after the phone was rotated).
     * [openAt]: opened from the Player; if your reading position is already on one of those pages it's kept
     * (it's more precise), otherwise the Reader jumps to the first of them.
     */
    fun open(bookId: String, openAt: OpenAt? = null) {
        val request = openAt?.takeIf { handledRequests.add(it.request) }
        if (bookId == openBookId) {
            if (request != null) applyOpenAt(request)
            return
        }
        openBookId = bookId
        latestPosition = null
        pendingJump = null
        loadJob?.cancel()
        _state.value = ReaderUiState.Loading
        loadJob = viewModelScope.launch { load(bookId, request) }
    }

    /** For a book that's already open (or still loading): keep the place, or jump to the chapter. */
    private fun applyOpenAt(openAt: OpenAt) {
        // The exact sentence being spoken always wins; at chapter level, a reading position in that chapter is kept
        if (openAt.sentence == null && ChapterSync.keepsReadingPosition(latestPosition, openAt.pages)) return
        val jump = openAt.sentence?.let { JumpTo(it.chapter, openAt.request, it) } ?: JumpTo(openAt.pages.first, openAt.request)
        pendingJump = jump
        (_state.value as? ReaderUiState.Ready)?.let { _state.value = it.copy(jumpTo = jump) }
    }

    /** The Reader was closed: forget the text, to free memory. */
    fun close() {
        loadJob?.cancel()
        openBookId = null
        openEpubFile = null
        _state.value = ReaderUiState.Loading
        closeImageSource()
    }

    override fun onCleared() = closeImageSource()

    fun updateSettings(settings: ReaderSettings) {
        appScope.launch { settingsRepository.save(settings) }
    }

    /**
     * The picture at [path] (inside the open book's EPUB) as a file Coil can show. Copied into the cache folder
     * the first time it's needed. Null if it can't be read.
     */
    suspend fun imageFile(path: String): File? = withContext(Dispatchers.IO) {
        val bookId = openBookId ?: return@withContext null
        val epubFile = openEpubFile ?: return@withContext null
        val target = File(cacheDir, "epub-images/$bookId/$path")
        if (target.exists()) return@withContext target
        imageLock.withLock {
            if (target.exists()) return@withLock target
            try {
                val epub = imageSource ?: EpubFile.open(epubFile).also { imageSource = it }
                target.parentFile?.mkdirs()
                val partial = File(target.path + ".partial")
                partial.outputStream().use { epub.copyEntry(path, it) }
                if (partial.renameTo(target)) target else null
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't read picture $path", e)
                null
            }
        }
    }

    private fun closeImageSource() {
        // Closed in the background, once any picture copy that's still running has finished
        val source = imageSource ?: return
        imageSource = null
        appScope.launch { imageLock.withLock { source.close() } }
    }

    /**
     * Saves the ONE shared bookmark for [bookId]. [progress] is null while the book is still loading (total unknown).
     * Skipped if nothing changed since the last save.
     */
    fun savePosition(bookId: String, position: SentenceId, progress: Float?) {
        val entry = Triple(bookId, position, progress)
        if (bookId == openBookId) latestPosition = position
        if (entry == lastSaved) return
        lastSaved = entry
        appScope.launch {
            try {
                repository.saveReadingPosition(bookId, position, progress)
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't save the reading position", e)
            }
        }
    }

    private suspend fun load(bookId: String, openAt: OpenAt?) {
        val book = repository.bookForReading(bookId)
        if (book == null || !book.epubFile.exists()) {
            _state.value = ReaderUiState.CouldNotOpen
            return
        }
        openEpubFile = book.epubFile
        latestPosition = book.bookmark
        if (openAt != null) applyOpenAt(openAt)
        // Jumping to the chapter playing: don't also scroll to the old bookmark first
        val startAt = if (pendingJump != null) null else book.bookmark
        try {
            withContext(Dispatchers.IO) {
                EpubFile.open(book.epubFile).use { epub ->
                    val toc = epub.tableOfContents()
                    val chapters = mutableListOf<Chapter>()
                    var shownCount = 0
                    fun show(loadingMore: Boolean) {
                        _state.value = ReaderUiState.Ready(bookId, book.title, chapters.toList(), loadingMore, toc, startAt, pendingJump)
                        shownCount = chapters.size
                    }
                    epub.chapters().forEach { chapter ->
                        chapters += chapter
                        // Show the first chapters right away; after that, update the screen every few chapters
                        if (chapters.size <= 2 || chapters.size - shownCount >= 5) show(loadingMore = true)
                    }
                    show(loadingMore = false)
                }
            }
        } catch (e: CancellationException) {
            throw e // a different book was opened, or the Reader was closed: just stop
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't read ${book.epubFile}", e)
            _state.value = ReaderUiState.CouldNotOpen
        }
    }

    companion object {
        private const val TAG = "ReaderViewModel"

        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as ReedApplication
                ReaderViewModel(app.libraryRepository, app.settingsRepository, app.appScope, app.cacheDir)
            }
        }
    }
}
