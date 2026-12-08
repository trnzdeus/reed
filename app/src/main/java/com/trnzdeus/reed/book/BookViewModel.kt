package com.trnzdeus.reed.book

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.audio.ChapterSync
import com.trnzdeus.reed.audio.sync.BookPreparing
import com.trnzdeus.reed.audio.sync.PrepareSyncWorker
import com.trnzdeus.reed.audio.sync.Readiness
import com.trnzdeus.reed.data.PrepareMode
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import com.trnzdeus.reed.data.Bookmark
import com.trnzdeus.reed.data.BookmarkEvent
import com.trnzdeus.reed.data.BookmarkStore
import com.trnzdeus.reed.data.AudioBookmark
import com.trnzdeus.reed.data.AudioBookmarkEvent
import com.trnzdeus.reed.data.AudioBookmarkStore
import com.trnzdeus.reed.data.BookKind
import com.trnzdeus.reed.data.Highlight
import com.trnzdeus.reed.data.HighlightStore
import com.trnzdeus.reed.data.Dictionary
import com.trnzdeus.reed.data.DictionaryEntry
import com.trnzdeus.reed.data.Mention
import com.trnzdeus.reed.data.WordIndex
import com.trnzdeus.reed.audio.NarratorSentence
import com.trnzdeus.reed.audio.AudioOutput
import kotlinx.coroutines.flow.distinctUntilChanged
import com.trnzdeus.reed.data.TimingStore
import com.trnzdeus.reed.audio.sync.SyncTimeline
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.importing.ImportResult
import com.trnzdeus.reed.data.importing.PrepareResult
import com.trnzdeus.reed.data.importing.PreparedEpub
import com.trnzdeus.reed.data.importing.TitleMatch
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.data.ReaderSettings
import com.trnzdeus.reed.data.SettingsRepository
import com.trnzdeus.reed.data.SyncStore
import com.trnzdeus.reed.epub.Block
import com.trnzdeus.reed.epub.Chapter
import com.trnzdeus.reed.sync.align.MapPronunciations
import com.trnzdeus.reed.sync.align.SpokenLength
import com.trnzdeus.reed.epub.EpubFile
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.epub.TocEntry
import com.trnzdeus.reed.library.AudioFactsLoader
import com.trnzdeus.reed.player.PillBook
import com.trnzdeus.reed.player.PillText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

sealed interface BookUiState {
    data object Loading : BookUiState
    data object CouldNotOpen : BookUiState

    /**
     * @param bookId which book this is (positions are saved for it)
     * @param book the book's details (cover, author) for the cover page
     * @param chapters the chapters read so far (more arrive while [loadingMore] is true)
     * @param toc the book's own table of contents (empty if it has none)
     * @param bookmark where to open: the saved position, or null for a new book (then it opens at the cover)
     */
    data class Ready(
        val bookId: String,
        val book: Book,
        val chapters: List<Chapter>,
        val loadingMore: Boolean,
        val toc: List<TocEntry>,
        val bookmark: SentenceId?,
    ) : BookUiState

    /** Step 42b: an audiobook alone, shown as the listening view (cover, title, player); nothing to read or decode. */
    data class Listening(val bookId: String, val book: Book) : BookUiState

    /** Step 48: a comic, shown in the page reader. */
    data class Comic(val bookId: String, val book: Book, val comic: com.trnzdeus.reed.data.ReadableComic) : BookUiState
}

/** A highlight as the Book screen shows it: the saved highlight, with its first sentence's chapter number and audio time. */
data class HighlightInfo(val highlight: Highlight, val chapterNumber: Int?, val startMs: Long?, val partName: String? = null)

/** A bookmark as the Book screen shows it: its sentence, when it was made, its chapter number and audio time if known. */
data class BookmarkInfo(val id: SentenceId, val createdAt: Long, val chapterNumber: Int?, val startMs: Long?, val partName: String? = null)

/** The sync map of the audio chapter playing, for highlighting and following ([timeline] empty while it isn't synced). */
class ChapterMap(
    val bookId: String,
    val audioChapter: Int,
    val timeline: SyncTimeline,
    /** W8: the chapter's pictures with read lines, by (EPUB file, picture index in the file): their timed lines. */
    val pictures: Map<Pair<Int, Int>, List<PictureMoment.Line>> = emptyMap(),
)

/**
 * The Book screen's "brain" (reading and listening on one screen): loads a book's text (the first chapters appear as
 * soon as they're read), saves the one shared bookmark, copies pictures out of the EPUB, loads the sync map of the audio
 * chapter playing, and works out the player pill's numbers for this book. One ViewModel is reused for whichever book is
 * open, so only one book's text is in memory.
 *
 * @param appScope for saving: an app-wide scope, so a save started while leaving still finishes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BookViewModel(
    private val repository: LibraryRepository,
    private val settingsRepository: SettingsRepository,
    private val syncStore: SyncStore,
    private val audioFacts: AudioFactsLoader,
    /** The audio's chapters (for the Chapters panel, also while the book isn't playing). */
    private val loadChapters: suspend (bookId: String) -> List<BookChapter>,
    private val appScope: CoroutineScope,
    private val cacheDir: File,
    /** The audio chapter you're reading (opened, or jumped to): prepare it first (Step 30). */
    private val prepareSync: (bookId: String, audioChapter: Int?) -> Unit = { _, _ -> },
    /** The Chapters panel's preparing (Step 31); null in tests without it. */
    private val preparing: BookPreparing? = null,
    /** Bookmarks (Step 32); null in tests without them. */
    private val bookmarkStore: BookmarkStore? = null,
    /** Highlights and notes (Step 33); null in tests without them. */
    private val highlightStore: HighlightStore? = null,
    /** The built-in dictionary and the word index (Step 34); null in tests without them. */
    private val dictionary: Dictionary? = null,
    private val wordIndex: WordIndex? = null,
    /** The earphone profiles (Step 36) and the audio output now; null in tests without them. */
    private val timingStore: TimingStore? = null,
    private val output: StateFlow<AudioOutput>? = null,
    /** Goes up when chapter times change (Step 39); null in tests without it. */
    private val chaptersVersion: StateFlow<Long>? = null,
    /** "Narrator is here" (Step 38); null in tests without it. */
    private val narratorHere: com.trnzdeus.reed.audio.sync.NarratorHere? = null,
    /** Bookmarks at an audio time (Step 42b, an audiobook alone); null in tests without them. */
    private val audioBookmarkStore: AudioBookmarkStore? = null,
    /** Adding the missing half (Step 43); null in tests without it. */
    private val joiner: Joiner? = null,
    /** Step 43: look for audio bookmarks that can become sentence bookmarks (a book was opened). */
    private val convertAudioBookmarks: (bookId: String) -> Unit = {},
    /** Step 43: (re)starts the background preparing ([replace]: with new battery conditions). */
    private val schedulePreparing: (replace: Boolean) -> Unit = {},
    /** A comic's page bookmarks (Step 48b); null in tests without them. */
    private val comicBookmarkStore: com.trnzdeus.reed.data.ComicBookmarkStore? = null,
    /** W8: the pictures' read lines (Step 52); null in tests without them. */
    private val pictureDao: com.trnzdeus.reed.data.db.PictureDao? = null,
    /** W10: sync problem reports and "Try a fix"; null in tests without them. */
    private val syncReports: com.trnzdeus.reed.data.SyncReports? = null,
    private val syncFixer: com.trnzdeus.reed.audio.sync.SyncFixer? = null,
    private val sectionsOf: suspend (bookId: String) -> List<com.trnzdeus.reed.audio.BookSections.Section>? = { null },
) : ViewModel() {

    // ---- W10: sync problem reports

    /** The Book screen's hooks for reports, or null when they're off (tests). */
    fun syncReportHooks(bookId: String): SyncReportHooks? {
        val reports = syncReports ?: return null
        val fixer = syncFixer ?: return null
        return SyncReportHooks(
            progress = fixer.progress,
            done = fixer.done,
            consumeDone = fixer::consumeDone,
            submit = { audioChapter, choice, note, audioMs, at ->
                appScope.launch {
                    val book = repository.bookForListening(bookId)
                    val chapters = runCatching { loadChapters(bookId) }.getOrDefault(emptyList())
                    val text = chapters.getOrNull(audioChapter)?.text
                    val section = text?.let { t -> sectionsOf(bookId)?.indexOfFirst { it.range == t }?.takeIf { it >= 0 } } ?: -1
                    val now = System.currentTimeMillis()
                    val id = reports.create(
                        com.trnzdeus.reed.data.db.SyncReportEntity(
                            bookId = bookId, bookTitle = book?.title.orEmpty(), section = section, audioChapter = audioChapter,
                            audioMs = audioMs, sentenceChapter = at?.chapter, sentence = at?.sentence, createdAt = now, updatedAt = now,
                            choice = choice.code, note = note, tried = "", repairedFrom = null, repairedTo = null, startsMoved = null,
                            outcome = null, status = com.trnzdeus.reed.data.SyncReportStatus.TRYING.code,
                        ),
                    )
                    reports.record(bookId, com.trnzdeus.reed.data.SyncLogEvent.of(
                        com.trnzdeus.reed.data.SyncLogKind.FIX, "report" to id, "audio_ch" to audioChapter, "section" to section,
                        "choice" to choice.ordinal, "audio_ms" to audioMs, "at_ch" to at?.chapter, "at_s" to at?.sentence,
                    ))
                    fixer.start(id, bookId, audioChapter, choice)
                }
            },
            stillWrong = { id, tapped -> appScope.launch { fixer.stillWrong(id, tapped) } },
            tapped = { id ->
                appScope.launch {
                    reports.report(id)?.let { r ->
                        val tried = (r.tried.split(',').filter(String::isNotEmpty) + com.trnzdeus.reed.data.SyncFixStep.TAP.code).distinct().joinToString(",")
                        reports.update(r.copy(tried = tried))
                    }
                }
            },
        )
    }

    // ---- Step 43: adding the missing half

    private val _join = MutableStateFlow<JoinUi?>(null)
    /** The confirm panel ("Add the audiobook" / "Add the ebook"), or null when it's closed. */
    val join: StateFlow<JoinUi?> = _join.asStateFlow()

    private val _joinEvents = kotlinx.coroutines.flow.MutableSharedFlow<JoinEvent>(extraBufferCapacity = 4)
    val joinEvents: Flow<JoinEvent> = _joinEvents

    private val _askPrepare = MutableStateFlow<String?>(null)
    /** Step 43: the book that just gained its audio, while the one-time preparing question is asked (else null). */
    val askPrepare: StateFlow<String?> = _askPrepare.asStateFlow()

    private var joinEpub: PreparedEpub? = null
    private var joinUris: List<android.net.Uri> = emptyList()
    private var joinJob: Job? = null

    private fun openBook(bookId: String): Book? = when (val s = state.value) {
        is BookUiState.Ready -> s.book.takeIf { s.bookId == bookId }
        is BookUiState.Listening -> s.book.takeIf { s.bookId == bookId }
        else -> null
    }

    /** An EPUB was picked to join the audiobook [bookId]: checked (and copied aside), then the confirm panel opens. */
    fun onJoinEbookPicked(bookId: String, uri: android.net.Uri) {
        val joiner = joiner ?: return
        viewModelScope.launch {
            val book = openBook(bookId) ?: return@launch
            when (val r = joiner.prepareEbook(uri)) {
                is PrepareResult.Ready -> {
                    joinEpub?.let(joiner::discard)
                    joinEpub = r.epub
                    val mismatch = r.epub.title.takeIf { TitleMatch.clearlyDifferent(book.title, it) }
                    _join.value = JoinUi(bookId, JoinHalf.EBOOK, r.epub.fileName, mismatchTitle = mismatch)
                }
                is PrepareResult.NotAnEpub -> _joinEvents.tryEmit(JoinEvent.NotAnEpub(r.fileName))
                is PrepareResult.Protected -> _joinEvents.tryEmit(JoinEvent.Protected(r.fileName))
                is PrepareResult.AlreadyInLibrary -> _joinEvents.tryEmit(JoinEvent.AlreadyInLibrary(r.title))
                is PrepareResult.Unreadable -> _joinEvents.tryEmit(JoinEvent.Failed(r.fileName))
            }
        }
    }

    /** Audio files were picked to join the ebook [bookId]: described (nothing copied yet), then the confirm panel opens. */
    fun onJoinAudioPicked(bookId: String, uris: List<android.net.Uri>) {
        val joiner = joiner ?: return
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val book = openBook(bookId) ?: return@launch
            val audio = joiner.prepareAudio(uris)
            audio.choice.unsupported?.let { _joinEvents.tryEmit(JoinEvent.UnsupportedAudio(it)); return@launch }
            joinUris = uris
            val mismatch = audio.tagTitle?.takeIf { TitleMatch.clearlyDifferent(book.title, it) }
            _join.value = JoinUi(bookId, JoinHalf.AUDIOBOOK, audio.choice.files.first().name, uris.size, audio.choice.totalMs, mismatch)
        }
    }

    /** Cancel (or Back) on the confirm panel; also stops a copy under way (its files are deleted, nothing changes). */
    fun cancelJoin() {
        joinJob?.cancel()
        joinJob = null
        joinEpub?.let { joiner?.discard(it) }
        joinEpub = null
        joinUris = emptyList()
        _join.value = null
    }

    /** Join: copies the half in, saves the join in one transaction, then the open book becomes a book with both halves. */
    fun confirmJoin() {
        val joiner = joiner ?: return
        val ui = _join.value ?: return
        if (ui.copying != null) return
        _join.value = ui.copy(copying = 0f)
        joinJob = viewModelScope.launch {
            val result = when (ui.adding) {
                JoinHalf.EBOOK -> {
                    val epub = joinEpub ?: return@launch
                    joinEpub = null // the join owns its copy now
                    joiner.joinEbook(ui.bookId, epub)
                }
                JoinHalf.AUDIOBOOK -> joiner.joinAudio(ui.bookId, joinUris) { p ->
                    val total = p.totalBytes?.takeIf { it > 0 }
                    val inFile = if (total == null) 0f else (p.copiedBytes.toFloat() / total).coerceIn(0f, 1f)
                    _join.value = _join.value?.copy(copying = ((p.fileNumber - 1) + inFile) / p.fileCount)
                }
            }
            joinUris = emptyList()
            _join.value = null
            when (result) {
                is ImportResult.Success -> {
                    joiner.afterJoin(ui.bookId)
                    if (joiner.mustAskPrepare()) _askPrepare.value = ui.bookId
                    reload(ui.bookId) // (an audiobook gaining its text is still the listening view when the event arrives)
                    _joinEvents.tryEmit(JoinEvent.Joined(ui.bookId, ui.adding))
                    syncFirst(ui.bookId, ui.adding)
                }
                is ImportResult.UnsupportedAudio -> _joinEvents.tryEmit(JoinEvent.UnsupportedAudio(result.fileName))
                is ImportResult.NotEnoughSpace -> _joinEvents.tryEmit(JoinEvent.NotEnoughSpace)
                is ImportResult.AlreadyInLibrary -> _joinEvents.tryEmit(JoinEvent.AlreadyInLibrary(result.title))
                is ImportResult.Failed -> _joinEvents.tryEmit(JoinEvent.Failed(result.fileName))
                is ImportResult.ComicCantOpen -> _joinEvents.tryEmit(JoinEvent.Failed(null)) // comics are never joined
            }
        }
    }

    /** The preparing settings now (the ask-once panel starts from them). */
    val preparingSettings: StateFlow<com.trnzdeus.reed.data.PrepareSettings> = settingsRepository.preparing()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), com.trnzdeus.reed.data.PrepareSettings())

    /** The ask-once preparing question after a join was answered (Done, Back or outside): saved; it's this book's mode too. */
    fun onPrepareAnswered(choice: com.trnzdeus.reed.data.PrepareSettings) {
        val bookId = _askPrepare.value ?: return
        _askPrepare.value = null
        appScope.launch {
            settingsRepository.savePreparing(choice)
            settingsRepository.markPrepareAsked()
            repository.setPrepareMode(bookId, choice.defaultMode)
            schedulePreparing(true) // the battery switches may have changed
        }
    }

    private val _firstSync = MutableStateFlow<Pair<String, Int>?>(null)
    /** Step 43: the book that just gained its other half and its audio chapter synced first, until it's ready (the pill: "SYNCING…"). */
    val firstSync: StateFlow<Pair<String, Int>?> = _firstSync.asStateFlow()
    private var firstSyncJob: Job? = null

    /**
     * Step 43: after a join, the chapter you're in is synced first: the reading place's chapter (an ebook that gained its
     * audio), or the chapter at the listening place (an audiobook that gained its text). When it's ready: the "Synced"
     * toast, and for an audiobook, the page glides to the sentence spoken at the saved time (and that's the new place).
     */
    private fun syncFirst(bookId: String, adding: JoinHalf) {
        firstSyncJob?.cancel()
        firstSyncJob = viewModelScope.launch {
            val started = android.os.SystemClock.elapsedRealtime()
            val chapters = runCatching { loadChapters(bookId) }.getOrDefault(emptyList()).ifEmpty { return@launch }
            val chapter = when (adding) {
                JoinHalf.AUDIOBOOK -> repository.bookForReading(bookId)?.bookmark?.let { ChapterSync.audioChapterFor(chapters, it) }
                    ?: chapters.indexOfFirst { it.epubChapter != null }.takeIf { it >= 0 }
                JoinHalf.EBOOK -> repository.bookForListening(bookId)?.let(::listeningMs)?.let { com.trnzdeus.reed.audio.BookChapters.indexAt(chapters, it) }
            } ?: chapters.indexOfFirst { it.epubChapter != null }.takeIf { it >= 0 } // never read or listened to: the first chapter
                ?: return@launch
            _firstSync.value = bookId to chapter
            prepareSync(bookId, chapter)
            Log.i(TAG, "Joined: chapters found in ${android.os.SystemClock.elapsedRealtime() - started} ms; audio chapter $chapter is synced first")
            try {
                val readinessNow = preparing?.readiness(bookId) ?: return@launch
                readinessNow.first { chapter in it.ready }
                Log.i(TAG, "Joined: audio chapter $chapter ready ${android.os.SystemClock.elapsedRealtime() - started} ms after the join")
                _joinEvents.tryEmit(JoinEvent.FirstChapterReady(bookId, PillText.number(chapters, chapter)))
                if (adding == JoinHalf.EBOOK) exactListeningSentence(bookId)?.let { sentence ->
                    savePosition(bookId, sentence, null)
                    _joinEvents.tryEmit(JoinEvent.GlideTo(bookId, sentence))
                }
            } finally {
                if (_firstSync.value == bookId to chapter) _firstSync.value = null
            }
        }
    }

    /**
     * The open book changed underneath (it gained its other half): read it again without closing the screen. An ebook that
     * gained its audio keeps its text (only the book's details change), so the page stays exactly where it is.
     */
    private suspend fun reload(bookId: String) {
        if (openBookId != bookId) return
        val book = repository.books().first().firstOrNull { it.id == bookId } ?: return
        val current = state.value
        if (current is BookUiState.Ready && current.bookId == bookId) {
            _state.value = current.copy(book = book)
            return
        }
        loadJob?.cancel()
        closeImageSource()
        openEpubFile = null
        lastSaved = null
        loadJob = viewModelScope.launch { load(bookId) }
    }

    /** Goes up when the sync map changes (a correction, an Undo, a sync), so the chapter's timings are read again. */
    val syncVersion: StateFlow<Long> get() = syncStore.version

    /**
     * "Narrator is here": the narrator was inside [sentence] (of audio chapter [audioChapter]) at [atMs]. Re-aligns the
     * stretch around it; null without the feature.
     */
    suspend fun narratorIsHere(bookId: String, sentence: SentenceId, atMs: Long) =
        narratorHere?.tap(bookId, sentence, atMs)

    /** RW2: "Move sync here" on the confirm panel (after [narratorIsHere] asked). */
    suspend fun moveSyncHere(bookId: String, plan: com.trnzdeus.reed.audio.sync.NarratorHere.Plan, sentence: SentenceId, atMs: Long) =
        narratorHere?.move(bookId, plan, sentence, atMs)

    /** RW2: true / false when [anchored]'s chapter is synced from its anchor (may / may not highlight); null if not in time. */
    suspend fun awaitAnchorSync(bookId: String, anchored: com.trnzdeus.reed.audio.sync.NarratorHere.Result.Anchored) =
        narratorHere?.awaitSync(bookId, anchored)

    /** RW2: Undo of an anchor (and of a moved pairing): runs on in the app's scope. */
    fun undoAnchor(bookId: String, anchored: com.trnzdeus.reed.audio.sync.NarratorHere.Result.Anchored) {
        val n = narratorHere ?: return
        appScope.launch { n.undoAnchor(bookId, anchored) }
    }

    /** Undo of a "Narrator is here" correction (the toast's Undo). */
    fun undoNarratorIsHere(bookId: String, audioChapter: Int, landmarkId: Long) {
        val n = narratorHere ?: return
        appScope.launch { n.undo(bookId, audioChapter, landmarkId) }
    }

    /**
     * The Timing row: the output now (real, or the developer's pretend earphones), its profile and saved value (0 if
     * never set). Null until the profiles are read, so the first real value is never mistaken for a change.
     */
    val timing: StateFlow<TimingView?> by lazy {
        timingViews(output ?: flowOf(AudioOutput(AudioOutput.Kind.SPEAKER, null, null)), timingStore?.profiles() ?: flowOf(emptyList()))
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    }

    /** Saves the Timing value for the profile in use now. */
    fun saveOffset(view: TimingView, ms: Int) {
        val store = timingStore ?: return
        // W10 detailed log: the Timing offset and the kind of output (never its name)
        com.trnzdeus.reed.audio.sync.SyncLog.record(
            openId.value, com.trnzdeus.reed.data.SyncLogKind.OUTPUT, "offset_ms" to ms, "bluetooth" to if (view.bluetooth) 1 else 0,
            "extra_ms" to view.extraDelayMs,
        )
        appScope.launch { store.save(view.key, view.name, ms) }
    }

    /** Notes that the profile [view] is in use now (playing, or announced by the toast). */
    fun markUsed(view: TimingView) {
        val store = timingStore ?: return
        appScope.launch { store.markUsed(view.key, view.name) }
    }


    /** What the dictionary says about [word] (null without a dictionary). */
    suspend fun lookUp(word: String): DictionaryEntry? = dictionary?.lookup(word)

    /** Every place a word with base form [base] appears in the book, in reading order. */
    suspend fun mentions(bookId: String, base: String): List<Mention> = wordIndex?.mentions(bookId, base).orEmpty()

    /** Where sentence [id] starts in the audio (its chapter's start where it isn't synced yet). */
    suspend fun audioStartOf(bookId: String, id: SentenceId): Long? =
        NarratorSentence.audioFor(syncStore, bookId, id, audioChapters.value.ifEmpty { loadChapters(bookId) })

    /** The Narrator chip's audio for one word: ready, waiting for its chapter to be prepared, or not possible here. */
    sealed interface ClipAnswer {
        data class Ready(val clip: WordClip) : ClipAnswer
        data class NotPrepared(val audioChapter: Int) : ClipAnswer
        data object Unavailable : ClipAnswer
    }

    suspend fun wordClip(bookId: String, sentence: SentenceId, sentenceText: String, wordStart: Int, wordEnd: Int, speed: Float): ClipAnswer {
        val chapters = audioChapters.value.ifEmpty { loadChapters(bookId) }
        val audioChapter = ChapterSync.audioChapterFor(chapters, sentence) ?: return ClipAnswer.Unavailable
        if (syncStore.syncedChapter(bookId, audioChapter) == null) return ClipAnswer.NotPrepared(audioChapter)
        val range = ChapterSync.textFor(chapters, audioChapter) ?: return ClipAnswer.Unavailable
        val starts = syncStore.sentenceStarts(bookId, range).sortedBy { it.startMs }
        val i = starts.indexOfFirst { it.id == sentence }
        if (i < 0) return ClipAnswer.Unavailable // text the narrator doesn't read (a heading, a caption)
        val next = starts.getOrNull(i + 1)?.startMs ?: chapters[audioChapter].endMs
        val clauses = syncStore.clauseStarts(bookId, sentence.chapter..sentence.chapter).filter { it.id == sentence }
            .map { it.charStart to it.startMs - starts[i].startMs }
        // Step 46: the sentence's word times, when its chapter has them (exact instead of estimated)
        val words = syncStore.wordTimings(bookId, audioChapter).filter { it.id == sentence }
            .map { com.trnzdeus.reed.sync.timing.SweepTiming.Word(it.char, it.startMs - starts[i].startMs, it.endMs?.let { e -> e - starts[i].startMs }) }
        return ClipAnswer.Ready(WordClipMath.clip(sentenceText, wordStart, wordEnd, starts[i].startMs, next, speed, spokenLength.value, clauses, words))
    }

    /** Puts audio chapter [audioChapter] at the front of the preparing queue (the chip said "Preparing…"). */
    fun prepareFirst(bookId: String, audioChapter: Int) = prepareSync(bookId, audioChapter)

    /** The open book's highlights in reading order, each with its chapter number and audio time where known. */
    val highlights: StateFlow<List<HighlightInfo>> by lazy {
        openId
            .flatMapLatest { id ->
                if (id == null || highlightStore == null) flowOf(emptyList())
                else combine(highlightStore.observe(id), audioChapters) { list, chapters -> Triple(id, list, chapters) }
                    .mapLatest { (bookId, list, chapters) ->
                        list.map { h ->
                            val place = describe(bookId, Bookmark(h.start.sentence, h.createdAt), chapters)
                            HighlightInfo(h, place.chapterNumber, place.startMs, place.partName)
                        }
                    }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    }

    /** The time now (a new highlight's created and changed times). */
    fun now(): Long = highlightStore?.time() ?: System.currentTimeMillis()

    /** Removes highlights [removeIds] and saves [add], in one go (adding with merging, removing, Undo). */
    suspend fun replaceHighlights(bookId: String, removeIds: List<Long>, add: List<Highlight>): List<Highlight> {
        val store = highlightStore ?: return emptyList()
        return withContext(appScope.coroutineContext) { store.replace(bookId, removeIds, add) } // finishes even when leaving
    }

    fun setNote(bookId: String, id: Long, note: String?) {
        val store = highlightStore ?: return
        appScope.launch { store.setNote(bookId, id, note) }
    }

    /** The open book's bookmarks in reading order, each with its chapter number and audio time where known. */
    val bookmarks: StateFlow<List<BookmarkInfo>> by lazy { // lazy: [openId] is declared further down
        openId
            .flatMapLatest { id ->
                if (id == null || bookmarkStore == null) flowOf(emptyList())
                else combine(bookmarkStore.observe(id), audioChapters) { list, chapters -> Triple(id, list, chapters) }
                    .mapLatest { (bookId, list, chapters) -> list.map { describe(bookId, it, chapters) } }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    }

    /** Bookmarks added or removed in the open book, from anywhere (the menu, the player, the notification): for the toast. */
    val bookmarkEvents: Flow<Pair<BookmarkEvent, BookmarkInfo>> by lazy {
        (bookmarkStore?.events ?: emptyFlow())
            .filter { it.bookId == openId.value }
            .map { it to describe(it.bookId, it.bookmark, audioChapters.value.ifEmpty { loadChapters(it.bookId) }) }
    }

    /** The open book's audio-time bookmarks (Step 42b), in listening order. */
    /** Step 48b: the open comic's bookmarked pages (0 = the first), in page order. */
    val comicBookmarks: StateFlow<List<Int>> by lazy {
        openId
            .flatMapLatest { id -> if (id == null || comicBookmarkStore == null) flowOf(emptyList()) else comicBookmarkStore.pages(id) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    }

    /** Step 48b: bookmarks a comic's page, or removes its bookmark. */
    fun setComicBookmark(bookId: String, page: Int, on: Boolean) {
        val store = comicBookmarkStore ?: return
        appScope.launch {
            try {
                if (on) store.add(bookId, page) else store.remove(bookId, page)
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't save the page bookmark", e)
            }
        }
    }

    /** Step 48b: a comic's fit or reading direction changed (the Page view panel): remembered for that comic. */
    fun saveComicView(bookId: String, fit: com.trnzdeus.reed.data.ComicFit, direction: com.trnzdeus.reed.data.ComicDirection) {
        appScope.launch {
            try {
                repository.saveComicView(bookId, fit, direction)
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't save the comic's page view", e)
            }
        }
    }

    val audioBookmarks: StateFlow<List<AudioBookmark>> by lazy {
        openId
            .flatMapLatest { id -> if (id == null || audioBookmarkStore == null) flowOf(emptyList()) else audioBookmarkStore.observe(id) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    }

    /** Audio bookmarks added or removed in the open book (the sheet's ribbon chip, the notification): for the toast. */
    val audioBookmarkEvents: Flow<AudioBookmarkEvent> by lazy {
        (audioBookmarkStore?.events ?: emptyFlow()).filter { it.bookId == openId.value }
    }

    fun addAudioBookmark(bookId: String, positionMs: Long, createdAt: Long? = null, announce: Boolean = true) {
        val store = audioBookmarkStore ?: return
        appScope.launch { if (createdAt != null) store.add(bookId, positionMs, createdAt, announce) else store.add(bookId, positionMs, announce = announce) }
    }

    fun removeAudioBookmark(bookId: String, positionMs: Long, announce: Boolean = true) {
        val store = audioBookmarkStore ?: return
        appScope.launch { store.remove(bookId, positionMs, announce) }
    }

    /** Bookmarks [id] ([createdAt] and [announce] = false when Undo puts one back). */
    fun addBookmark(bookId: String, id: SentenceId, createdAt: Long? = null, announce: Boolean = true) {
        val store = bookmarkStore ?: return
        appScope.launch { if (createdAt != null) store.add(bookId, id, createdAt, announce) else store.add(bookId, id, announce = announce) }
    }

    fun removeBookmark(bookId: String, id: SentenceId, announce: Boolean = true) {
        val store = bookmarkStore ?: return
        appScope.launch { store.remove(bookId, id, announce) }
    }

    /** A bookmark's chapter number (as the player pill numbers them) and exact audio time (null where not synced). */
    private suspend fun describe(bookId: String, bookmark: Bookmark, chapters: List<BookChapter>): BookmarkInfo {
        val id = bookmark.id
        val start = runCatching { syncStore.sentenceStarts(bookId, id.chapter..id.chapter).firstOrNull { it.id == id }?.startMs }.getOrNull()
        // Numbered as the player pill numbers them ("Ch 2" for "Chapter 2", even after opening credits and a prologue)
        val index = ChapterSync.audioChapterFor(chapters, id)
        val number = index?.let { PillText.number(chapters, it) }
        // Step 48: in a part that isn't a chapter (a prologue, credits…), its name instead
        val name = if (index != null && number == null) PillText.name(chapters, index) else null
        return BookmarkInfo(id, bookmark.createdAt, number, start, name)
    }

    /** Which chapters of the open book are ready, which one is being prepared, its mode and this phone's speed. */
    val readiness: StateFlow<Readiness?> by lazy { // lazy: [openId] is declared further down
        openId
            .flatMapLatest { id -> if (id == null || preparing == null) flowOf(null) else preparing.readiness(id) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    }

    fun setPrepareMode(bookId: String, mode: PrepareMode) { viewModelScope.launch { preparing?.setMode(bookId, mode) } }

    fun prepareChapters(bookId: String, audioChapters: List<Int>) { appScope.launch { preparing?.prepare(bookId, audioChapters) } }

    fun resyncChapter(bookId: String, audioChapter: Int) { appScope.launch { preparing?.resync(bookId, audioChapter) } }

    /** Step 41h: "Retry" on a chapter that couldn't be prepared. */
    fun retryChapter(bookId: String, audioChapter: Int) { preparing?.retry(bookId, audioChapter) }

    private val _spokenLength = MutableStateFlow<SpokenLength?>(null)
    /**
     * How long each of the open book's words takes to say (Step 40), from the dictionary's phonemes: the eye-flow sweep
     * and the Narrator chip spread a sentence's time by it. Null until looked up (a moment after opening): syllables.
     */
    val spokenLength: StateFlow<SpokenLength?> = _spokenLength.asStateFlow()

    private val _state = MutableStateFlow<BookUiState>(BookUiState.Loading)
    val state: StateFlow<BookUiState> = _state.asStateFlow()

    /** Text size and theme. null until loaded, so the book is never laid out at the wrong size first. */
    val settings: StateFlow<ReaderSettings?> =
        settingsRepository.readerSettings().stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val openId = MutableStateFlow<String?>(null)

    /** The pill's numbers for the open book while the player doesn't have it loaded (chapter, time left, %). */
    val pillBook: StateFlow<PillBook?> = combine(repository.books(), openId) { books, id -> books.firstOrNull { it.id == id } }
        .mapLatest { book -> book?.let { PillText.pillBook(it, audioFacts.factsFor(it)) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The open book's audio chapters (empty if none were found). */
    val audioChapters: StateFlow<List<BookChapter>> = openId
        .combine(chaptersVersion ?: flowOf(0L)) { id, _ -> id } // (again when a chapter break is found, Step 39)
        .mapLatest { id -> if (id == null) emptyList() else runCatching { loadChapters(id) }.getOrDefault(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _chapterMap = MutableStateFlow<ChapterMap?>(null)
    val chapterMap: StateFlow<ChapterMap?> = _chapterMap.asStateFlow()
    private var mapKey: List<Any>? = null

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
        openId.value = bookId
        loadJob?.cancel()
        _state.value = BookUiState.Loading
        loadJob = viewModelScope.launch { load(bookId) }
        convertAudioBookmarks(bookId)
    }

    /** You've settled on a page of audio chapter [audioChapter] (opened the book, or jumped): it's prepared first. */
    fun reading(bookId: String, audioChapter: Int?) {
        // Step 42: a book with no audio (or not loaded yet) has nothing to prepare: no queue change, no background job
        val book = (state.value as? BookUiState.Ready)?.takeIf { it.bookId == bookId }?.book ?: return
        if (!book.kind.hasAudio) return
        prepareSync(bookId, audioChapter)
    }

    /** The Book screen was closed: forget the text, to free memory. */
    fun close() {
        cancelJoin()
        _askPrepare.value = null
        firstSyncJob?.cancel()
        _firstSync.value = null
        loadJob?.cancel()
        openBookId = null
        openEpubFile = null
        _state.value = BookUiState.Loading
        closeImageSource()
    }

    override fun onCleared() = closeImageSource()

    fun updateSettings(settings: ReaderSettings) {
        appScope.launch { settingsRepository.save(settings) }
    }

    /**
     * The audio chapter playing is [audioChapter] of [bookId]: load its sync map (again when [synced] changes, i.e. its
     * sync has just finished). [chapters] = the audio's chapters.
     */
    fun showAudioChapter(bookId: String, audioChapter: Int, chapters: List<BookChapter>, synced: Boolean, version: Long = 0) {
        val key = listOf(bookId, audioChapter, synced, version)
        if (key == mapKey) return
        mapKey = key
        viewModelScope.launch {
            // R2: only a confident sync made for THIS pairing drives the highlight; otherwise an empty timeline (the page
            // follows at chapter level until the chapter is synced, then the sweep starts at the word being spoken)
            val trusted = com.trnzdeus.reed.audio.sync.ChapterText.mayHighlight(syncStore.syncedChapter(bookId, audioChapter), chapters.getOrNull(audioChapter)) &&
                // R3: nor where the listening check heard other text at the chapter's opening
                com.trnzdeus.reed.audio.sync.OpeningDoubts.reason(bookId, chapters.getOrNull(audioChapter)) == null
            val range = ChapterSync.textFor(chapters, audioChapter)?.takeIf { trusted }
            val starts = if (range == null) emptyList() else syncStore.sentenceStarts(bookId, range)
            val clauses = if (range == null) emptyList() else syncStore.clauseStarts(bookId, range)
            val words = if (range == null) emptyList() else syncStore.wordTimings(bookId, audioChapter) // Step 46
            val pictures = if (range == null) emptyMap() else pictureLines(bookId, audioChapter) // W8, the same R2 rule
            if (mapKey == key) _chapterMap.value = ChapterMap(bookId, audioChapter, SyncTimeline(starts, clauses, words), pictures)
        }
    }

    /** W8: when the narrator starts reading picture [picture] of EPUB file [file] (its first timed word), or null. */
    suspend fun pictureStartMs(bookId: String, file: Int, picture: Int): Long? = try {
        pictureDao?.allTimings(bookId)?.filter { it.fileIndex == file && it.pictureIndex == picture }?.minOfOrNull { it.startMs }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** W8: the read picture lines of [audioChapter] with their timed words (Step 52), by (file, picture). */
    private suspend fun pictureLines(bookId: String, audioChapter: Int): Map<Pair<Int, Int>, List<PictureMoment.Line>> = try {
        val dao = pictureDao ?: return emptyMap()
        val timings = dao.timings(bookId, audioChapter)
        if (timings.isEmpty()) emptyMap() else {
            val boxes = timings.map { it.fileIndex }.distinct().flatMap { dao.lines(bookId, it) }
                .associateBy { Triple(it.fileIndex, it.pictureIndex, it.lineIndex) }
            timings.sortedWith(compareBy({ it.fileIndex }, { it.pictureIndex }, { it.lineIndex })).mapNotNull { t ->
                val b = boxes[Triple(t.fileIndex, t.pictureIndex, t.lineIndex)] ?: return@mapNotNull null
                val w = t.words.split(',').mapNotNull { it.trim().toLongOrNull() }.sorted().toLongArray()
                (t.fileIndex to t.pictureIndex) to PictureMoment.Line(b.x0, b.y0, b.x1, b.y1, b.text, w)
            }.groupBy({ it.first }, { it.second })
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't load the pictures' read lines", e)
        emptyMap()
    }

    /**
     * The picture at [path] (inside the open book's EPUB) as a file Coil can show. Copied into the cache folder
     * the first time it's needed. Null if it can't be read.
     */
    suspend fun imageFile(path: String): File? = withContext(Dispatchers.IO) {
        val bookId = openBookId ?: return@withContext null
        val epubFile = openEpubFile ?: return@withContext null
        val target = File(cacheDir, "${com.trnzdeus.reed.data.BookStorage.IMAGES_FOLDER}/$bookId/$path")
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
     * Saves the ONE shared bookmark for [bookId]: the sentence you're reading (not playing) or the sentence being spoken
     * (playing). [progress] = how far through the book (null while unknown: the old one is kept). Skipped if nothing
     * changed since the last save.
     */
    fun savePosition(bookId: String, position: SentenceId, progress: Float?) {
        val entry = Triple(bookId, position, progress)
        if (entry == lastSaved) return
        lastSaved = entry
        appScope.launch {
            try {
                repository.saveReadingPosition(bookId, position, progress?.coerceIn(0f, 1f))
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't save the reading position", e)
            }
        }
    }

    /** Step 48: a comic's page changed: saved as its place (in the app's scope, so leaving at once doesn't lose it). */
    fun saveComicPage(bookId: String, page: Int, pageCount: Int) {
        appScope.launch {
            try {
                repository.saveComicPage(bookId, page, pageCount)
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't save the comic's page", e)
            }
        }
    }

    private suspend fun load(bookId: String) {
        val book = repository.books().first().firstOrNull { it.id == bookId }
        // Step 48: a comic: its pages (a missing page file shows "This page can't be shown"; no pages at all can't open)
        if (book != null && book.kind == BookKind.COMIC) {
            val comic = withContext(Dispatchers.IO) { repository.comicForReading(bookId) }
            _state.value = if (comic == null) BookUiState.CouldNotOpen else BookUiState.Comic(bookId, book, comic)
            return
        }
        // Step 42b: an audiobook alone: nothing to read or decode, the listening view opens at once
        if (book != null && book.kind == BookKind.AUDIOBOOK) {
            // A missing or moved audio file: "Couldn't open this book", as for a missing EPUB (nothing would play)
            val files = withContext(Dispatchers.IO) { repository.bookForListening(bookId)?.audioFiles?.takeIf { it.isNotEmpty() && it.all(File::exists) } }
            _state.value = if (files == null) BookUiState.CouldNotOpen else BookUiState.Listening(bookId, book)
            return
        }
        val readable = repository.bookForReading(bookId)
        if (readable == null || book == null || !readable.epubFile.exists()) {
            _state.value = BookUiState.CouldNotOpen
            return
        }
        openEpubFile = readable.epubFile
        // Step 43: an audiobook that just gained its text has a listening place but no reading place yet: the page opens
        // at the sentence spoken there (its chapter's first sentence until that chapter is synced)
        val opening = readable.bookmark ?: listeningSentence(bookId)
        try {
            withContext(Dispatchers.IO) {
                EpubFile.open(readable.epubFile).use { epub ->
                    val toc = epub.tableOfContents()
                    val chapters = mutableListOf<Chapter>()
                    var shownCount = 0
                    fun show(loadingMore: Boolean) {
                        _state.value = BookUiState.Ready(bookId, book, chapters.toList(), loadingMore, toc, opening)
                        shownCount = chapters.size
                    }
                    epub.chapters().forEach { chapter ->
                        chapters += chapter
                        // Show the first chapters right away; after that, update the screen every few chapters
                        if (chapters.size <= 2 || chapters.size - shownCount >= 5) show(loadingMore = true)
                    }
                    show(loadingMore = false)
                    lookUpWords(chapters)
                }
            }
        } catch (e: CancellationException) {
            throw e // a different book was opened, or the screen was closed: just stop
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't read ${readable.epubFile}", e)
            _state.value = BookUiState.CouldNotOpen
        }
    }

    /** The sentence spoken at [bookId]'s listening place (null if it was never listened to, or has no chapters). */
    private suspend fun listeningSentence(bookId: String): SentenceId? = withContext(Dispatchers.IO) {
        val listenable = repository.bookForListening(bookId) ?: return@withContext null
        val position = listenable.position ?: return@withContext null
        val ms = listeningMs(listenable) ?: return@withContext null
        val chapters = runCatching { loadChapters(bookId) }.getOrDefault(emptyList()).ifEmpty { return@withContext null }
        NarratorSentence.at(syncStore, bookId, ms, chapters).also { Log.i(TAG, "Opening at the listening place ${position.fileIndex}/${position.positionMs} ms → $it") }
    }

    /** [book]'s listening place in whole-book audio time (the files' lengths read from their headers). */
    private fun listeningMs(book: com.trnzdeus.reed.data.ListenableBook): Long? {
        val position = book.position ?: return null
        return com.trnzdeus.reed.audio.BookTime(book.audioFiles.map(com.trnzdeus.reed.audio.AudioFiles::durationOf)).bookPosition(position)
    }

    /**
     * Step 43: the sentence spoken at the saved listening place, exactly (null while its chapter isn't synced): the page
     * glides there once the chapter is ready.
     */
    suspend fun exactListeningSentence(bookId: String): SentenceId? = withContext(Dispatchers.IO) {
        val listenable = repository.bookForListening(bookId) ?: return@withContext null
        val ms = listeningMs(listenable) ?: return@withContext null
        val chapters = audioChapters.value.ifEmpty { loadChapters(bookId) }
        val index = com.trnzdeus.reed.audio.BookChapters.indexAt(chapters, ms) ?: return@withContext null
        val range = ChapterSync.textFor(chapters, index) ?: return@withContext null
        val timeline = SyncTimeline(syncStore.sentenceStarts(bookId, range)).takeUnless { it.isEmpty } ?: return@withContext null
        com.trnzdeus.reed.audio.sync.SentencePlace.sentenceFor(ms, chapters, timeline)
    }

    /** The book's words → their phonemes, once per opened book (a few batched queries; logged for the phone round). */
    private suspend fun lookUpWords(chapters: List<Chapter>) {
        val dictionary = dictionary ?: return
        _spokenLength.value = null
        try {
            val began = android.os.SystemClock.elapsedRealtime()
            val texts = chapters.asSequence().flatMap { it.blocks.asSequence() }.mapNotNull { (it as? Block.Paragraph)?.text ?: (it as? Block.Heading)?.text }
            val keys = SpokenLength.keysIn(texts.asIterable())
            val found = dictionary.phonemesFor(keys)
            _spokenLength.value = SpokenLength(MapPronunciations(found))
            Log.i(TAG, "Word lengths: ${found.size} of ${keys.size} words have phonemes, in ${android.os.SystemClock.elapsedRealtime() - began} ms")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't look up the words' phonemes (the sweep uses syllables)", e)
        }
    }

    companion object {
        private const val TAG = "BookViewModel"

        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as ReedApplication
                BookViewModel(
                    app.libraryRepository, app.settingsRepository, app.syncStore, app.audioFacts, app.chapterLoader::chapters,
                    app.appScope, app.cacheDir,
                    prepareSync = { bookId, chapter ->
                        app.syncQueue.reading(bookId, chapter)
                        PrepareSyncWorker.schedule(app)
                    },
                    preparing = app.bookPreparing,
                    bookmarkStore = app.bookmarkStore,
                    highlightStore = app.highlightStore,
                    dictionary = app.dictionary,
                    wordIndex = app.wordIndex,
                    timingStore = app.timingStore,
                    narratorHere = app.narratorHere,
                    audioBookmarkStore = app.audioBookmarkStore,
                    joiner = app.joiner,
                    convertAudioBookmarks = app.audioBookmarkConverter::check,
                    schedulePreparing = { replace -> PrepareSyncWorker.schedule(app, replace) },
                    chaptersVersion = app.chapterLoader.version,
                    output = app.audioOutput.output,
                    comicBookmarkStore = app.comicBookmarkStore,
                    pictureDao = app.pictureDao.takeIf { ReedApplication.PICTURES_ON },
                    syncReports = app.syncReports,
                    syncFixer = app.syncFixer,
                    sectionsOf = app.chapterLoader::sectionsOf,
                )
            }
        }
    }
}
