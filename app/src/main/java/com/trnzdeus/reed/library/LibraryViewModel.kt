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
import com.trnzdeus.reed.data.BookKind
import com.trnzdeus.reed.data.BookPart
import com.trnzdeus.reed.data.importing.AudioChoice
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

/** Where the import is up to (Step 42: the "Add a book" panel). The screen draws a panel or a dialog for each one. */
sealed interface ImportUiState {
    data object Idle : ImportUiState
    /** The "Add a book" panel is open. [readingEpub] / [readingAudio]: a picked file is being checked (a split second). */
    data class Adding(
        val ebook: PickedEbook? = null,
        val audio: PickedAudio? = null,
        val readingEpub: Boolean = false,
        val readingAudio: Boolean = false,
        /** A comic (Step 48): always on its own, so picking it clears the other two rows, and the reverse. */
        val comic: PickedComic? = null,
        val readingComic: Boolean = false,
    ) : ImportUiState {
        /** The parts picked so far. */
        val parts: Set<BookPart> get() = BookPart.entries.filter(::has).toSet()
        fun has(part: BookPart): Boolean = when (part) {
            BookPart.TEXT -> ebook != null
            BookPart.AUDIO -> audio != null
            BookPart.PAGES -> comic != null
        }
        fun reading(part: BookPart): Boolean = when (part) {
            BookPart.TEXT -> readingEpub
            BookPart.AUDIO -> readingAudio
            BookPart.PAGES -> readingComic
        }
        /** A row dimmed because the other kind is picked (a comic is never paired; design.md "Comics"). */
        fun dimmed(part: BookPart): Boolean = if (part == BookPart.PAGES) ebook != null || audio != null else comic != null
        /** What would be added, from what's picked (null = nothing yet). */
        val kind: BookKind? get() = BookKind.of(parts)
        /** A kind Reed can add now ([ADDABLE]), with nothing still being checked. */
        val canAdd: Boolean get() = kind in ADDABLE && BookPart.entries.none(::reading)

        companion object {
            /** The kinds "Add to Library" takes (all of them: comics since Step 48). */
            val ADDABLE = setOf(BookKind.EBOOK, BookKind.AUDIOBOOK, BookKind.BOTH, BookKind.COMIC)
        }
    }
    data class Copying(
        val fileName: String,
        val fileNumber: Int,
        val fileCount: Int,
        val copiedBytes: Long,
        val totalBytes: Long?,
        /** A comic's pages are being copied (Step 48): [fileNumber] of [fileCount] are pages, [fileName] its title. */
        val pages: Boolean = false,
    ) : ImportUiState
}

/** The EPUB picked in the panel (checked and read, so it can be added). */
data class PickedEbook(val fileName: String, val title: String, val author: String)

/** The comic picked in the panel (Step 48): the row's line ("harbour.cbz", "24 pictures") and how many pages. */
data class PickedComic(val label: String, val title: String, val pages: Int)

/** What the Library needs to import comics (Step 48; the app's [com.trnzdeus.reed.data.importing.ComicImporter]). */
interface ComicImports {
    suspend fun prepare(pick: com.trnzdeus.reed.data.importing.ComicPick): com.trnzdeus.reed.data.importing.ComicPrepareResult
    fun discard(comic: com.trnzdeus.reed.data.importing.PreparedComic)
    suspend fun import(comic: com.trnzdeus.reed.data.importing.PreparedComic, onProgress: (Int, Int) -> Unit): ImportResult
}

/** The audio picked in the panel: [count] files, the first one [firstName], [totalMs] long in all (null if unknown). */
data class PickedAudio(val count: Int, val firstName: String, val totalMs: Long?)

/** Everything the Library shows, worked out in the ViewModel. */
data class LibraryUi(
    /** The Continue deck, front card first (up to 3). */
    val deck: List<LibraryBook>,
    /** Each deck book's card colour (0 oxblood, 1 tan, 2 dark). */
    val deckColors: Map<String, Int>,
    val filter: ShelfFilter,
    /** The Shelf's kind filter (Step 42); the deck isn't filtered. */
    val kindFilter: KindFilter = KindFilter.All,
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
/** [comic]: the panel says what a comic loses (its pages and place; there's no audio or sync data). */
data class RemoveAsk(val bookId: String, val title: String, val bytes: Long?, val comic: Boolean = false)

/** One-off messages shown in the snackbar. The screen turns them into words (strings.xml). */
sealed interface LibraryMessage {
    /** [kind]: both = "preparing sync", an ebook = "ready to read", an audiobook = "ready to listen". */
    data class Added(val title: String, val kind: BookKind = BookKind.BOTH) : LibraryMessage
    data object Cancelled : LibraryMessage
    data class NotAnEpub(val fileName: String) : LibraryMessage
    data class Protected(val fileName: String) : LibraryMessage
    data class AlreadyInLibrary(val title: String) : LibraryMessage
    data class UnsupportedAudio(val fileName: String) : LibraryMessage
    data class NotEnoughSpace(val neededBytes: Long, val availableBytes: Long) : LibraryMessage
    data class Failed(val fileName: String?) : LibraryMessage
    /** A comic file with no picture Reed can show (Step 48). */
    data class NoPictures(val name: String?) : LibraryMessage
    /** A comic archive Reed can't add (Step 49): locked, split, damaged, too big, not a comic, no pages. */
    data class ComicCantOpen(val problem: com.trnzdeus.reed.data.importing.ComicProblem) : LibraryMessage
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
    /** An ebook-only book's chapters and words (Step 42: its card's "CH 14 · 73%" and reading time). */
    private val textFacts: TextFactsLoader? = null,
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
    /** Comics (Step 48); null in tests without them. */
    private val comics: ComicImports? = null,
    /** W10: sync problem reports (Settings → Sync reports, the books' logging switch); null in tests without them. */
    private val syncReports: com.trnzdeus.reed.data.SyncReports? = null,
    private val reportExporter: SyncReportExporter? = null,
    /** Moves a book's page and audio together (the report's "Open the book there"). */
    private val jumpWithPage: (bookId: String, audioMs: Long?, at: com.trnzdeus.reed.epub.SentenceId?) -> Unit = { _, _, _ -> },
    private val repositoryForReports: LibraryRepository? = null,
    private val chaptersOf: suspend (bookId: String) -> List<com.trnzdeus.reed.data.BookChapter> = { emptyList() },
) : ViewModel() {

    // ---- W10: sync problem reports

    /** Every book as last described (the report's "Open the book there" finds its book here). */
    @Volatile private var allBooks: List<LibraryBook> = emptyList()

    /** Settings → Sync reports, newest first (null = reports are off). */
    val syncReportRows: StateFlow<List<SyncReportRow>?> = (syncReports?.let { reports ->
        combine(reports.reports, reports.logging) { list, logging ->
            val until = logging.associate { it.bookId to it.untilMs }
            val now = System.currentTimeMillis()
            val labels = HashMap<String, List<com.trnzdeus.reed.data.BookChapter>>()
            list.map { r ->
                val chapters = labels.getOrPut(r.bookId) { runCatching { chaptersOf(r.bookId) }.getOrDefault(emptyList()) }
                val ch = r.audioChapter?.let { i ->
                    com.trnzdeus.reed.player.PillText.number(chapters, i)?.let { "CH %02d".format(it) }
                        ?: chapters.getOrNull(i)?.let { "CH %02d".format(i + 1) }
                } ?: if (r.section >= 0) "CH %02d".format(r.section + 1) else null
                val status = com.trnzdeus.reed.data.SyncReportStatus.of(r.status)
                SyncReportRow(
                    id = r.id, bookId = r.bookId, title = r.bookTitle,
                    line = listOfNotNull(ch, ReportDates.day(r.createdAt), com.trnzdeus.reed.data.SyncReportChoice.of(r.choice).label).joinToString(" · "),
                    status = status.label, fixed = status == com.trnzdeus.reed.data.SyncReportStatus.FIXED,
                    logging = until[r.bookId]?.takeIf { it > now }?.let { "LOGGING ON · UNTIL ${ReportDates.day(it)}" },
                )
            }
        }
    } ?: kotlinx.coroutines.flow.flowOf(null)).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Books whose detailed logging is on (the Library's long-press menu). */
    private val loggingBooks: StateFlow<Map<String, Long>> = (syncReports?.logging?.map { rows -> rows.associate { it.bookId to it.untilMs } }
        ?: kotlinx.coroutines.flow.flowOf(emptyMap())).stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val _reportMessage = MutableStateFlow<Pair<String, Boolean>?>(null)
    /** The last export's or delete's line in the section (true = with Undo). */
    val reportMessage: StateFlow<Pair<String, Boolean>?> = _reportMessage.asStateFlow()
    private var deletedReport: com.trnzdeus.reed.data.db.SyncReportEntity? = null

    fun reportActions(words: ReportWords): LibrarySyncReportActions {
        val reports = syncReports ?: return LibrarySyncReportActions()
        return LibrarySyncReportActions(
            onOpen = { row, open ->
                viewModelScope.launch {
                    val r = reports.report(row.id) ?: return@launch
                    val at = r.sentenceChapter?.let { c -> r.sentence?.let { com.trnzdeus.reed.epub.SentenceId(c, it) } }
                    if (at != null) repositoryForReports?.saveReadingPosition(r.bookId, at, null)
                    jumpWithPage(r.bookId, r.audioMs, at)
                    allBooks.firstOrNull { it.id == r.bookId }?.let(open)
                }
            },
            onFixed = { row, fixed ->
                viewModelScope.launch {
                    reports.setStatus(row.id, if (fixed) com.trnzdeus.reed.data.SyncReportStatus.FIXED else com.trnzdeus.reed.data.SyncReportStatus.STILL_WRONG)
                }
            },
            onLogging = { row, on -> viewModelScope.launch { reports.setLogging(row.bookId, on, reportId = if (on) row.id else null) } },
            onDelete = { row ->
                viewModelScope.launch {
                    deletedReport = reports.delete(row.id)
                    _reportMessage.value = words.deleted to true
                }
            },
            onUndoDelete = {
                val r = deletedReport ?: return@LibrarySyncReportActions
                deletedReport = null
                _reportMessage.value = null
                viewModelScope.launch { reports.restore(r) }
            },
            onExport = {
                val exporter = reportExporter
                if (exporter != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) viewModelScope.launch {
                    val name = exporter.exportToDownloads()
                    _reportMessage.value = (if (name != null) words.exported.format(name) else words.exportFailed) to false
                } else _exportPicker.value = exporter?.fileName()
            },
            logging = { bookId ->
                val book = allBooks.firstOrNull { it.id == bookId }?.book
                if (book == null || !book.kind.hasAudio || !book.hasEbook || book.kind == BookKind.COMIC) null
                else (loggingBooks.value[bookId] ?: 0L) > System.currentTimeMillis()
            },
            setLogging = { bookId, on -> viewModelScope.launch { reports.setLogging(bookId, on) } },
        )
    }

    private val _exportPicker = MutableStateFlow<String?>(null)
    /** Android 8–9: the Save picker should open with this file name (then [onExportPicked]). */
    val exportPicker: StateFlow<String?> = _exportPicker.asStateFlow()

    fun onExportPicked(uri: android.net.Uri?, words: ReportWords) {
        _exportPicker.value = null
        val exporter = reportExporter ?: return
        if (uri == null) return
        viewModelScope.launch {
            val name = exporter.exportTo(uri)
            _reportMessage.value = (if (name != null) words.exported.format(name) else words.exportFailed) to false
        }
    }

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
    private val kindFilter = MutableStateFlow<KindFilter>(KindFilter.All)
    /** The deck's order as the user arranged it (swipes, taps); follows the library when its most recent book changes. */
    private val deckOrder = MutableStateFlow<List<String>>(emptyList())
    private var recencyFront: String? = null
    /** Each deck book keeps its card colour (0–2) while the deck is cycled. */
    private val deckColors = HashMap<String, Int>()

    /** Every book with its labels worked out, most recently added first (as the database gives them). */
    /** Bumped when an ebook's text has been read for its card, so the Library is described again (it never waits for it). */
    private val textRead = MutableStateFlow(0)

    private val described: Flow<Described> = combine(repository.books(), removal.hidden, textRead) { books, hidden, _ ->
        if (hidden.isEmpty()) books else books.filter { it.id !in hidden } // a removed book is gone at once
    }.mapLatest { books ->
        val began = System.nanoTime()
        // Audio facts (lengths, chapters) only for books that were opened or played: the others are simply "New"
        val facts = books.associate { it.id to if (it.kind.hasAudio && (it.started || it.listening != null)) factsFor(it) else null }
        fun describe(book: Book, inDeck: Boolean, text: TextFacts? = null) =
            when {
                book.kind == BookKind.COMIC -> LibraryModel.describeComic(book, inDeck)
                book.kind.hasAudio -> LibraryModel.describe(book, facts[book.id], inDeck)
                else -> LibraryModel.describeEbook(book, text, inDeck)
            }
        val all = books.map { describe(it, inDeck = false) }
        // The deck's cards also show chapter, place and time left (an ebook alone: its reading time, from its text)
        val inDeck = LibraryModel.deck(all).toSet()
        // An ebook alone: its card's chapter and reading time come from its text, read once in the background (Step 42)
        val described = all.map {
            if (it.id !in inDeck) it else describe(it.book, inDeck = true, text = if (it.book.kind.hasAudio) null else textFor(it.id))
        }
        val pills = books.filter { it.started || it.listening != null }.associate { it.id to PillText.pillBook(it, facts[it.id]) }
        val lastPlayed = books.filter { it.listening != null }.maxByOrNull { it.listenedAt ?: 0L }?.id
        android.util.Log.i("LibraryViewModel", "Library described: ${books.size} books in ${(System.nanoTime() - began) / 1_000_000} ms")
        allBooks = described
        Described(described, pills, lastPlayed)
    }.flowOn(Dispatchers.Default)

    /** What the screen shows; null = still loading (so the screen doesn't flash "Your shelf is empty"). */
    val ui: StateFlow<LibraryUi?> = combine(described, filter, kindFilter, deckOrder) { d, filter, kind, order ->
        val books = d.books
        val byId = books.associateBy { it.id }
        val base = LibraryModel.deck(books)
        val deck = arrangeDeck(base, order).mapNotNull { byId[it] }
        val shelf = LibraryModel.shelf(books, filter, kind)
        LibraryUi(
            deck = deck,
            deckColors = deck.associate { it.id to colorFor(it.id, deck) },
            filter = filter,
            kindFilter = kind,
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

    /** The Shelf's kind filter (Step 42). */
    fun onKindFilter(kind: KindFilter) {
        kindFilter.value = kind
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
        val ask = RemoveAsk(book.id, book.book.title, null, comic = book.book.kind == BookKind.COMIC)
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

    /** An ebook's text facts if they're read already; else they're read in the background and the Library updates then. */
    private fun textFor(bookId: String): TextFacts? {
        val loader = textFacts ?: return null
        loader.cached(bookId)?.let { return it }
        viewModelScope.launch { if (loader.factsFor(bookId) != null) textRead.value++ }
        return null
    }

    private val _importState = MutableStateFlow<ImportUiState>(ImportUiState.Idle)
    val importState: StateFlow<ImportUiState> = _importState.asStateFlow()

    private val _messages = Channel<LibraryMessage>(Channel.BUFFERED)
    val messages: Flow<LibraryMessage> = _messages.receiveAsFlow()

    private var preparedEpub: PreparedEpub? = null
    private var pickedAudio: AudioChoice? = null
    private var preparedComic: com.trnzdeus.reed.data.importing.PreparedComic? = null
    private var copyJob: Job? = null

    /** "+ Import": the "Add a book" panel opens, nothing picked yet (Step 42). */
    fun onImportClick() {
        if (_importState.value == ImportUiState.Idle) _importState.value = ImportUiState.Adding()
    }

    /** The EPUB picker came back. [uri] is null if the user backed out of it: the panel stays as it was. */
    fun onEpubPicked(uri: Uri?) {
        val adding = _importState.value as? ImportUiState.Adding ?: return
        if (uri == null) return
        _importState.value = adding.copy(readingEpub = true)
        viewModelScope.launch {
            val result = importer.prepareEpub(uri)
            val now = _importState.value as? ImportUiState.Adding
            if (now == null) { // the panel was closed meanwhile
                if (result is PrepareResult.Ready) importer.discard(result.epub)
                return@launch
            }
            if (result is PrepareResult.Ready) {
                preparedEpub?.let(importer::discard)
                preparedEpub = result.epub
                dropComic()
                _importState.value = now.copy(
                    readingEpub = false, ebook = PickedEbook(result.epub.fileName, result.epub.title, result.epub.author), comic = null,
                )
                return@launch
            }
            _importState.value = now.copy(readingEpub = false)
            _messages.trySend(
                when (result) {
                    is PrepareResult.NotAnEpub -> LibraryMessage.NotAnEpub(result.fileName)
                    is PrepareResult.Protected -> LibraryMessage.Protected(result.fileName)
                    is PrepareResult.AlreadyInLibrary -> LibraryMessage.AlreadyInLibrary(result.title)
                    is PrepareResult.Unreadable -> LibraryMessage.Failed(result.fileName)
                    is PrepareResult.Ready -> LibraryMessage.Failed(null) // handled above
                },
            )
        }
    }

    /** The audio picker came back with these files (empty = backed out: the panel stays as it was). */
    fun onAudioPicked(uris: List<Uri>) {
        val adding = _importState.value as? ImportUiState.Adding ?: return
        if (uris.isEmpty()) return
        _importState.value = adding.copy(readingAudio = true)
        viewModelScope.launch {
            val choice = importer.describeAudio(uris)
            val now = _importState.value as? ImportUiState.Adding ?: return@launch
            val unsupported = choice.unsupported
            if (unsupported != null) {
                _importState.value = now.copy(readingAudio = false)
                _messages.trySend(LibraryMessage.UnsupportedAudio(unsupported))
                return@launch
            }
            pickedAudio = choice
            dropComic()
            _importState.value = now.copy(
                readingAudio = false, audio = PickedAudio(choice.files.size, choice.files.first().name, choice.totalMs), comic = null,
            )
        }
    }

    /** "Remove" on the ebook row: only Reed's temporary copy goes (the file on the phone isn't touched). */
    fun onRemoveEbook() {
        val adding = _importState.value as? ImportUiState.Adding ?: return
        preparedEpub?.let(importer::discard)
        preparedEpub = null
        _importState.value = adding.copy(ebook = null)
    }

    fun onRemoveAudio() {
        val adding = _importState.value as? ImportUiState.Adding ?: return
        pickedAudio = null
        _importState.value = adding.copy(audio = null)
    }

    /**
     * The comic picker came back (Step 48): a CBZ, several pictures, or a folder (null = backed out). Picking a comic
     * clears the ebook and audiobook rows (a comic is always on its own).
     */
    fun onComicPicked(pick: com.trnzdeus.reed.data.importing.ComicPick?) {
        val adding = _importState.value as? ImportUiState.Adding ?: return
        val comics = comics ?: return
        if (pick == null || (pick is com.trnzdeus.reed.data.importing.ComicPick.Files && pick.uris.isEmpty())) return
        _importState.value = adding.copy(readingComic = true)
        viewModelScope.launch {
            val result = comics.prepare(pick)
            val now = _importState.value as? ImportUiState.Adding
            if (now == null) {
                if (result is com.trnzdeus.reed.data.importing.ComicPrepareResult.Ready) comics.discard(result.comic)
                return@launch
            }
            when (result) {
                is com.trnzdeus.reed.data.importing.ComicPrepareResult.Ready -> {
                    dropComic()
                    preparedComic = result.comic
                    preparedEpub?.let(importer::discard)
                    preparedEpub = null
                    pickedAudio = null
                    _importState.value = now.copy(
                        readingComic = false, comic = PickedComic(result.comic.label, result.comic.title, result.comic.pageCount),
                        ebook = null, audio = null,
                    )
                }
                is com.trnzdeus.reed.data.importing.ComicPrepareResult.NoPictures -> {
                    _importState.value = now.copy(readingComic = false)
                    _messages.trySend(LibraryMessage.NoPictures(result.name))
                }
                is com.trnzdeus.reed.data.importing.ComicPrepareResult.AlreadyInLibrary -> {
                    _importState.value = now.copy(readingComic = false)
                    _messages.trySend(LibraryMessage.AlreadyInLibrary(result.title))
                }
                is com.trnzdeus.reed.data.importing.ComicPrepareResult.Unreadable -> {
                    _importState.value = now.copy(readingComic = false)
                    _messages.trySend(LibraryMessage.Failed(result.name))
                }
                is com.trnzdeus.reed.data.importing.ComicPrepareResult.CantOpen -> {
                    _importState.value = now.copy(readingComic = false)
                    _messages.trySend(LibraryMessage.ComicCantOpen(result.problem))
                }
                is com.trnzdeus.reed.data.importing.ComicPrepareResult.NotEnoughSpace -> {
                    _importState.value = now.copy(readingComic = false)
                    _messages.trySend(LibraryMessage.NotEnoughSpace(result.neededBytes, result.availableBytes))
                }
            }
        }
    }

    /** "Remove" on the Comic row: only Reed's temporary copy goes. */
    fun onRemoveComic() {
        val adding = _importState.value as? ImportUiState.Adding ?: return
        dropComic()
        _importState.value = adding.copy(comic = null)
    }

    private fun dropComic() {
        preparedComic?.let { c -> comics?.discard(c) }
        preparedComic = null
    }

    /** The "Which files work" help was opened (Step 42: only behind "?"; noted as seen). */
    fun onImportHelpSeen() {
        viewModelScope.launch { runCatching { markImportHelpSeen() } }
    }

    /** The panel was closed (Back, a tap outside): nothing is added, nothing to say. */
    fun onAddClosed() {
        if (_importState.value !is ImportUiState.Adding) return
        preparedEpub?.let(importer::discard)
        dropComic()
        finishImport()
    }

    /** "Add to Library": an ebook alone, an audiobook alone (Step 42b), both, or a comic (Step 48). */
    fun onAdd() {
        val adding = _importState.value as? ImportUiState.Adding ?: return
        if (!adding.canAdd) return
        val kind = adding.kind ?: return
        if (kind == BookKind.COMIC) return addComic()
        val epub = preparedEpub
        if (kind.hasEbook && epub == null) return
        val uris = pickedAudio?.uris.orEmpty()
        preparedEpub = null // the import owns it now (it deletes the temporary copy)
        copyJob = viewModelScope.launch {
            _importState.value = ImportUiState.Copying("", 1, uris.size.coerceAtLeast(1), 0, null)
            val result = importer.import(epub, uris) { p ->
                _importState.value = ImportUiState.Copying(p.fileName, p.fileNumber, p.fileCount, p.copiedBytes, p.totalBytes)
            }
            finishImport()
            if (result is ImportResult.Success) {
                filter.value = ShelfFilter.ALL
                kindFilter.value = KindFilter.All
                _justAdded.value = result.bookId
                // Only a book with both halves has anything to prepare (syncing): one half alone schedules no work
                if (kind == BookKind.BOTH) {
                    if (!runCatching { prepare.asked() }.getOrDefault(true)) {
                        _askPrepare.value = result.bookId // the background work starts once it's answered
                    } else {
                        runCatching { prepare.setBookMode(result.bookId, prepare.current().defaultMode) }
                        prepareSync(false)
                    }
                }
            }
            _messages.send(result.toMessage(kind))
        }
    }

    private fun addComic() {
        val comic = preparedComic ?: return
        val comics = comics ?: return
        preparedComic = null // the import owns it now (it deletes the temporary copy)
        copyJob = viewModelScope.launch {
            _importState.value = ImportUiState.Copying(comic.title, 1, comic.pageCount, 0, null, pages = true)
            val result = comics.import(comic) { done, total ->
                _importState.value = ImportUiState.Copying(comic.title, done.coerceAtLeast(1), total, 0, null, pages = true)
            }
            finishImport()
            if (result is ImportResult.Success) {
                filter.value = ShelfFilter.ALL
                kindFilter.value = KindFilter.All
                _justAdded.value = result.bookId
            }
            _messages.send(result.toMessage(BookKind.COMIC))
        }
    }

    /** The book just added (its shelf tile fades and rises in once); cleared when that's done. */
    private val _justAdded = MutableStateFlow<String?>(null)
    val justAdded: StateFlow<String?> = _justAdded.asStateFlow()
    fun onJustAddedShown() {
        _justAdded.value = null
    }

    /** The user tapped "Cancel" while copying. The importer deletes the half-copied files. */
    fun onCancelCopy() {
        copyJob?.cancel()
        finishImport()
        _messages.trySend(LibraryMessage.Cancelled)
    }

    override fun onCleared() {
        // The screen is gone for good (not just rotated): don't leave a prepared EPUB behind
        if (copyJob == null) {
            preparedEpub?.let(importer::discard)
            dropComic()
        }
    }

    private fun finishImport() {
        preparedEpub = null
        pickedAudio = null
        preparedComic = null
        copyJob = null
        _importState.value = ImportUiState.Idle
    }

    private fun ImportResult.toMessage(kind: BookKind): LibraryMessage = when (this) {
        is ImportResult.Success -> LibraryMessage.Added(title, kind)
        is ImportResult.UnsupportedAudio -> LibraryMessage.UnsupportedAudio(fileName)
        is ImportResult.NotEnoughSpace -> LibraryMessage.NotEnoughSpace(neededBytes, availableBytes)
        is ImportResult.AlreadyInLibrary -> LibraryMessage.AlreadyInLibrary(title)
        is ImportResult.Failed -> LibraryMessage.Failed(fileName)
        is ImportResult.ComicCantOpen -> LibraryMessage.ComicCantOpen(problem)
    }

    companion object {
        const val SHELF_COLUMNS = 3

        /** Tells Android how to build this ViewModel (with the app's shared repository and importer). */
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as ReedApplication
                LibraryViewModel(
                    app.libraryRepository, app.bookImporter, app.audioFacts, app.textFacts,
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
                    comics = object : ComicImports {
                        override suspend fun prepare(pick: com.trnzdeus.reed.data.importing.ComicPick) = app.comicImporter.prepare(pick)
                        override fun discard(comic: com.trnzdeus.reed.data.importing.PreparedComic) = app.comicImporter.discard(comic)
                        override suspend fun import(comic: com.trnzdeus.reed.data.importing.PreparedComic, onProgress: (Int, Int) -> Unit) =
                            app.comicImporter.import(comic, onProgress)
                    },
                    syncReports = app.syncReports,
                    reportExporter = SyncReportExporter(app, app.syncReports),
                    jumpWithPage = { id, ms, at -> app.audioPlayer.jumpWithPage(id, ms, at) },
                    repositoryForReports = app.libraryRepository,
                    chaptersOf = app.chapterLoader::chapters,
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
