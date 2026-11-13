package com.trnzdeus.reed.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.audio.sync.PrepareSyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.player.PillBook
import com.trnzdeus.reed.player.PillText
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.data.PrepareMode
import com.trnzdeus.reed.data.PrepareSettings
import com.trnzdeus.reed.data.SettingsRepository
import kotlinx.coroutines.flow.flowOf
import com.trnzdeus.reed.data.importing.BookImporter
import com.trnzdeus.reed.data.importing.ImportResult
import com.trnzdeus.reed.data.importing.PrepareResult
import com.trnzdeus.reed.data.importing.PreparedEpub
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Where the import is up to. The screen draws a dialog (or nothing) for each one. */
sealed interface ImportUiState {
    data object Idle : ImportUiState
    /** Reading the chosen EPUB (usually a split second). */
    data object ReadingEpub : ImportUiState
    /**
     * EPUB read; asking the user to choose the audio next.
     * @param helpFirst the "Which files work" help opens first (the first import only)
     */
    data class ChooseAudio(val title: String, val author: String, val helpFirst: Boolean = false) : ImportUiState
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

/** Everything the Library shows, worked out in the ViewModel. */
data class LibraryUi(
    /** The Continue deck, front card first (up to 3). */
    val deck: List<LibraryBook>,
    /** Each deck book's card colour (0 oxblood, 1 tan, 2 dark). */
    val deckColors: Map<String, Int>,
    val filter: ShelfFilter,
    val counts: Map<ShelfFilter, Int>,
    /** The shelf for the chosen filter, in rows of three. */
    val shelfRows: List<List<LibraryBook>>,
    val shelfCount: Int,
    /** No books at all (not just none for this filter). */
    val isEmpty: Boolean,
    /** The player pill's numbers for each book that was opened or played (for when the player hasn't got it loaded). */
    val pillBooks: Map<String, PillBook> = emptyMap(),
    /** The book listened to most recently: the Library's pill shows it while nothing is loaded. */
    val lastPlayedId: String? = null,
)

/** Every book described, plus the pill's numbers. */
private class Described(val books: List<LibraryBook>, val pills: Map<String, PillBook>, val lastPlayedId: String?)

/** "Remove <title>?" is being asked; [bytes] = the space Reed's copies take (null while it's being added up). */
data class RemoveAsk(val bookId: String, val title: String, val bytes: Long?)

/** One-off messages shown in the snackbar. The screen turns them into words (strings.xml). */
sealed interface LibraryMessage {
    data class Added(val title: String) : LibraryMessage
    data object Cancelled : LibraryMessage
    data class NotAnEpub(val fileName: String) : LibraryMessage
    data class Protected(val fileName: String) : LibraryMessage
    data class AlreadyInLibrary(val title: String) : LibraryMessage
    data class UnsupportedAudio(val fileName: String) : LibraryMessage
    data class NotEnoughSpace(val neededBytes: Long, val availableBytes: Long) : LibraryMessage
    data class Failed(val fileName: String?) : LibraryMessage
}

/**
 * The Library screen's "brain". It outlives screen rotations, so an import keeps going while the phone turns.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(
    repository: LibraryRepository,
    private val importer: BookImporter,
    /** A book's audio lengths, chapters and bookmark place (shared with the player pill). */
    private val audioFacts: AudioFactsLoader,
    /** Remove with Undo (app-wide); books it hides aren't shown. */
    private val removal: BookRemoval,
    /** The space Reed's copies of a book take, in bytes. */
    private val sizeOf: suspend (bookId: String) -> Long,
    /** Stops the player if it has this book (called when a book is removed). */
    private val unloadFromPlayer: (bookId: String) -> Unit,
    /** Has the "Which files work" import help been shown yet? It opens by itself the first time only. */
    private val importHelpSeen: suspend () -> Boolean = { true },
    private val markImportHelpSeen: suspend () -> Unit = {},
    /** Start (or, [replace] = the battery switches changed, restart) preparing chapters in the background (Step 30). */
    private val prepareSync: (replace: Boolean) -> Unit = {},
    /** How books are prepared (Step 31): the default mode and the battery switches, and the ask-once question. */
    private val prepare: PrepareChoices = PrepareChoices.None,
    /** The earphone profiles (Step 36), for Settings → Earphones; null in tests without them. */
    private val timingStore: com.trnzdeus.reed.data.TimingStore? = null,
    /** The audio output now (Step 37: which Bluetooth row can check its timing); null in tests. */
    private val output: kotlinx.coroutines.flow.Flow<com.trnzdeus.reed.audio.AudioOutput>? = null,
    /** Opens "Match the pulse" (Step 37). */
    private val openPulseCheck: () -> Unit = {},
) : ViewModel() {

    /** Settings → Earphones: speaker and wired always, then the other profiles, most recently used first. */
    val earphones: StateFlow<List<EarphoneRow>> = run {
        val profiles = timingStore?.profiles() ?: kotlinx.coroutines.flow.flowOf(emptyList())
        val current = output?.let { com.trnzdeus.reed.book.timingViews(it, profiles).map { v -> v.key } } ?: kotlinx.coroutines.flow.flowOf(null)
        kotlinx.coroutines.flow.combine(profiles, current) { p, key -> earphoneRows(p, key) }
    }.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), earphoneRows(emptyList()))

    /** "Check timing…" on the connected Bluetooth row. */
    fun checkTiming() = openPulseCheck()

    /** × on a profile: forgotten, so that output starts from 0 next time (speaker and wired can't be removed). */
    fun removeEarphones(key: String) {
        val store = timingStore ?: return
        viewModelScope.launch { store.remove(key) }
    }

    /** The "How should Reed prepare your books?" panel, for the book just imported (null = not showing). */
    private val _askPrepare = MutableStateFlow<String?>(null)
    val askPrepare: StateFlow<String?> = _askPrepare.asStateFlow()

    /** The preparing settings (for the Settings panel and the ask-once panel). */
    val preparing: StateFlow<PrepareSettings> = prepare.settings()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PrepareSettings())

    /** The ask-once panel was closed (Done, Back or outside): save the choice; it's the new book's mode too. */
    fun onPrepareAnswered(choice: PrepareSettings) {
        val bookId = _askPrepare.value ?: return
        _askPrepare.value = null
        viewModelScope.launch {
            prepare.save(choice)
            prepare.markAsked()
            prepare.setBookMode(bookId, choice.defaultMode)
            prepareSync(true) // the battery switches may have changed
        }
    }

    /** A change in the Settings panel. Changed battery switches restart the background work with the new conditions. */
    fun onPreparingChanged(new: PrepareSettings) {
        val old = preparing.value
        viewModelScope.launch {
            prepare.save(new)
            if (new.onlyWhileCharging != old.onlyWhileCharging || new.pauseBelow20 != old.pauseBelow20) prepareSync(true)
        }
    }

    private val filter = MutableStateFlow(ShelfFilter.ALL)
    /** The deck's order as the user arranged it (swipes, taps); follows the library when its most recent book changes. */
    private val deckOrder = MutableStateFlow<List<String>>(emptyList())
    private var recencyFront: String? = null
    /** Each deck book keeps its card colour (0–2) while the deck is cycled. */
    private val deckColors = HashMap<String, Int>()

    /** Every book with its labels worked out, most recently added first (as the database gives them). */
    private val described: Flow<Described> = combine(repository.books(), removal.hidden) { books, hidden ->
        if (hidden.isEmpty()) books else books.filter { it.id !in hidden } // a removed book is gone at once
    }.mapLatest { books ->
        // Audio facts (lengths, chapters) only for books that were opened or played: the others are simply "New"
        val facts = books.associate { it.id to if (it.started || it.listening != null) factsFor(it) else null }
        val all = books.map { LibraryModel.describe(it, facts[it.id], inDeck = false) }
        // The deck's cards also show chapter, place and time left
        val inDeck = LibraryModel.deck(all).toSet()
        val described = all.map { if (it.id in inDeck) LibraryModel.describe(it.book, facts[it.id], inDeck = true) else it }
        val pills = books.filter { it.started || it.listening != null }.associate { it.id to PillText.pillBook(it, facts[it.id]) }
        val lastPlayed = books.filter { it.listening != null }.maxByOrNull { it.listenedAt ?: 0L }?.id
        Described(described, pills, lastPlayed)
    }.flowOn(Dispatchers.Default)

    /** What the screen shows; null = still loading (so the screen doesn't flash "Your shelf is empty"). */
    val ui: StateFlow<LibraryUi?> = combine(described, filter, deckOrder) { d, filter, order ->
        val books = d.books
        val byId = books.associateBy { it.id }
        val base = LibraryModel.deck(books)
        val deck = arrangeDeck(base, order).mapNotNull { byId[it] }
        val shelf = books.filter { LibraryModel.matches(it, filter) }
        LibraryUi(
            deck = deck,
            deckColors = deck.associate { it.id to colorFor(it.id, deck) },
            filter = filter,
            counts = LibraryModel.counts(books),
            shelfRows = shelf.chunked(SHELF_COLUMNS),
            shelfCount = shelf.size,
            isEmpty = books.isEmpty(),
            pillBooks = d.pills,
            lastPlayedId = d.lastPlayedId,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun onFilter(filter: ShelfFilter) {
        this.filter.value = filter
    }

    /** The front card was swiped away: it goes to the back. */
    fun onDeckSwiped() {
        deckOrder.value = LibraryModel.cycle(currentDeck())
    }

    /** A peeking card was tapped: it comes to the front. */
    fun onDeckCardTapped(bookId: String) {
        deckOrder.value = LibraryModel.bringForward(currentDeck(), bookId)
    }

    // ---- Removing a book: ask (with its size) → hidden with "Removed · Undo" → deleted once the Undo time is up

    private val _removeAsk = MutableStateFlow<RemoveAsk?>(null)
    val removeAsk: StateFlow<RemoveAsk?> = _removeAsk.asStateFlow()

    /** The book waiting to be removed, while Undo is offered. */
    val pendingRemoval: StateFlow<BookRemoval.Pending?> = removal.pending

    /** "Remove" was chosen in a book's menu: ask first. */
    fun onRemoveAsked(book: LibraryBook) {
        val ask = RemoveAsk(book.id, book.book.title, null)
        _removeAsk.value = ask
        viewModelScope.launch {
            val bytes = sizeOf(book.id)
            if (_removeAsk.value == ask) _removeAsk.value = ask.copy(bytes = bytes)
        }
    }

    fun onRemoveCancelled() {
        _removeAsk.value = null
    }

    fun onRemoveConfirmed() {
        val ask = _removeAsk.value ?: return
        _removeAsk.value = null
        unloadFromPlayer(ask.bookId) // if it's playing: stop, and its pill goes
        removal.request(ask.bookId, ask.title)
    }

    fun onUndoRemove() = removal.undo()

    private fun currentDeck(): List<String> = ui.value?.deck?.map { it.id } ?: deckOrder.value

    /** The user's order, kept across updates; reset when another book becomes the most recently used. */
    private fun arrangeDeck(base: List<String>, order: List<String>): List<String> {
        val front = base.firstOrNull()
        if (front != recencyFront) {
            recencyFront = front
            return base.also { deckOrder.value = it }
        }
        return LibraryModel.keepOrder(order, base)
    }

    private fun colorFor(id: String, deck: List<LibraryBook>): Int = deckColors.getOrPut(id) {
        val taken = deck.mapNotNull { deckColors[it.id] }.toSet()
        (0 until LibraryModel.DECK_SIZE).firstOrNull { it !in taken } ?: 0
    }

    private suspend fun factsFor(book: Book): AudioFacts? = audioFacts.factsFor(book)

    private val _importState = MutableStateFlow<ImportUiState>(ImportUiState.Idle)
    val importState: StateFlow<ImportUiState> = _importState.asStateFlow()

    private val _messages = Channel<LibraryMessage>(Channel.BUFFERED)
    val messages: Flow<LibraryMessage> = _messages.receiveAsFlow()

    private var preparedEpub: PreparedEpub? = null
    private var copyJob: Job? = null

    /** Step 1 finished. [uri] is null if the user backed out of the picker: then we quietly do nothing. */
    fun onEpubPicked(uri: Uri?) {
        if (uri == null) return
        _importState.value = ImportUiState.ReadingEpub
        viewModelScope.launch {
            when (val result = importer.prepareEpub(uri)) {
                is PrepareResult.Ready -> {
                    preparedEpub = result.epub
                    val helpFirst = !runCatching { importHelpSeen() }.getOrDefault(true)
                    _importState.value = ImportUiState.ChooseAudio(result.epub.title, result.epub.author, helpFirst)
                }
                is PrepareResult.NotAnEpub -> fail(LibraryMessage.NotAnEpub(result.fileName))
                is PrepareResult.Protected -> fail(LibraryMessage.Protected(result.fileName))
                is PrepareResult.AlreadyInLibrary -> fail(LibraryMessage.AlreadyInLibrary(result.title))
                is PrepareResult.Unreadable -> fail(LibraryMessage.Failed(result.fileName))
            }
        }
    }

    /** The user tapped "Choose audio" in our dialog; the screen opens the picker. */
    fun onChooseAudioClicked() {
        _importState.value = ImportUiState.PickingAudio
    }

    /** The import help was read ("Got it"): it won't open by itself again. */
    fun onImportHelpSeen() {
        val state = _importState.value
        if (state is ImportUiState.ChooseAudio && state.helpFirst) _importState.value = state.copy(helpFirst = false)
        viewModelScope.launch { runCatching { markImportHelpSeen() } }
    }

    /** The user tapped "Cancel" in the "now choose the audio" dialog. */
    fun onChooseAudioCancelled() = cancelBeforeCopy()

    /** Step 2 finished. An empty list means the user backed out of the picker. */
    fun onAudioPicked(uris: List<Uri>) {
        val epub = preparedEpub
        if (uris.isEmpty() || epub == null) {
            cancelBeforeCopy()
            return
        }
        copyJob = viewModelScope.launch {
            _importState.value = ImportUiState.Copying("", 1, uris.size, 0, null)
            val result = importer.import(epub, uris) { p ->
                _importState.value = ImportUiState.Copying(p.fileName, p.fileNumber, p.fileCount, p.copiedBytes, p.totalBytes)
            }
            finishImport()
            if (result is ImportResult.Success) {
                if (!runCatching { prepare.asked() }.getOrDefault(true)) {
                    _askPrepare.value = result.bookId // the background work starts once it's answered
                } else {
                    runCatching { prepare.setBookMode(result.bookId, prepare.current().defaultMode) }
                    prepareSync(false)
                }
            }
            _messages.send(result.toMessage())
        }
    }

    /** The user tapped "Cancel" while copying. The importer deletes the half-copied files. */
    fun onCancelCopy() {
        copyJob?.cancel()
        finishImport()
        _messages.trySend(LibraryMessage.Cancelled)
    }

    override fun onCleared() {
        // The screen is gone for good (not just rotated): don't leave a prepared EPUB behind
        if (copyJob == null) preparedEpub?.let(importer::discard)
    }

    private fun fail(message: LibraryMessage) {
        finishImport()
        _messages.trySend(message)
    }

    private fun cancelBeforeCopy() {
        preparedEpub?.let(importer::discard)
        finishImport()
        _messages.trySend(LibraryMessage.Cancelled)
    }

    private fun finishImport() {
        preparedEpub = null
        copyJob = null
        _importState.value = ImportUiState.Idle
    }

    private fun ImportResult.toMessage(): LibraryMessage = when (this) {
        is ImportResult.Success -> LibraryMessage.Added(title)
        is ImportResult.UnsupportedAudio -> LibraryMessage.UnsupportedAudio(fileName)
        ImportResult.NoAudioChosen -> LibraryMessage.Cancelled
        is ImportResult.NotEnoughSpace -> LibraryMessage.NotEnoughSpace(neededBytes, availableBytes)
        is ImportResult.AlreadyInLibrary -> LibraryMessage.AlreadyInLibrary(title)
        is ImportResult.Failed -> LibraryMessage.Failed(fileName)
    }

    companion object {
        const val SHELF_COLUMNS = 3

        /** Tells Android how to build this ViewModel (with the app's shared repository and importer). */
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as ReedApplication
                LibraryViewModel(
                    app.libraryRepository, app.bookImporter, app.audioFacts,
                    removal = app.bookRemoval,
                    sizeOf = app.bookStorage::sizeOf,
                    unloadFromPlayer = { app.audioPlayer.unload(it) },
                    importHelpSeen = app.settingsRepository::importHelpSeen,
                    markImportHelpSeen = app.settingsRepository::markImportHelpSeen,
                    prepareSync = { replace -> PrepareSyncWorker.schedule(app, replace) },
                    prepare = PrepareChoices.of(app.settingsRepository, app.libraryRepository),
                    timingStore = app.timingStore,
                    output = app.audioOutput.output,
                    openPulseCheck = { app.pulseCheck.value = true },
                )
            }
        }
    }
}

/** The preparing settings and the ask-once question, as the Library needs them (Step 31). */
interface PrepareChoices {
    fun settings(): Flow<PrepareSettings>
    suspend fun current(): PrepareSettings
    suspend fun save(settings: PrepareSettings)
    suspend fun asked(): Boolean
    suspend fun markAsked()
    suspend fun setBookMode(bookId: String, mode: PrepareMode)

    /** Nothing to ask (as if answered with the defaults). */
    object None : PrepareChoices {
        override fun settings(): Flow<PrepareSettings> = flowOf(PrepareSettings())
        override suspend fun current() = PrepareSettings()
        override suspend fun save(settings: PrepareSettings) {}
        override suspend fun asked() = true
        override suspend fun markAsked() {}
        override suspend fun setBookMode(bookId: String, mode: PrepareMode) {}
    }

    companion object {
        fun of(repo: SettingsRepository, library: LibraryRepository) = object : PrepareChoices {
            override fun settings() = repo.preparing()
            override suspend fun current() = repo.preparingNow()
            override suspend fun save(settings: PrepareSettings) = repo.savePreparing(settings)
            override suspend fun asked() = repo.prepareAsked()
            override suspend fun markAsked() = repo.markPrepareAsked()
            override suspend fun setBookMode(bookId: String, mode: PrepareMode) = library.setPrepareMode(bookId, mode)
        }
    }
}
