package com.trnzdeus.reed.reader

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.epub.Chapter
import com.trnzdeus.reed.epub.EpubFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface ReaderUiState {
    data object Loading : ReaderUiState
    data object CouldNotOpen : ReaderUiState
    /**
     * @param chapters the chapters read so far (more arrive while [loadingMore] is true)
     */
    data class Ready(val title: String, val chapters: List<Chapter>, val loadingMore: Boolean) : ReaderUiState
}

/**
 * Loads a book's text for the Reader. The first chapters appear as soon as they're read, and the rest follow.
 * One ViewModel is reused for whichever book is open, so only one book's text is kept in memory.
 */
class ReaderViewModel(private val repository: LibraryRepository) : ViewModel() {

    private val _state = MutableStateFlow<ReaderUiState>(ReaderUiState.Loading)
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    private var openBookId: String? = null
    private var loadJob: Job? = null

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
        _state.value = ReaderUiState.Loading
    }

    private suspend fun load(bookId: String) {
        val book = repository.bookForReading(bookId)
        if (book == null || !book.epubFile.exists()) {
            _state.value = ReaderUiState.CouldNotOpen
            return
        }
        try {
            withContext(Dispatchers.IO) {
                EpubFile.open(book.epubFile).use { epub ->
                    val chapters = mutableListOf<Chapter>()
                    var shownCount = 0
                    epub.chapters().forEach { chapter ->
                        chapters += chapter
                        // Show the first chapters right away; after that, update the screen every few chapters
                        if (chapters.size <= 2 || chapters.size - shownCount >= 5) {
                            _state.value = ReaderUiState.Ready(book.title, chapters.toList(), loadingMore = true)
                            shownCount = chapters.size
                        }
                    }
                    _state.value = ReaderUiState.Ready(book.title, chapters.toList(), loadingMore = false)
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
                ReaderViewModel(app.libraryRepository)
            }
        }
    }
}
