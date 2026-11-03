package com.trnzdeus.reed.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.data.importing.BookImporter
import com.trnzdeus.reed.data.importing.EpubCheck
import com.trnzdeus.reed.data.importing.ImportResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Where the import is up to. The screen draws a dialog (or nothing) for each one. */
sealed interface ImportUiState {
    data object Idle : ImportUiState
    /** EPUB checked; asking the user to choose the audio next. */
    data class ChooseAudio(val epubName: String) : ImportUiState
    /** The audio picker is open (no dialog on our side). */
    data object PickingAudio : ImportUiState
    data class Copying(
        val fileName: String,
        val fileNumber: Int,
        val fileCount: Int,
        val copiedBytes: Long,
        val totalBytes: Long?,
    ) : ImportUiState
}

/** One-off messages shown in the snackbar. The screen turns them into words (strings.xml). */
sealed interface LibraryMessage {
    data class Added(val title: String) : LibraryMessage
    data object Cancelled : LibraryMessage
    data class NotAnEpub(val fileName: String) : LibraryMessage
    data class UnsupportedAudio(val fileName: String) : LibraryMessage
    data class NotEnoughSpace(val neededBytes: Long, val availableBytes: Long) : LibraryMessage
    data class Failed(val fileName: String?) : LibraryMessage
}

/**
 * The Library screen's "brain". It outlives screen rotations, so an import keeps going while the phone turns.
 */
class LibraryViewModel(
    repository: LibraryRepository,
    private val importer: BookImporter,
) : ViewModel() {

    /** null = still loading (so the screen doesn't flash "No books yet"). */
    val books: StateFlow<List<Book>?> =
        repository.books().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _importState = MutableStateFlow<ImportUiState>(ImportUiState.Idle)
    val importState: StateFlow<ImportUiState> = _importState.asStateFlow()

    private val _messages = Channel<LibraryMessage>(Channel.BUFFERED)
    val messages: Flow<LibraryMessage> = _messages.receiveAsFlow()

    private var chosenEpub: Uri? = null
    private var copyJob: Job? = null

    /** Step 1 finished. [uri] is null if the user backed out of the picker: then we quietly do nothing. */
    fun onEpubPicked(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            when (val check = importer.checkEpub(uri)) {
                is EpubCheck.Ok -> {
                    chosenEpub = uri
                    _importState.value = ImportUiState.ChooseAudio(check.file.name)
                }
                is EpubCheck.NotAnEpub -> _messages.send(LibraryMessage.NotAnEpub(check.fileName))
                is EpubCheck.Unreadable -> _messages.send(LibraryMessage.Failed(check.fileName))
            }
        }
    }

    /** The user tapped "Choose audio" in our dialog; the screen opens the picker. */
    fun onChooseAudioClicked() {
        _importState.value = ImportUiState.PickingAudio
    }

    /** The user tapped "Cancel" in the "now choose the audio" dialog. */
    fun onChooseAudioCancelled() = cancelBeforeCopy()

    /** Step 2 finished. An empty list means the user backed out of the picker. */
    fun onAudioPicked(uris: List<Uri>) {
        val epub = chosenEpub
        if (uris.isEmpty() || epub == null) {
            cancelBeforeCopy()
            return
        }
        copyJob = viewModelScope.launch {
            _importState.value = ImportUiState.Copying("", 1, uris.size + 1, 0, null)
            val result = importer.import(epub, uris) { p ->
                _importState.value = ImportUiState.Copying(p.fileName, p.fileNumber, p.fileCount, p.copiedBytes, p.totalBytes)
            }
            finishImport()
            _messages.send(result.toMessage())
        }
    }

    /** The user tapped "Cancel" while copying. The importer deletes the half-copied files. */
    fun onCancelCopy() {
        copyJob?.cancel()
        finishImport()
        _messages.trySend(LibraryMessage.Cancelled)
    }

    private fun cancelBeforeCopy() {
        finishImport()
        _messages.trySend(LibraryMessage.Cancelled)
    }

    private fun finishImport() {
        chosenEpub = null
        copyJob = null
        _importState.value = ImportUiState.Idle
    }

    private fun ImportResult.toMessage(): LibraryMessage = when (this) {
        is ImportResult.Success -> LibraryMessage.Added(title)
        is ImportResult.NotAnEpub -> LibraryMessage.NotAnEpub(fileName)
        is ImportResult.UnsupportedAudio -> LibraryMessage.UnsupportedAudio(fileName)
        ImportResult.NoAudioChosen -> LibraryMessage.Cancelled
        is ImportResult.NotEnoughSpace -> LibraryMessage.NotEnoughSpace(neededBytes, availableBytes)
        is ImportResult.Failed -> LibraryMessage.Failed(fileName)
    }

    companion object {
        /** Tells Android how to build this ViewModel (with the app's shared repository and importer). */
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as ReedApplication
                LibraryViewModel(app.libraryRepository, app.bookImporter)
            }
        }
    }
}
