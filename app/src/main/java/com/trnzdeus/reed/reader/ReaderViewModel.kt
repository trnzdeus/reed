package com.trnzdeus.reed.reader

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.trnzdeus.reed.ReedApplication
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
     * @param bookmark where to open: the saved position, or null to start at the beginning
     */
    data class Ready(
        val bookId: String,
        val title: String,
        val chapters: List<Chapter>,
        val loadingMore: Boolean,
        val toc: List<TocEntry>,
        val bookmark: SentenceId?,
    ) : ReaderUiState
}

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

    /** Opens [bookId], unless it's already open (e.g. after the phone was rotated). */
    fun open(bookId: String) {
        if (bookId == openBookId) return
        openBookId = bookId
        loadJob?.cancel()
        _state.value = ReaderUiState.Loading
        loadJob = viewModelScope.launch { load(bookId) }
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

    private suspend fun load(bookId: String) {
        val book = repository.bookForReading(bookId)
        if (book == null || !book.epubFile.exists()) {
            _state.value = ReaderUiState.CouldNotOpen
            return
        }
        openEpubFile = book.epubFile
        try {
            withContext(Dispatchers.IO) {
                EpubFile.open(book.epubFile).use { epub ->
                    val toc = epub.tableOfContents()
                    val chapters = mutableListOf<Chapter>()
                    var shownCount = 0
                    fun show(loadingMore: Boolean) {
                        _state.value = ReaderUiState.Ready(bookId, book.title, chapters.toList(), loadingMore, toc, book.bookmark)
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
