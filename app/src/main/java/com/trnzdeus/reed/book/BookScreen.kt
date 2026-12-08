package com.trnzdeus.reed.book

import com.trnzdeus.reed.ui.ImmersiveBars
import com.trnzdeus.reed.ui.SelectionMenu
import com.trnzdeus.reed.ui.steadyNavBottom
import com.trnzdeus.reed.ui.steadyStatusTop
import com.trnzdeus.reed.ui.SelectionMenuItem
import com.trnzdeus.reed.ui.ToastState
import com.trnzdeus.reed.ui.UndoToast
import com.trnzdeus.reed.data.BookmarkEvent
import com.trnzdeus.reed.data.DictionaryEntry
import com.trnzdeus.reed.data.Mention
import com.trnzdeus.reed.epub.words.PronunciationSpelling
import android.os.SystemClock
import android.util.Log
import com.trnzdeus.reed.data.Highlight as SavedHighlight
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.layout.LayoutCoordinates
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import com.trnzdeus.reed.library.AskPreparePanel
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.withFrameMillis
import com.trnzdeus.reed.ui.cover.CoverMath
import com.trnzdeus.reed.ui.cover.CoverTransition
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.FlowPreview
import com.trnzdeus.reed.audio.sync.PrepareEstimate
import com.trnzdeus.reed.audio.sync.Readiness
import com.trnzdeus.reed.audio.sync.SyncPlan
import com.trnzdeus.reed.data.PrepareMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.ceil
import kotlin.math.roundToInt
import com.trnzdeus.reed.R
import com.trnzdeus.reed.library.LibraryModel
import com.trnzdeus.reed.library.TextFactsLoader
import com.trnzdeus.reed.audio.BookChapters
import com.trnzdeus.reed.audio.ChapterSync
import com.trnzdeus.reed.audio.PlayerState
import com.trnzdeus.reed.audio.ReedAudioPlayer
import com.trnzdeus.reed.audio.sync.PositionPredictor
import com.trnzdeus.reed.audio.sync.SyncStatus
import com.trnzdeus.reed.audio.sync.SyncTimeline
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.HighlightStyle
import com.trnzdeus.reed.data.ReaderSettings
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.epub.Block
import com.trnzdeus.reed.epub.BookProgress
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.epub.TableOfContents
import com.trnzdeus.reed.epub.sentencesOrEmpty
import com.trnzdeus.reed.epub.textOrNull
import com.trnzdeus.reed.player.PillBook
import com.trnzdeus.reed.player.PlayerPill
import com.trnzdeus.reed.player.PlayerSheetState
import com.trnzdeus.reed.player.pillActions
import com.trnzdeus.reed.player.rememberChapterNumbering
import com.trnzdeus.reed.reader.ImageBlock
import com.trnzdeus.reed.reader.TopSentence
import com.trnzdeus.reed.sync.align.SpokenLength
import com.trnzdeus.reed.sync.timing.SweepTiming
import com.trnzdeus.reed.ui.ChapterTitles
import com.trnzdeus.reed.ui.cover.FlyingCover
import com.trnzdeus.reed.ui.cover.LocalCoverTransition
import com.trnzdeus.reed.ui.rememberReduceMotion
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.DarkSurface
import com.trnzdeus.reed.ui.theme.Literata
import com.trnzdeus.reed.ui.theme.Manrope
import com.trnzdeus.reed.ui.theme.ReedText
import com.trnzdeus.reed.ui.theme.resolvedTheme

private val Ease = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/** The menu keeps below the top bar while it shows (the bar's height under the status bar, with a little room). */
private val TOP_BAR_ROOM = 64.dp

/** W8: a sweep front past any sentence's end: the whole sentence in full ink. */
private const val SWEEP_ALL_SAID = 1_000_000f

/** The menu's hidden slots: switched on by the steps that build them (Step 33 highlights and notes, Step 34 the
 * dictionary, Milestone 7 "Narrator is here"). */
private const val HIGHLIGHTS_READY = true
private const val DEFINE_READY = true
private const val NARRATOR_HERE_READY = true

/** What the page needs to know about the audio: changes with the chapter, the sync or play/pause, not with the clock. */
private data class BookAudio(
    /** The player has THIS book loaded. */
    val thisBook: Boolean,
    val playing: Boolean,
    val audioChapter: Int?,
    val synced: Boolean,
    /** Where the chapter playing starts (Step 41e: a sentence, as a chapter can start inside a file) */
    val chapterStart: SentenceId?,
    /** Step 41e: its sync is "unsure" (its text and audio don't fit): no sentence highlight, chapter-level following */
    val unsure: Boolean = false,
) {
    companion object {
        fun of(s: PlayerState, bookId: String): BookAudio {
            val mine = s.bookId == bookId && s.isLoaded
            val index = if (mine) s.currentChapterIndex else null
            // (A single word played for the word card isn't "playing": nothing follows it or saves it)
            return BookAudio(mine, mine && s.isPlaying && !s.wordClip, index, mine && s.sync is SyncStatus.Synced,
                index?.let { s.chapters.getOrNull(it)?.text?.start }, unsure = mine && s.sync is SyncStatus.Unsure)
        }
    }
}

/** Which panel is open over the book. */
private enum class OpenPanel { NONE, AA, CHAPTERS, NOTE, FIND, REPORT }

/**
 * The Book screen: reading and listening on one screen (design: "Book screen"). Connects it to its ViewModel and the
 * app's player.
 */
@Composable
fun BookRoute(
    bookId: String,
    player: ReedAudioPlayer,
    sheet: PlayerSheetState,
    onBack: () -> Unit,
    onDevLoudness: (() -> Unit)?,
    viewModel: BookViewModel = viewModel(factory = BookViewModel.Factory),
) {
    LaunchedEffect(bookId) { viewModel.open(bookId) }
    // Leaving frees the book's text, but not when the screen is only being rebuilt for a rotation
    val activity = LocalActivity.current
    DisposableEffect(viewModel) { onDispose { if (activity?.isChangingConfigurations != true) viewModel.close() } }

    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val pillBook by viewModel.pillBook.collectAsStateWithLifecycle()
    val chapterMap by viewModel.chapterMap.collectAsStateWithLifecycle()
    val audioChapters by viewModel.audioChapters.collectAsStateWithLifecycle()
    val readiness by viewModel.readiness.collectAsStateWithLifecycle()
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val highlights by viewModel.highlights.collectAsStateWithLifecycle()
    val timing by viewModel.timing.collectAsStateWithLifecycle()
    val spokenLength by viewModel.spokenLength.collectAsStateWithLifecycle()
    // The player's state changes 10× a second; the page itself only follows [audio], which changes with the chapter,
    // its sync or play/pause. Only the highlight, the follow loop and the pill read [live].
    val live = player.state.collectAsStateWithLifecycle()
    val audio by remember(bookId) { derivedStateOf { BookAudio.of(live.value, bookId) } }

    // While this screen shows, the player reports its position 10× a second (fresher corrections for the prediction)
    DisposableEffect(player) {
        player.followClosely(true)
        onDispose { player.followClosely(false) }
    }
    // The audio chapter playing (this book): load its sync map, again when its sync finishes
    // (and when the sync map changes: a "Narrator is here" correction, its Undo, a re-sync)
    val syncVersion by viewModel.syncVersion.collectAsStateWithLifecycle()
    LaunchedEffect(audio.thisBook, audio.audioChapter, audio.synced, syncVersion) {
        val chapter = audio.audioChapter
        if (audio.thisBook && chapter != null) viewModel.showAudioChapter(bookId, chapter, live.value.chapters, audio.synced, syncVersion)
    }

    // ---- Step 43: adding the missing half (Android's file picker first, then the confirm panel)
    val scope = rememberCoroutineScope()
    val toast = remember { ToastState(scope) } // shared by both views: a toast shown as the book changes kind isn't lost
    val join by viewModel.join.collectAsStateWithLifecycle()
    val askPrepare by viewModel.askPrepare.collectAsStateWithLifecycle()
    val preparingSettings by viewModel.preparingSettings.collectAsStateWithLifecycle()
    val firstSync by viewModel.firstSync.collectAsStateWithLifecycle()
    val epubPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { viewModel.onJoinEbookPicked(bookId, it) } }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> viewModel.onJoinAudioPicked(bookId, uris) }
    val pick: (JoinHalf) -> Unit = { half ->
        runCatching { if (half == JoinHalf.EBOOK) epubPicker.launch(arrayOf("application/epub+zip")) else audioPicker.launch(arrayOf("audio/*")) }
    }
    // The listening view, kept on screen over the page while it fades out (an audiobook that just gained its text)
    var leaving by remember { mutableStateOf<BookUiState.Listening?>(null) }
    val leaveAlpha = remember { androidx.compose.animation.core.Animatable(1f) }
    val transition = LocalCoverTransition.current
    val context = LocalContext.current
    val glides = remember { kotlinx.coroutines.flow.MutableSharedFlow<SentenceId>(extraBufferCapacity = 1) }
    LaunchedEffect(viewModel) {
        viewModel.joinEvents.collect { event ->
            when (event) {
                is JoinEvent.Joined -> if (event.adding == JoinHalf.EBOOK) {
                    // The sheet settles to the mini pill; once the page is there, the big cover shrinks into the pill's cover
                    // while the listening view fades out over it (design: ~440 ms)
                    leaving = (viewModel.state.value as? BookUiState.Listening)
                    leaveAlpha.snapTo(1f)
                    scope.launch { sheet.close() }
                    scope.launch {
                        // (the ViewModel's own flow: a snapshotFlow wouldn't see it change, it isn't Compose state)
                        val ready = viewModel.state.filterIsInstance<BookUiState.Ready>().first()
                        withFrameMillis { } // the page and its pill are laid out
                        withFrameMillis { }
                        val fade = launch { leaveAlpha.animateTo(0f, androidx.compose.animation.core.tween(CoverTransition.JOIN_MS, easing = CoverMath.Ease)) }
                        transition?.shrinkIntoPill(ready.book)
                        fade.join()
                        leaving = null
                        toast.show(context.getString(R.string.toast_ebook_added), mono = context.getString(R.string.toast_ebook_added_mono))
                    }
                } else {
                    // An ebook that gained its audio: closing it later flies out of the pill (the pill rises by itself)
                    (viewModel.state.value as? BookUiState.Ready)?.book?.let { transition?.joined(it) }
                }
                is JoinEvent.FirstChapterReady -> toast.show(context.getString(R.string.toast_synced), mono = event.number?.let { context.getString(R.string.toast_synced_mono, it) })
                is JoinEvent.GlideTo -> glides.tryEmit(event.sentence)
                is JoinEvent.NotAnEpub -> toast.show(context.getString(R.string.import_not_an_epub, event.fileName))
                is JoinEvent.Protected -> toast.show(context.getString(R.string.import_protected, event.fileName))
                is JoinEvent.AlreadyInLibrary -> toast.show(context.getString(R.string.import_already_in_library, event.title))
                is JoinEvent.UnsupportedAudio -> toast.show(context.getString(R.string.import_unsupported_audio, event.fileName))
                JoinEvent.NotEnoughSpace -> toast.show(context.getString(R.string.join_no_space))
                is JoinEvent.Failed -> toast.show(context.getString(R.string.join_failed))
            }
        }
    }
    val audioBookmarks by viewModel.audioBookmarks.collectAsStateWithLifecycle()
    val comicBookmarks by viewModel.comicBookmarks.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize()) {
        val listening = state as? BookUiState.Listening
        val comic = state as? BookUiState.Comic
        // Step 48: a comic: the page reader (no player pill, no sync)
        if (comic != null) {
            com.trnzdeus.reed.comic.ComicReader(
                comic = comic.comic,
                book = comic.book,
                theme = resolvedTheme(settings?.theme),
                settings = settings,
                onSettingsChange = viewModel::updateSettings,
                onBack = onBack,
                onPage = { page -> viewModel.saveComicPage(bookId, page, comic.comic.pages.size) },
                toastState = toast,
                bookmarks = comicBookmarks,
                onBookmark = { page, on -> viewModel.setComicBookmark(bookId, page, on) },
                onView = { fit, direction -> viewModel.saveComicView(bookId, fit, direction) },
            )
        } else
        // Step 42b: an audiobook alone: the listening view (cover, title, player), nothing to read
        if (listening != null) {
            ListeningView(
                book = listening.book,
                settings = settings,
                live = live,
                loaded = audio.thisBook,
                audioChapters = audioChapters.ifEmpty { if (audio.thisBook) live.value.chapters else emptyList() },
                pillBook = pillBook?.takeIf { it.book.id == bookId }, // (the shared ViewModel may still hold the last book's)
                player = player,
                sheet = sheet,
                onBack = onBack,
                onDevLoudness = onDevLoudness,
                onSettingsChange = viewModel::updateSettings,
                bookmarks = audioBookmarks,
                bookmarkEvents = viewModel.audioBookmarkEvents,
                onAddBookmark = { ms, createdAt, announce -> viewModel.addAudioBookmark(bookId, ms, createdAt, announce) },
                onRemoveBookmark = { ms, announce -> viewModel.removeAudioBookmark(bookId, ms, announce) },
                onAddEbook = { pick(JoinHalf.EBOOK) },
                toastState = toast,
            )
        } else {
            BookScreen(
            bookId = bookId,
            state = state,
            settings = settings,
            theme = resolvedTheme(settings?.theme),
            audio = audio,
            live = live,
            spokenLength = spokenLength,
            // (Step 41e: none for a chapter whose sync is unsure: its sentence times can't be trusted)
            timeline = chapterMap?.takeIf { it.bookId == bookId && it.audioChapter == audio.audioChapter && audio.thisBook && !audio.unsure }?.timeline,
            pictureLines = chapterMap?.takeIf { it.bookId == bookId && it.audioChapter == audio.audioChapter && audio.thisBook && !audio.unsure }?.pictures.orEmpty(),
            pictureStartMs = { file, picture -> viewModel.pictureStartMs(bookId, file, picture) },
            audioChapters = audioChapters.ifEmpty { if (audio.thisBook) live.value.chapters else emptyList() },
            pillBook = pillBook,
            player = player,
            sheet = sheet,
            onBack = onBack,
            onDevLoudness = onDevLoudness,
            onSavePosition = viewModel::savePosition,
            onSettingsChange = viewModel::updateSettings,
            loadImage = viewModel::imageFile,
            onReadingChapter = { chapter -> viewModel.reading(bookId, chapter) },
            readiness = readiness,
            onPrepareMode = { viewModel.setPrepareMode(bookId, it) },
            onPrepareChapters = { viewModel.prepareChapters(bookId, it) },
            onResync = { viewModel.resyncChapter(bookId, it) },
            onRetry = { viewModel.retryChapter(bookId, it) },
            bookmarks = bookmarks,
            bookmarkEvents = viewModel.bookmarkEvents,
            onAddBookmark = { id, createdAt, announce -> viewModel.addBookmark(bookId, id, createdAt, announce) },
            onRemoveBookmark = { id, announce -> viewModel.removeBookmark(bookId, id, announce) },
            highlights = highlights,
            onReplaceHighlights = { remove, add -> viewModel.replaceHighlights(bookId, remove, add) },
            onSetNote = { id, note -> viewModel.setNote(bookId, id, note) },
            now = viewModel::now,
            onLookUp = viewModel::lookUp,
            onMentions = { base -> viewModel.mentions(bookId, base) },
            onAudioStartOf = { id -> viewModel.audioStartOf(bookId, id) },
            onWordClip = { id, text, a, b, speed -> viewModel.wordClip(bookId, id, text, a, b, speed) },
            onPrepareFirst = { chapter -> viewModel.prepareFirst(bookId, chapter) },
            timingView = timing,
            onSaveOffset = viewModel::saveOffset,
            onTimingUsed = viewModel::markUsed,
            onCheckTiming = { (activity?.application as? com.trnzdeus.reed.ReedApplication)?.pulseCheck?.value = true },
            onNarratorIsHere = { id, atMs -> viewModel.narratorIsHere(bookId, id, atMs) },
            onUndoNarratorIsHere = { landmarkId -> audio.audioChapter?.let { viewModel.undoNarratorIsHere(bookId, it, landmarkId) } },
            onMoveSyncHere = { plan, id, atMs -> viewModel.moveSyncHere(bookId, plan, id, atMs) },
            onUndoAnchor = { anchored -> viewModel.undoAnchor(bookId, anchored) },
            onAwaitAnchorSync = { anchored -> viewModel.awaitAnchorSync(bookId, anchored) },
                toastState = toast,
                onAddAudiobook = { pick(JoinHalf.AUDIOBOOK) },
                audioBookmarks = audioBookmarks,
                onRemoveAudioBookmark = { ms -> viewModel.removeAudioBookmark(bookId, ms) },
                syncing = firstSync?.first == bookId,
                glideRequests = glides,
                syncReport = remember(bookId) { viewModel.syncReportHooks(bookId) },
            )
        }
        // Step 43: the listening view fading out over the page, its big cover shrinking into the pill
        leaving?.takeIf { listening == null }?.let { was ->
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = leaveAlpha.value }) {
                ListeningView(
                    book = was.book, settings = settings, live = live, loaded = audio.thisBook,
                    audioChapters = emptyList(), pillBook = pillBook?.takeIf { it.book.id == bookId }, player = player, sheet = sheet,
                    onBack = {}, onDevLoudness = null, onSettingsChange = {}, bookmarks = emptyList(), bookmarkEvents = emptyFlow(),
                    onAddBookmark = { _, _, _ -> }, onRemoveBookmark = { _, _ -> }, leaving = true,
                )
            }
        }
        JoinPanel(join, onChooseAgain = pick, onCancel = viewModel::cancelJoin, onJoin = viewModel::confirmJoin)
        AskPreparePanel(askPrepare, preparingSettings, onDone = viewModel::onPrepareAnswered)
    }
}

/**
 * Remembers the reading position across a change that re-flows the text (text size). [frozenAt] keeps the current
 * sentence; it's scrolled back to the top once the new layout is ready.
 */
private class PositionKeeper {
    /** The most recently measured position (the top sentence on screen). */
    var last: SentenceId? = null
    /** While set, the text is re-flowing: don't measure or save, and scroll back here when ready. */
    var frozenAt: SentenceId? = null
    fun freeze() {
        if (frozenAt == null) frozenAt = last
    }
}

/** The word card's own state (read only by [WordCardPanel]): the word looked up, and whether the card is open. */
@androidx.compose.runtime.Stable
private class WordCardState {
    var lookup by mutableStateOf<WordLookup?>(null)
    var open by mutableStateOf(false)
    /** The last selected single word, already looked up in the background (not state: only Define reads it). */
    var prefetched: WordLookup? = null
}

/**
 * Looks up the selected word in the background as soon as one word is selected (after the handles have been still for a
 * moment), with its mentions, so Define usually finds the answer ready. A new selection cancels the one before.
 */
@Composable
private fun WordPrefetcher(
    marks: PageMarks,
    card: WordCardState,
    page: PageText,
    onLookUp: suspend (String) -> DictionaryEntry?,
    onMentions: suspend (String) -> List<Mention>,
) {
    // The page as it is now (it grows while the book's chapters load), passed in as a value so it's never a stale one
    val latestPage by rememberUpdatedState(page)
    LaunchedEffect(marks, card) {
        snapshotFlow { marks.selection }
            .distinctUntilChanged()
            .collectLatest { selection ->
                if (selection == null || !SelectionMath.isSingleWord(selection) { r -> latestPage.text(r) }) return@collectLatest
                delay(PREFETCH_SETTLE_MS) // the handle may still be moving
                val began = SystemClock.elapsedRealtime()
                val lookup = wordLookupOf(selection, latestPage, began) ?: return@collectLatest
                if (card.prefetched?.sameWordAs(lookup) == true) return@collectLatest
                val entry = onLookUp(lookup.word) ?: return@collectLatest
                card.prefetched = lookup.copy(entry = entry)
                val mentions = onMentions(entry.headword)
                card.prefetched = lookup.copy(entry = entry, mentions = mentions)
                // The hidden card is built for this word now, so Define only has to show it
                if (!card.open) card.lookup = card.prefetched
                Log.i(WORD_TAG, "Prefetched \"${lookup.word}\" → ${entry.headword} and ${mentions.size} mentions in ${SystemClock.elapsedRealtime() - began} ms")
            }
    }
}

private const val PREFETCH_SETTLE_MS = 120L

/** The word card as a panel: its Narrator chip, its mentions, and how long it took to show (logged, tag WordCard). */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.WordCardPanel(
    card: WordCardState,
    page: PageText,
    audioChapters: List<BookChapter>,
    readyChapters: Set<Int>?,
    live: State<PlayerState>,
    onWordClip: suspend (SentenceId, String, Int, Int, Float) -> BookViewModel.ClipAnswer,
    onPrepareFirst: (Int) -> Unit,
    onNarrate: (WordClip) -> Unit,
    onMention: (MentionLine) -> Unit,
    /** Step 42: a mention's chapter number from the text, where there's no audio chapter (a book with no audio). */
    textChapter: (SentenceId) -> Int? = { null },
) {
    val context = LocalContext.current
    val looked = card.lookup
    BackHandler(enabled = card.open) { card.open = false }
    val open = card.open && looked != null
    Panel(open, stringResource(R.string.menu_define), onDismiss = { card.open = false }, showTitle = false, keepBuilt = true) {
        // Before any word is chosen, an empty card is built (its fonts, layout and lists), so the first Define is quick too
        val w = looked ?: EMPTY_LOOKUP
        // How long it took: from the tap on Define to the panel's first frame, its words on screen, and the mentions
        LaunchedEffect(w.openedAt, open) {
            if (!open) return@LaunchedEffect
            withFrameNanos { }
            Log.i(WORD_TAG, "Panel moving ${SystemClock.elapsedRealtime() - w.openedAt} ms after Define")
        }
        val entry = w.entry
        // The words fade in if they weren't ready when the panel started to move (if they were, they're simply there)
        val shown by androidx.compose.animation.core.animateFloatAsState(
            if (entry != null) 1f else 0f, androidx.compose.animation.core.tween(150), label = "word card",
        )
        if (entry == null) {
            // Until the dictionary answers (a few ms): the word itself, and room for the rest, so the panel keeps its size
            Box(Modifier.fillMaxWidth().heightIn(min = WORD_CARD_MIN_HEIGHT)) {
                Text(w.word, color = Cream, fontFamily = com.trnzdeus.reed.ui.theme.FrauncesDisplay, fontSize = 34.sp, lineHeight = 38.sp,
                    modifier = Modifier.alpha(0.5f))
            }
            return@Panel
        }
        // The Narrator chip: ready once the word's chapter is synced (it's put first in the queue until then)
        var clip by remember(w.openedAt) { mutableStateOf<BookViewModel.ClipAnswer?>(null) }
        LaunchedEffect(w.openedAt, readyChapters, open) {
            if (!open) return@LaunchedEffect // (only for a card that's showing: a hidden one never puts a chapter first)
            val answer = onWordClip(w.sentence, w.sentenceText, w.wordStart, w.wordEnd, live.value.speed)
            if (answer is BookViewModel.ClipAnswer.NotPrepared && clip !is BookViewModel.ClipAnswer.NotPrepared) {
                Log.i(WORD_TAG, "Narrator: chapter ${answer.audioChapter} isn't prepared yet; it goes first in the queue")
                onPrepareFirst(answer.audioChapter)
            }
            if (answer is BookViewModel.ClipAnswer.Ready && clip is BookViewModel.ClipAnswer.NotPrepared) Log.i(WORD_TAG, "Narrator: ready now")
            clip = answer
        }
        val chip = when {
            open && live.value.wordClip -> NarratorChip.PLAYING // (read only while showing: it changes 10× a second)
            clip is BookViewModel.ClipAnswer.Ready -> NarratorChip.READY
            clip is BookViewModel.ClipAnswer.NotPrepared -> NarratorChip.PREPARING
            else -> NarratorChip.NONE
        }
        val mentionLines = remember(w.mentions, page, audioChapters) {
            w.mentions?.map { m ->
                val audioIndex = ChapterSync.audioChapterFor(audioChapters, m.sentence)
                MentionLine(
                    m.sentence,
                    (audioIndex?.let { com.trnzdeus.reed.player.PillText.chapterLabel(audioChapters, it) { n -> context.getString(R.string.bookmark_row_chapter, n) } }
                        ?: textChapter(m.sentence)?.let { n -> context.getString(R.string.bookmark_row_chapter, n) }).orEmpty(),
                    m.start, m.length,
                ) {
                    // The sentence's text, only when its row is shown (a common word can be in the book thousands of times)
                    page.place(m.sentence)?.let { (r, k) ->
                        val s = page.sentences(r)?.getOrNull(k)
                        val all = page.text(r)
                        if (s != null && all != null) all.substring(s.start, s.end.coerceAtMost(all.length)) else null
                    }.orEmpty()
                }
            }
        }
        Box(Modifier.fillMaxWidth().heightIn(min = WORD_CARD_MIN_HEIGHT).alpha(shown)) {
        WordCardContent(
            WordCardView(
                headword = entry.headword,
                from = entry.from,
                known = entry.known,
                pronunciation = entry.phonemes?.let(PronunciationSpelling::of),
                senses = entry.senses.map { it.partOfSpeech to it.definition },
                mentions = mentionLines,
                narrator = chip,
            ),
            onNarrator = { (clip as? BookViewModel.ClipAnswer.Ready)?.let { onNarrate(it.clip) } },
            onMention = onMention,
        )
        }
        LaunchedEffect(w.openedAt, open) {
            if (!open) return@LaunchedEffect
            withFrameNanos { }
            Log.i(WORD_TAG, "Card on screen ${SystemClock.elapsedRealtime() - w.openedAt} ms after Define")
        }
        LaunchedEffect(w.openedAt, mentionLines != null, open) {
            if (mentionLines == null || !open) return@LaunchedEffect
            withFrameNanos { }
            Log.i(WORD_TAG, "Mention list on screen ${SystemClock.elapsedRealtime() - w.openedAt} ms after Define (${mentionLines.size})")
        }
    }
}

/** The word [selection] covers on [page], its sentence and place in it (nothing looked up yet). */
private fun wordLookupOf(selection: TextSelection, page: PageText, at: Long): WordLookup? {
    val row = selection.start.row
    val text = page.text(row) ?: return null
    val s = page.sentences(row)?.lastOrNull { it.start <= selection.start.offset } ?: return null
    return WordLookup(
        word = text.substring(selection.start.offset, selection.end.offset.coerceAtMost(text.length)),
        sentence = s.id, sentenceText = text.substring(s.start, s.end.coerceAtMost(text.length)),
        wordStart = selection.start.offset - s.start, wordEnd = selection.end.offset - s.start,
        openedAt = at,
    )
}

/** A word being looked up: the word as in the book, its sentence and place in it, and what's been found so far. */
private data class WordLookup(
    val word: String,
    val sentence: SentenceId,
    val sentenceText: String,
    val wordStart: Int,
    val wordEnd: Int,
    val openedAt: Long,
    val entry: DictionaryEntry? = null,
    val mentions: List<Mention>? = null,
) {
    /** The same word at the same place (a prefetched answer is for this lookup). */
    fun sameWordAs(other: WordLookup) = sentence == other.sentence && wordStart == other.wordStart && wordEnd == other.wordEnd
}

private const val WORD_TAG = "WordCard"

/** What the word card is built with before any word is chosen (hidden: never shown). */
private val EMPTY_LOOKUP = WordLookup("", SentenceId(-1, -1), "", 0, 0, 0L, DictionaryEntry("", null, true, null, emptyList()), emptyList())

/** What the Note panel is built with before any highlight is noted (hidden: never shown). */
private val NO_HIGHLIGHT = SavedHighlight(-1, com.trnzdeus.reed.data.TextAnchor(SentenceId(-1, -1), 0),
    com.trnzdeus.reed.data.TextAnchor(SentenceId(-1, -1), 0), null, 0, 0)

/** The word card's height while its words arrive (so the sliding panel doesn't change size). */
private val WORD_CARD_MIN_HEIGHT = 320.dp

/** Back closes a selection (its own small composable, so selecting doesn't rebuild the whole screen). */
@Composable
private fun SelectionBackHandler(marks: PageMarks, enabled: Boolean) {
    BackHandler(enabled = enabled && marks.selection != null) { marks.clear() }
}

/** "Scroll to page [chapter]", or exactly to [sentence]; a new object each time, so the same chapter twice still works. */
private class JumpRequest(val chapter: Int, val sentence: SentenceId? = null, val glide: Boolean = false)

@OptIn(FlowPreview::class)
@Composable
private fun BookScreen(
    bookId: String,
    state: BookUiState,
    settings: ReaderSettings?,
    theme: ReadingTheme,
    audio: BookAudio,
    live: State<PlayerState>,
    /** How long each word takes to say (Step 40: phonemes); null until the book's words are looked up = syllables. */
    spokenLength: SpokenLength?,
    timeline: SyncTimeline?,
    /** W8: the playing chapter's pictures with read lines (only with a trusted [timeline]). */
    pictureLines: Map<Pair<Int, Int>, List<PictureMoment.Line>> = emptyMap(),
    /** W8: when the narrator starts a picture's words (file, picture), for its "Play from here"; null = not read. */
    pictureStartMs: suspend (file: Int, picture: Int) -> Long? = { _, _ -> null },
    audioChapters: List<BookChapter>,
    pillBook: PillBook?,
    player: ReedAudioPlayer,
    sheet: PlayerSheetState,
    onBack: () -> Unit,
    onDevLoudness: (() -> Unit)?,
    onSavePosition: (bookId: String, position: SentenceId, progress: Float?) -> Unit,
    onSettingsChange: (ReaderSettings) -> Unit,
    loadImage: suspend (path: String) -> java.io.File?,
    onReadingChapter: (Int?) -> Unit = {},
    readiness: Readiness? = null,
    onPrepareMode: (PrepareMode) -> Unit = {},
    onPrepareChapters: (List<Int>) -> Unit = {},
    onResync: (Int) -> Unit = {},
    onRetry: (Int) -> Unit = {},
    bookmarks: List<BookmarkInfo> = emptyList(),
    bookmarkEvents: Flow<Pair<BookmarkEvent, BookmarkInfo>> = emptyFlow(),
    onAddBookmark: (id: SentenceId, createdAt: Long?, announce: Boolean) -> Unit = { _, _, _ -> },
    onRemoveBookmark: (id: SentenceId, announce: Boolean) -> Unit = { _, _ -> },
    highlights: List<HighlightInfo> = emptyList(),
    onReplaceHighlights: suspend (removeIds: List<Long>, add: List<SavedHighlight>) -> List<SavedHighlight> = { _, _ -> emptyList() },
    onSetNote: (id: Long, note: String?) -> Unit = { _, _ -> },
    now: () -> Long = System::currentTimeMillis,
    onLookUp: suspend (word: String) -> DictionaryEntry? = { null },
    onMentions: suspend (base: String) -> List<Mention> = { emptyList() },
    onAudioStartOf: suspend (SentenceId) -> Long? = { null },
    onWordClip: suspend (SentenceId, String, Int, Int, Float) -> BookViewModel.ClipAnswer = { _, _, _, _, _ -> BookViewModel.ClipAnswer.Unavailable },
    onPrepareFirst: (audioChapter: Int) -> Unit = {},
    timingView: TimingView? = null,
    onSaveOffset: (TimingView, ms: Int) -> Unit = { _, _ -> },
    onTimingUsed: (TimingView) -> Unit = {},
    /** Opens "Match the pulse" (Step 37). */
    onCheckTiming: () -> Unit = {},
    /** "Narrator is here" (Step 38): the narrator was inside this sentence at this audio time; and its Undo. */
    onNarratorIsHere: suspend (SentenceId, Long) -> com.trnzdeus.reed.audio.sync.NarratorHere.Result? = { _, _ -> null },
    onUndoNarratorIsHere: (landmarkId: Long) -> Unit = {},
    /** RW2: "Move sync here" on the confirm panel, and the Undo of an anchor (or a moved pairing). */
    onMoveSyncHere: suspend (com.trnzdeus.reed.audio.sync.NarratorHere.Plan, SentenceId, Long) -> com.trnzdeus.reed.audio.sync.NarratorHere.Result? = { _, _, _ -> null },
    onUndoAnchor: (com.trnzdeus.reed.audio.sync.NarratorHere.Result.Anchored) -> Unit = {},
    /** RW2: waits for an anchor's chapter to be synced from it (true: highlighting), for the "Synced around here" toast. */
    onAwaitAnchorSync: suspend (com.trnzdeus.reed.audio.sync.NarratorHere.Result.Anchored) -> Boolean? = { null },
    /** The toast, shared with the listening view (Step 43: a toast shown as the book changes kind isn't lost). */
    toastState: ToastState? = null,
    /** Step 43: "Add audiobook…" in the Chapters panel of an ebook alone (opens the file picker). */
    onAddAudiobook: (() -> Unit)? = null,
    /** Step 43: audio-time bookmarks not converted yet (their chapter isn't synced): shown and used as audio bookmarks. */
    audioBookmarks: List<com.trnzdeus.reed.data.AudioBookmark> = emptyList(),
    onRemoveAudioBookmark: (positionMs: Long) -> Unit = {},
    /** Step 43: just joined, the chapter you're in is being synced first (the pill says "SYNCING…"). */
    syncing: Boolean = false,
    /** Step 43: the page glides to these sentences (the narrator's place once its chapter is synced). */
    glideRequests: Flow<SentenceId> = emptyFlow(),
    /** W10: sync problem reports (null: off). */
    syncReport: SyncReportHooks? = null,
) {
    // The earphone profile in use (Step 36); null until the profiles are read (then the phone speaker's default)
    val timingNow = timingView ?: TimingView.SPEAKER
    // While the Timing slider is being dragged: its value (the highlight follows it live; saved when let go)
    var timingDrag by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(timingNow.offsetMs, timingNow.key) { if (timingDrag == timingNow.offsetMs) timingDrag = null }
    val density = LocalDensity.current
    val ready = state as? BookUiState.Ready
    // Step 42: a book with no audio (an ebook alone): no player, no narrator, nothing to prepare
    // (Step 48: while the book is still loading, its kind comes from the pill's copy of it: a comic, or an ebook alone,
    // must never show the player pill, not even for the split second before it's loaded)
    val hasAudio = (ready?.book ?: pillBook?.book?.takeIf { it.id == bookId })?.kind?.hasAudio != false
    val textNumbers = remember { TextNumbers() }
    val textSizeSp = settings?.textSizeSp ?: ReaderSettings.DEFAULT_TEXT_SIZE
    val rows = remember(ready?.chapters) { bookRows(ready?.chapters.orEmpty()) }
    val currentRows by rememberUpdatedState(rows)
    val listState = rememberLazyListState()
    val keeper = remember { PositionKeeper() }
    // The latest layout of every paragraph on screen (by row key): for the reading position and for following
    val displayed = remember { mutableStateMapOf<String, DisplayedText>() }
    val jumpRequests = remember { mutableStateOf<JumpRequest?>(null) }
    var panel by rememberSaveable { mutableStateOf(OpenPanel.NONE) }
    var following by remember { mutableStateOf(true) }
    // F2: the bars' sizes whether or not they show, so the page never moves when the phone's bars come and go
    val statusTop = steadyStatusTop()
    val navDp = steadyNavBottom().value

    // ---- The top bar: a tap anywhere toggles it, scrolling up shows it, scrolling down hides it; it hides by itself
    // (after 4 s) only while following the narrator, so while paused it stays where you can reach it
    val bar = rememberTopBarState(autoHide = audio.playing && following && panel == OpenPanel.NONE)
    // ---- The phone's own bars (time, battery; F2) are hidden while reading and peek only when the top bar is shown
    ImmersiveBars(controlsShown = bar.shown)
    // ---- The reader's marks: the selection (long-press) and the bookmark ribbons; and where each text row is on screen
    val marks = remember { PageMarks() }
    val placedText = remember { HashMap<Int, LayoutCoordinates>() }
    val bookmarkedIds = remember(bookmarks) { bookmarks.mapTo(HashSet()) { it.id } }
    SideEffect { marks.bookmarked = bookmarkedIds }
    var chaptersTab by rememberSaveable { mutableStateOf(ChaptersTab.CHAPTERS) }
    // ---- The toast ("Bookmarked · Ch 7 · 1:24:05 · Undo"), for bookmarks made here, in the player or in the notification
    val scope = rememberCoroutineScope()
    val ownToast = remember { ToastState(scope) }
    val toast = toastState ?: ownToast
    val bookmarkedWord = stringResource(R.string.toast_bookmarked)
    val removedWord = stringResource(R.string.toast_bookmark_removed)
    val context0 = LocalContext.current
    val latestAdd by rememberUpdatedState(onAddBookmark)
    val latestRemove by rememberUpdatedState(onRemoveBookmark)
    LaunchedEffect(bookmarkEvents) {
        bookmarkEvents.collect { (event, info) ->
            when (event) {
                is BookmarkEvent.Added -> toast.show(
                    BookmarkText.join(bookmarkedWord, textNumbers.label(event.bookmark.id, info.chapterNumber, info.partName) { context0.getString(R.string.toast_chapter, it) },
                        info.startMs?.let(BookmarkText::clock)),
                ) { latestRemove(event.bookmark.id, false) }
                is BookmarkEvent.Removed -> toast.show(removedWord) { latestAdd(event.bookmark.id, event.bookmark.createdAt, false) }
            }
        }
    }
    // ---- Pages the audio doesn't cover (an omnibus's later books): they read normally, and the player says so
    // instead of pretending (Play there carries on from where the audio is)
    val noAudioHere by remember(rows, audioChapters) {
        derivedStateOf {
            val row = rows.getOrNull(listState.firstVisibleItemIndex)
            row != null && row.chapter >= 0 && !ChapterSync.hasAudio(audioChapters, row.at)
        }
    }
    // ---- The audio chapter you're reading: once you settle there (opened the book, jumped), it's prepared first.
    // Not while this book plays: then the chapter playing decides (the top of the page may still show the end of the
    // chapter before, because the spoken line sits 40% down)
    val readingChapter by remember(rows, audioChapters, audio.playing) {
        derivedStateOf {
            val row = rows.getOrNull(listState.firstVisibleItemIndex)
            if (row == null || row.chapter < 0 || ready == null || audio.playing) null else ChapterSync.audioChapterFor(audioChapters, row.at)
        }
    }
    LaunchedEffect(readingChapter, hasAudio, ready != null) {
        // Step 42: a book with no audio has nothing to prepare, and leaves the book that's playing first in the queue
        if (ready == null || !hasAudio) return@LaunchedEffect // (not while the book is still loading: its kind isn't known yet)
        delay(READING_SETTLES_MS) // not every chapter flicked past on the way
        onReadingChapter(readingChapter)
    }
    // Step 43: an audiobook that gained its text: once its chapter is synced, the page glides to the narrator's sentence
    // (while playing, following the narrator does that by itself)
    LaunchedEffect(glideRequests) {
        glideRequests.collect { id -> if (!audio.playing) jumpRequests.value = JumpRequest(id.chapter, id, glide = true) }
    }
    // Step 43: an ebook that gains its audio: the pill rises from below the screen into place (the sheet's spring)
    val reduceMotionForRise = rememberReduceMotion()
    val pillRise = remember(bookId, ready != null) { androidx.compose.animation.core.Animatable(if (ready != null && !hasAudio) PILL_RISE_DP + navDp else 0f) }
    LaunchedEffect(hasAudio) {
        if (!hasAudio || pillRise.value == 0f) return@LaunchedEffect
        if (reduceMotionForRise) pillRise.snapTo(0f)
        else pillRise.animateTo(0f, androidx.compose.animation.core.spring(com.trnzdeus.reed.player.SheetMath.DAMPING_RATIO, com.trnzdeus.reed.player.SheetMath.STIFFNESS))
    }

    // ---- The listening highlight (eye flow): its style, and the sweep inside the sentence being spoken
    val highlight = remember { Highlight() }
    val reduceMotion = rememberReduceMotion()
    val chosenStyle = settings?.highlight ?: HighlightStyle.FLOW
    SideEffect {
        highlight.animate = !reduceMotion
        highlight.style = if (reduceMotion && chosenStyle == HighlightStyle.FLOW) HighlightStyle.SENTENCE else chosenStyle
    }
    // ---- W8: the picture moments of the chapter playing (docs/design.md "Pictures read aloud")
    val pictureMoments = remember { PictureMoments() }
    val momentsByRow = remember(rows, pictureLines) {
        if (pictureLines.isEmpty()) emptyMap() else buildMap {
            rows.forEachIndexed { i, r ->
                val image = (r as? BookRow.TextBlock)?.block as? Block.Image ?: return@forEachIndexed
                val lines = pictureLines[r.chapter to r.picture] ?: return@forEachIndexed
                val w = image.widthPx ?: return@forEachIndexed
                val h = image.heightPx ?: return@forEachIndexed
                val (fw, fh) = PictureMoment.frameFor(w, h)
                PictureMoment(r.chapter, r.picture, fw, fh, lines).takeIf { !it.isEmpty }?.let { put(i, it) }
            }
        }
    }
    SideEffect {
        pictureMoments.byRow = momentsByRow
        pictureMoments.reduceMotion = reduceMotion
        pictureMoments.style = highlight.style
        pictureMoments.textSizeSp = textSizeSp
        pictureMoments.following = following && audio.playing
    }
    LaunchedEffect(momentsByRow) { if (momentsByRow.isEmpty()) pictureMoments.clear() }
    // A picture full screen (a tap outside its moment), and a picture's long-press menu
    var fullPicture by remember { mutableStateOf<Pair<Block.Image, java.io.File>?>(null) }
    var pictureMenu by remember { mutableStateOf<Pair<Int, androidx.compose.ui.geometry.Offset>?>(null) }
    val pictureScope = rememberCoroutineScope()
    // Where each sentence is in the list (row, sentence in the row)
    val where = remember(rows) {
        HashMap<SentenceId, Pair<Int, Int>>().also { map ->
            rows.forEachIndexed { r, row ->
                (row as? BookRow.TextBlock)?.block?.sentencesOrEmpty?.forEachIndexed { k, s -> map[s.id] = r to k }
            }
        }
    }
    val currentWhere by rememberUpdatedState(where)
    // The timing of the sentence being spoken (worked out once per sentence, not per frame). Step 46: kept for that
    // sentence even when the timeline is replaced (word times arriving from a pass or a catch-up burst): new timings are
    // taken up from the next sentence on, so the sweep never jumps inside a sentence
    val sweepTiming = remember(rows, spokenLength) { object { var id: SentenceId? = null; var startMs: Long? = null; var timing: SweepTiming? = null } }
    fun sweepTimingFor(i: Int, spanMs: Long): SweepTiming? {
        val tl = timeline?.takeIf { i >= 0 && i < it.size } ?: return null
        val id = tl.idAt(i)
        val start = tl.startAt(i)
        // Step 47: keyed by the sentence alone, so a corrected start arriving mid-sentence doesn't restart its sweep
        if (id != sweepTiming.id || sweepTiming.timing == null) {
            sweepTiming.id = id
            sweepTiming.startMs = start
            sweepTiming.timing = currentWhere[id]?.let { (r, k) ->
                val block = (currentRows.getOrNull(r) as? BookRow.TextBlock)?.block
                val s = block?.sentencesOrEmpty?.getOrNull(k)
                val text = block?.textOrNull
                // Step 40c: clause starts measured inside the sentence anchor the sweep; Step 46: word times replace the
                // estimate where the sentence has them
                if (s != null && text != null) {
                    SweepTiming.of(text.substring(s.start, s.end.coerceAtMost(text.length)), spokenLength, tl.clausesAt(i), tl.wordsAt(i), spanMs)
                } else null
            }
        }
        return sweepTiming.timing
    }

    // ---- Which sentence is being spoken: worked out every screen frame while playing (the Listen view's method),
    // a little ahead of the voice (the lead), as eyes are
    val predictor = remember { PositionPredictor() }
    var spoken by remember(timeline) { mutableIntStateOf(-1) } // index in the timeline, −1 = none
    // The sentence at the player's own position (no Timing offset): the one saved as the shared bookmark
    var heard by remember(timeline) { mutableIntStateOf(-1) }
    // ---- Timing (Steps 35–36): the correction for the output in use (its profile's offset, minus a pretend earphones'
    // extra delay), gliding to a new value so the highlight never jumps, also when another output connects; read every
    // frame by the loop below without rebuilding the screen. Only the highlight and following use it.
    val correction = remember { androidx.compose.animation.core.Animatable(timingNow.correctionMs.toFloat()) }
    val correctionTarget = (timingDrag ?: timingNow.offsetMs) - timingNow.extraDelayMs
    LaunchedEffect(correctionTarget) {
        // the slider: quick (it follows the finger); a new output: a little slower, so the switch is a glide
        correction.animateTo(correctionTarget.toFloat(), androidx.compose.animation.core.tween(if (timingDrag != null) 150 else 250))
    }
    val longPressNanos = androidx.compose.ui.platform.LocalViewConfiguration.current.longPressTimeoutMillis * 1_000_000
    // The moment the current selection's long-press began (null: not listening to this book)
    var narratorMoment by remember { mutableStateOf<Long?>(null) }
    // What the listener was hearing when the finger went down (whole-book audio ms, Timing applied, no eye lead)
    fun heardAtFingerDown(): Long? {
        val s = live.value
        if (s.bookId != bookId || s.pulse) return null
        val p = if (s.isPlaying) predictor.predict(System.nanoTime() - longPressNanos) else s.positionMs
        return com.trnzdeus.reed.audio.Timing.displayAt(p, 0, correction.value)
    }
    LaunchedEffect(timingView) {
        timingView?.let { Log.i("Timing", "Profile ${it.name} (${it.key}): offset ${it.offsetMs} ms${if (it.extraDelayMs != 0) ", pretend delay ${it.extraDelayMs} ms" else ""}") }
    }
    // ---- "Using sync profile · NAME" (Step 36): when the output changes while the book is open, or playback starts on a
    // different output than last time. Announcing it, or playing, marks the profile as used, so it's said only once.
    val profileWord = stringResource(R.string.toast_sync_profile)
    val checkTimingWord = stringResource(R.string.pulse_check_timing_action)
    val latestCheckTiming by rememberUpdatedState(onCheckTiming)
    var knownKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(timingView?.key) {
        val view = timingView ?: return@LaunchedEffect
        if (!hasAudio) return@LaunchedEffect // Step 42: nothing plays here, so no earphone profile to announce
        val before = knownKey
        knownKey = view.key
        if (before != null && before != view.key) {
            // A Bluetooth device seen for the first time: the toast offers the quick timing check instead of Undo
            if (view.bluetooth && !view.saved) toast.show(profileWord, mono = view.name, actionLabel = checkTimingWord) { latestCheckTiming() }
            else toast.show(profileWord, mono = view.name)
            onTimingUsed(view)
        }
    }
    val latestTiming by rememberUpdatedState(timingView)
    LaunchedEffect(audio.playing, timingView != null) {
        val view = latestTiming ?: return@LaunchedEffect
        if (!audio.playing || view.lastUsedKey == view.key) return@LaunchedEffect
        if (view.lastUsedKey != null) toast.show(profileWord, mono = view.name) // playing on a different output than last time
        onTimingUsed(view)
    }
    // Step 47: the sentence shown last (across timelines), so a new timeline never sends the highlight back
    val lastShown = remember { object { var id: SentenceId? = null; var startMs: Long = 0 } }
    LaunchedEffect(timeline, audio.playing) {
        if (timeline == null || timeline.isEmpty) return@LaunchedEffect
        val hold = com.trnzdeus.reed.audio.sync.SentenceHold(lastShown.id, lastShown.startMs)
        fun update(nowNanos: Long) {
            val s = live.value
            predictor.report(s.positionMs, s.positionAtNanos, s.speed, s.isPlaying && !s.isBuffering)
            val predicted = predictor.predict(nowNanos)
            val at = com.trnzdeus.reed.audio.Timing.displayAt(predicted, Highlight.LEAD_MS, correction.value)
            val held = hold.index(timeline, timeline.indexAt(at), at)
            if (held >= 0) { lastShown.id = timeline.idAt(held); lastShown.startMs = timeline.startAt(held) ?: 0 }
            pictureMoments.update(at) // W8: read only while drawing the pictures; a moment starting or ending recomposes
            // W8b: while a picture's words are read, a sentence laid over them (an unread caption) isn't tinted
            val i = pictureMoments.shownSentence(held, at, timeline::startAt)
            if (i != spoken) {
                spoken = i // only a CHANGE recomposes (and only the marks are repainted)
                // Step 47: when the highlight changes sentence vs that sentence's start (to check it's on time; one line per
                // sentence, so cheap)
                if (i >= 0 && com.trnzdeus.reed.BuildConfig.DEBUG) Log.d("Highlight", "sentence ${timeline.idAt(i)} shown at ${at} ms (eye time), " +
                    "its start ${timeline.startAt(i)} ms, ${at - (timeline.startAt(i) ?: at)} ms after; player ${s.positionMs} ms, speed ${s.speed}")
            }
            val h = timeline.indexAt(predicted + Highlight.LEAD_MS)
            if (h != heard) heard = h
            // The sweep: written every frame, read only while drawing the row being spoken
            if (highlight.style == HighlightStyle.FLOW && i >= 0) {
                val nowStart = timeline.startAt(i)
                if (nowStart != null) {
                    val next = timeline.startAt(i + 1) ?: s.currentChapterIndex?.let { s.chapters.getOrNull(it) }?.endMs
                    val timing = sweepTimingFor(i, (next ?: nowStart) - nowStart)
                    // the sweep keeps the start its timing was made with (Step 47: a corrected start mid-sentence)
                    val start = sweepTiming.startMs ?: nowStart
                    if (timing != null) {
                        val end = next ?: (start + (timing.total * 250).toLong())
                        highlight.sweep.floatValue = timing.position(at - start, end - start)
                    }
                    // W8: while the narrator reads a picture's words, the sentence before the picture is said in full
                    if (pictureMoments.readingPictureAfter(nowStart, at)) highlight.sweep.floatValue = SWEEP_ALL_SAID
                }
            }
        }
        if (audio.playing) {
            while (true) withFrameNanos(::update)
        } else {
            snapshotFlow { live.value.positionMs }.collect { update(System.nanoTime()) }
        }
    }
    val shownId = if (spoken >= 0 && timeline != null && spoken < timeline.size) timeline.idAt(spoken) else null
    // Saved (bookmark while playing): the player's own position, never moved by the Timing offset
    val spokenId = if (heard >= 0 && timeline != null && heard < timeline.size) timeline.idAt(heard) else null
    val place = shownId?.let(where::get)
    val placeState = rememberUpdatedState(place)
    LaunchedEffect(place) { highlight.moveTo(place) } // the tint fades from the old sentence to the new one

    // ---- The shared bookmark, while playing: the spoken sentence (at most every 5 s, and when leaving)
    val spokenSaver = remember { object { var lastAt = 0L; var last: SentenceId? = null } }
    fun saveSpoken(id: SentenceId, now: Boolean) {
        val time = System.currentTimeMillis()
        if (id == spokenSaver.last || (!now && time - spokenSaver.lastAt < 5_000)) return
        spokenSaver.last = id
        spokenSaver.lastAt = time
        val s = live.value
        val progress = s.durationMs?.takeIf { it > 0 && s.bookId == bookId }?.let { s.positionMs.toFloat() / it }
        onSavePosition(bookId, id, progress)
    }
    LaunchedEffect(spokenId, audio.playing) { if (audio.playing) spokenId?.let { saveSpoken(it, false) } }
    val latestSpoken by rememberUpdatedState(spokenId)
    val playingState by rememberUpdatedState(audio.playing)
    DisposableEffect(bookId) { onDispose { if (playingState) latestSpoken?.let { saveSpoken(it, true) } } }

    // ---- Following the narrator: stop when you scroll by hand; start again on play, a sentence tap, or "Back to narrator"
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { if (it is DragInteraction.Start) following = false }
    }
    LaunchedEffect(audio.playing) { if (audio.playing) following = true }

    // ---- Playing: from the sentence you're reading unless you're following the narrator already
    val onPlay = onPlay@{
        if (!hasAudio) return@onPlay // Step 42: there's no audio to play (and no pill or menu item to ask)
        val s = live.value
        val top = keeper.last
        when {
            s.bookId == bookId && s.isPlaying -> player.playPause()
            s.bookId == bookId && s.isLoaded && following -> player.playPause()
            top != null -> player.listenFromSentence(bookId, top)
            else -> player.load(bookId)
        }
        following = true
    }

    // ---- Chapters: the audio's chapters when there are any, else the book's own contents
    val context = LocalContext.current
    val numbered = rememberChapterNumbering()
    val toc = remember(ready?.toc, ready?.chapters) {
        ready?.toc.orEmpty().ifEmpty { TableOfContents.fromSpine(ready?.chapters.orEmpty()) { context.getString(R.string.reader_section, it) } }
    }
    // Step 41e: the book's chapters as sections (from a table-of-contents entry to the next), for the top bar's label.
    // Only with a table of contents (without one, the label stays as before: by file)
    val sections = remember(ready?.toc, ready?.chapters) {
        val chapters = ready?.chapters.orEmpty()
        val entries = ready?.toc.orEmpty()
        if (entries.isEmpty()) emptyList() else com.trnzdeus.reed.audio.BookSections.of(chapters, entries)
    }
    // Step 42: a book with no audio numbers its bookmarks and highlights by these chapters ("CH 07", "Bookmarked · Ch 7")
    textNumbers.facts = remember(sections, hasAudio) { if (hasAudio) null else TextFactsLoader.of(sections) }
    // Find (Step 42) numbers its results by the text's chapters, for every kind of book
    val findFacts = remember(sections) { sections.takeIf { it.isNotEmpty() }?.let(TextFactsLoader::of) }

    // Back: an open panel closes first, then a selection; otherwise it goes back to the Library (MainActivity), with
    // the player sheet open or not
    BackHandler(enabled = panel != OpenPanel.NONE) { panel = OpenPanel.NONE }
    SelectionBackHandler(marks, enabled = panel == OpenPanel.NONE)
    // A tap on the page: closes a selection if there is one, else shows or hides the top bar
    val onTapPage = { if (marks.selection != null) marks.clear() else bar.toggle() }
    // A long-press: selects the word there (and stops following, so "Back to narrator" shows while listening)
    val onLongPressText = { row: Int, offset: Int ->
        val text = (rows.getOrNull(row) as? BookRow.TextBlock)?.block?.textOrNull
        val selection = text?.let { SelectionMath.select(row, it, offset) }
        // "Narrator is here" (Step 38) uses what was being heard when the finger went down (a long-press fires a fixed
        // time after that), with Timing applied: not when the menu is tapped, as the voice moves on meanwhile
        narratorMoment = heardAtFingerDown()
        if (selection != null) {
            marks.menuFor = null
            marks.selection = selection
            following = false
        }
    }

    // ---- "Narrator is here" (Step 38)
    val narratorWord = stringResource(R.string.narrator_here_toast)
    val farWord = stringResource(R.string.narrator_here_far)
    val anchorWord = stringResource(R.string.narrator_here_syncing)
    val movedWord = stringResource(R.string.narrator_here_moved)
    val cantMoveWord = stringResource(R.string.narrator_here_cant_move)
    val syncedHereWord = stringResource(R.string.narrator_here_synced)
    val resources = LocalContext.current.resources
    // RW2: the "Move the sync here?" panel's question (null = closed)
    var moveAsk by remember { mutableStateOf<MoveSyncAsk?>(null) }
    /** RW2: what a "Narrator is here" tap (or "Move sync here") came to: its toast, or the confirm panel. True if it changed the sync. */
    fun narratorResult(r: com.trnzdeus.reed.audio.sync.NarratorHere.Result?, sentence: SentenceId, at: Long): Boolean = when (r) {
        is com.trnzdeus.reed.audio.sync.NarratorHere.Result.Applied -> {
            following = true // the page follows the narrator again, from the corrected place
            val count = resources.getQuantityString(R.plurals.narrator_here_realigned, r.changed, r.changed)
            toast.show("$narratorWord · $count") { onUndoNarratorIsHere(r.landmarkId) }
            true
        }
        is com.trnzdeus.reed.audio.sync.NarratorHere.Result.Anchored -> {
            following = true
            var undone = false
            toast.show(if (r.repaired) movedWord else anchorWord) { undone = true; onUndoAnchor(r) }
            // then, once the chapter is synced from the anchor: "Synced around here" (only if it may highlight)
            scope.launch { if (onAwaitAnchorSync(r) == true && !undone) toast.show(syncedHereWord) }
            true
        }
        is com.trnzdeus.reed.audio.sync.NarratorHere.Result.NeedsConfirm -> {
            moveAsk = MoveSyncAsk(r.plan, sentence, at)
            false
        }
        is com.trnzdeus.reed.audio.sync.NarratorHere.Result.TooFar -> { toast.show(farWord); false }
        com.trnzdeus.reed.audio.sync.NarratorHere.Result.CouldNotMove -> { toast.show(cantMoveWord); false }
        else -> false
    }

    // ---- W10: sync problem reports. The report panel's chapter (audio index), the panel's key, and the tap-to-lock pill
    // (set to the report's id after "Still wrong" / "Tap": the next tap on a sentence is "Narrator is here")
    var reportChapter by rememberSaveable { mutableStateOf<Int?>(null) }
    var reportKey by rememberSaveable { mutableStateOf(0L) }
    var reportAudioMs by remember { mutableStateOf<Long?>(null) }
    var tapLock by remember { mutableStateOf<Long?>(null) }
    val reportProgress = syncReport?.progress?.collectAsStateWithLifecycle()?.value
    fun openReport(audioChapter: Int) {
        reportChapter = audioChapter
        reportKey = System.currentTimeMillis()
        reportAudioMs = live.value.takeIf { audio.thisBook }?.positionMs
        marks.clear()
        panel = OpenPanel.REPORT
    }
    fun chapterLabel(index: Int): String =
        com.trnzdeus.reed.player.PillText.number(audioChapters, index)?.let { "%02d".format(it) }
            ?: com.trnzdeus.reed.player.PillText.name(audioChapters, index) ?: "%02d".format(index + 1)
    val fixedWord = stringResource(R.string.report_fixed_toast)
    val fixedTapWord = stringResource(R.string.report_fixed_tap_toast)
    val stillWrongWord = stringResource(R.string.report_still_wrong)
    val tapWord = stringResource(R.string.report_tap)
    val nothingWord = stringResource(R.string.report_nothing_toast)
    val failedWord = stringResource(R.string.report_failed_toast)
    if (syncReport != null) {
        val done = syncReport.done.collectAsStateWithLifecycle().value
        LaunchedEffect(done) {
            val d = done ?: return@LaunchedEffect
            syncReport.consumeDone()
            if (panel == OpenPanel.REPORT) panel = OpenPanel.NONE
            val label = chapterLabel(d.audioChapter)
            when (d.toast) {
                com.trnzdeus.reed.data.SyncLogRules.FixToast.OFFER_TAP -> toast.show(fixedTapWord.format(label), actionLabel = tapWord) {
                    syncReport.stillWrong(d.reportId, true)
                    tapLock = d.reportId
                }
                com.trnzdeus.reed.data.SyncLogRules.FixToast.OFFER_STILL_WRONG -> toast.show(fixedWord.format(label), actionLabel = stillWrongWord) {
                    syncReport.stillWrong(d.reportId, true)
                    tapLock = d.reportId
                }
                com.trnzdeus.reed.data.SyncLogRules.FixToast.NOTHING_TO_FIX -> toast.show(nothingWord)
                com.trnzdeus.reed.data.SyncLogRules.FixToast.FAILED -> toast.show(failedWord)
            }
        }
    }
    /** What the listener hears now (whole-book audio ms, Timing applied): the tap-to-lock moment. */
    fun heardNow(): Long? {
        val s = live.value
        if (s.bookId != bookId || s.pulse) return null
        val p = if (s.isPlaying) predictor.predict(System.nanoTime()) else s.positionMs
        return com.trnzdeus.reed.audio.Timing.displayAt(p, 0, correction.value)
    }

    // ---- Highlights (Step 33): kept as text places; turned into places in the rows only to draw them
    val page = remember(rows, where) {
        object : PageText {
            override fun place(id: SentenceId) = where[id]
            override fun sentences(row: Int) = (rows.getOrNull(row) as? BookRow.TextBlock)?.block?.sentencesOrEmpty
            override fun text(row: Int) = (rows.getOrNull(row) as? BookRow.TextBlock)?.block?.textOrNull
        }
    }
    val savedHighlights = remember(highlights) { highlights.map { it.highlight } }
    val rowMarks = remember(savedHighlights, page) { HighlightMath.rowMarks(savedHighlights, page) }
    SideEffect { marks.highlights = rowMarks }
    /** The words of [selection] (paragraphs joined with a space), for the Note panel's quote and the Highlights tab. */
    fun wordsOf(selection: TextSelection): String = (selection.start.row..selection.end.row).mapNotNull { r ->
        val text = page.text(r) ?: return@mapNotNull null
        selection.rangeIn(r, text.length)?.let { text.substring(it.first, it.last + 1).trim() }
    }.joinToString(" ")
    val highlightedWord = stringResource(R.string.toast_highlighted)
    val highlightRemovedWord = stringResource(R.string.toast_highlight_removed)
    val noteSavedWord = stringResource(R.string.toast_note_saved)
    var noteFor by rememberSaveable { mutableStateOf<Long?>(null) }
    /** Highlights [selection] (swallowing the highlights it touches); then the toast, or the Note panel ([withNote]). */
    fun highlight(selection: TextSelection, withNote: Boolean) {
        val merged = HighlightMath.merge(selection, savedHighlights, page)
        val start = HighlightMath.startAnchor(merged.selection.start, page) ?: return
        val end = HighlightMath.endAnchor(merged.selection.end, page) ?: return
        val time = now()
        val created = merged.replaces.minOfOrNull { it.createdAt } ?: time
        val new = SavedHighlight(0, start, end, merged.note, created, time)
        scope.launch {
            val saved = onReplaceHighlights(merged.replaces.map { it.id }, listOf(new)).firstOrNull() ?: return@launch
            if (withNote) {
                noteFor = saved.id
                PanelTiming.markOpen()
                panel = OpenPanel.NOTE
            } else {
                // Undo: this one goes, the ones it swallowed come back exactly as they were
                toast.show(highlightedWord) { scope.launch { onReplaceHighlights(listOf(saved.id), merged.replaces) } }
            }
        }
    }
    fun removeHighlight(h: SavedHighlight) {
        scope.launch {
            onReplaceHighlights(listOf(h.id), emptyList())
            toast.show(highlightRemovedWord) { scope.launch { onReplaceHighlights(emptyList(), listOf(h)) } }
        }
    }
    // ---- The word card (Step 34): Define on a one-word selection. Its state lives in [wordCard], which only the card
    // reads, so opening it rebuilds the card, not the whole screen
    val wordCard = remember { WordCardState() }
    fun lookupOf(selection: TextSelection, at: Long): WordLookup? = wordLookupOf(selection, page, at)
    // Step 34b: as soon as one word is selected, it's looked up (and its mentions fetched) in the background, so the
    // answer is usually ready before Define is tapped. Watched without rebuilding the screen.
    WordPrefetcher(marks, wordCard, page, onLookUp, onMentions)
    fun define(selection: TextSelection) {
        val lookup = lookupOf(selection, SystemClock.elapsedRealtime()) ?: return
        val ready = wordCard.prefetched?.takeIf { it.sameWordAs(lookup) && it.entry != null }
        // The panel starts moving on the very next frame; its words fade in if they aren't ready yet
        wordCard.lookup = ready?.copy(openedAt = lookup.openedAt) ?: lookup
        PanelTiming.markOpen()
        wordCard.open = true
        Log.i(WORD_TAG, "Define \"${lookup.word}\": ${if (ready != null) "prefetched" + (if (ready.mentions != null) " with mentions" else "") else "looked up now"}")
        scope.launch {
            // The menu (parked off the screen) closes once the card has had its first frames
            delay(400)
            if (marks.parked) marks.clear()
        }
        if (ready?.mentions != null) return
        scope.launch {
            val entry = ready?.entry ?: onLookUp(lookup.word) ?: return@launch
            if (wordCard.lookup?.openedAt != lookup.openedAt) return@launch
            if (ready == null) {
                Log.i(WORD_TAG, "Looked up \"${lookup.word}\" → ${entry.headword} in ${SystemClock.elapsedRealtime() - lookup.openedAt} ms")
                wordCard.lookup = wordCard.lookup?.copy(entry = entry)
            }
            val mentions = onMentions(entry.headword)
            if (wordCard.lookup?.openedAt != lookup.openedAt) return@launch
            wordCard.lookup = wordCard.lookup?.copy(mentions = mentions)
            Log.i(WORD_TAG, "${mentions.size} mentions ready after ${SystemClock.elapsedRealtime() - lookup.openedAt} ms")
        }
    }

    // A tap on a highlight opens its menu (instead of showing or hiding the top bar)
    val onTapText = tap@{ row: Int, offset: Int ->
        val lock = tapLock
        val tapped = lock?.let { (rows.getOrNull(row) as? BookRow.TextBlock)?.block?.sentencesOrEmpty?.lastOrNull { it.start <= offset }?.id }
        if (lock != null && tapped != null) {
            // W10 tap-to-lock: this tap is "Narrator is here" (a user correction, its usual toast and Undo)
            tapLock = null
            val at = heardNow()
            if (at != null) scope.launch {
                if (narratorResult(onNarratorIsHere(tapped, at), tapped, at)) syncReport?.tapped(lock)
            }
            return@tap true
        }
        val id = if (marks.selection == null) HighlightMath.hit(rowMarks, row, offset) else null
        val h = id?.let { savedHighlights.firstOrNull { it.id == id } }
        val selection = h?.let { HighlightMath.selectionOf(it, page) }
        if (selection != null) {
            marks.selection = selection
            marks.menuFor = id
            true
        } else false
    }
    /** The sentence a selection starts in (what Bookmark and Play from here use). */
    fun sentenceOf(selection: TextSelection): SentenceId? {
        val sentences = (rows.getOrNull(selection.start.row) as? BookRow.TextBlock)?.block?.sentencesOrEmpty ?: return null
        return sentences.lastOrNull { it.start <= selection.start.offset }?.id ?: sentences.firstOrNull()?.id
    }

    val transition = LocalCoverTransition.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewportPx = with(density) { maxHeight.toPx() }
        val currentChapter by remember(rows) { derivedStateOf { rows.getOrNull(listState.firstVisibleItemIndex)?.chapter } }
        val currentPlace by remember(rows) { derivedStateOf { rows.getOrNull(listState.firstVisibleItemIndex)?.at } }
        // The page (with its background): while a book opens it fades in and rises from 22 dp below; closing reverses it.
        // The cover overlay, the player pill and the panels stay out of this layer.
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    if (transition != null) {
                        alpha = transition.bookAlpha.value
                        translationY = transition.bookOffsetDp.value * density.density
                    }
                }
                .background(MaterialTheme.colorScheme.background),
        ) {
        when (state) {
            BookUiState.Loading -> Spinner(Modifier.align(Alignment.Center))
            BookUiState.CouldNotOpen -> CouldNotOpen(onBack, Modifier.align(Alignment.Center))
            is BookUiState.Listening -> Unit // (shown by [ListeningView] instead)
            is BookUiState.Comic -> Unit // (shown by [com.trnzdeus.reed.comic.ComicReader] instead)
            is BookUiState.Ready -> BookPage(
                state = state,
                rows = rows,
                listState = listState,
                textSizeSp = textSizeSp,
                keeper = keeper,
                displayed = displayed,
                jumpRequests = jumpRequests,
                topPadding = statusTop,
                bottomPaddingPx = viewportPx * 0.6f,
                playing = audio.playing,
                highlight = highlight,
                loadImage = loadImage,
                pictureMoments = pictureMoments,
                onOpenPicture = { image, file -> fullPicture = image to file },
                onPictureMenu = { row, at -> pictureMenu = row to at },
                onSavePosition = onSavePosition,
                onTapPage = onTapPage,
                onLongPressText = onLongPressText,
                onTapText = onTapText,
                marks = marks,
                placedText = placedText,
                nestedScroll = bar.scrollWatcher,
            )
        }

        // Following, every screen frame: the spoken line glides to 40% down the part of the page above the player
        if (ready != null) FollowNarrator(
            active = audio.playing && following,
            listState = listState,
            rows = rows,
            placeState = placeState,
            keeper = keeper,
            layouts = displayed,
            styleKey = textSizeSp,
            visibleHeightPx = { viewportPx - with(density) { statusTop.toPx() } - sheet.coveredDp(navDp) * density.density },
            chapterStart = audio.chapterStart.takeIf { timeline == null || timeline.isEmpty },
            audioChapter = audio.audioChapter ?: -1,
            timeline = timeline,
            pictureRow = { pictureMoments.activeRow },
        )

        // The status bar area keeps the page colour, so text never runs under the clock
        Box(Modifier.fillMaxWidth().height(statusTop).background(MaterialTheme.colorScheme.background))

        // The top bar: back, the chapter, Aa, Chapters
        val label = currentChapter?.takeIf { it >= 0 }?.let { index ->
            val page = ready?.chapters?.firstOrNull { it.index == index }
            val own = page?.label?.takeIf { toc.none { e -> e.chapterIndex == index } && page.sentenceCount > 0 }
            // Step 41e: the section you're in, by sentence (a file can hold several chapters)
            val section = currentPlace?.let { at -> sections.lastOrNull { it.range.start <= at }?.name } // Step 41h: its own heading
            (own ?: section ?: TableOfContents.current(toc, index)?.title)?.let { ChapterTitles.display(it, numbered) }
        }.orEmpty()
        TopBar(
            shown = bar.shown && ready != null,
            topInset = statusTop,
            label = label,
            onBack = onBack,
            onAa = { marks.clear(); PanelTiming.markOpen(); panel = OpenPanel.AA },
            onChapters = { marks.clear(); PanelTiming.markOpen(); panel = OpenPanel.CHAPTERS },
            onFind = { marks.clear(); panel = OpenPanel.FIND },
        )

        // W10: after "Still wrong" / "Tap": the next tap on a sentence locks the narrator's place there
        if (tapLock != null) {
            TapToLockPill(
                onCancel = { tapLock = null },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .graphicsLayer { translationY = -(sheet.coveredDp(navDp) + 12) * density.density },
            )
        } else
        // Scrolled away while listening: a way back to the narrator, just above the player
        if (audio.playing && !following && place != null) {
            val narratorBelow by remember { derivedStateOf { (placeState.value?.first ?: 0) > listState.firstVisibleItemIndex } }
            BackToNarrator(
                below = narratorBelow,
                onClick = { following = true },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .graphicsLayer { translationY = -(sheet.coveredDp(navDp) + 12) * density.density },
            )
        }

        // W8: a picture's long-press menu ("View full screen · Play from here") and the picture full screen
        pictureMenu?.let { (pictureRow, at) ->
            val r = rows.getOrNull(pictureRow) as? BookRow.TextBlock
            val image = r?.block as? Block.Image
            if (r == null || image == null) { pictureMenu = null; return@let }
            val actions = buildList {
                add(com.trnzdeus.reed.ui.MenuAction(stringResource(R.string.picture_view_full)) {
                    pictureMenu = null
                    pictureScope.launch { loadImage(image.path)?.let { fullPicture = image to it } }
                })
                if (hasAudio && ChapterSync.hasAudio(audioChapters, r.at)) add(com.trnzdeus.reed.ui.MenuAction(stringResource(R.string.book_play_from_here)) {
                    pictureMenu = null
                    following = true
                    // a picture the narrator reads: from just before its words; else from the sentence after it
                    pictureScope.launch {
                        val words = pictureMoments.byRow[pictureRow]?.startMs ?: pictureStartMs(r.chapter, r.picture)
                        if (words != null) player.playBookFrom(bookId, (words - PictureMomentStyle.BEFORE_MS).coerceAtLeast(0))
                        else player.listenFromSentence(bookId, r.at)
                    }
                })
            }
            com.trnzdeus.reed.ui.DarkMenu(at, actions, onDismiss = { pictureMenu = null })
        }
        fullPicture?.let { (image, file) ->
            PictureFullScreen(
                file = file, widthPx = image.widthPx, heightPx = image.heightPx,
                surround = com.trnzdeus.reed.ui.theme.pictureSurround(theme),
                description = image.alt.takeIf { it.isNotBlank() },
                onClose = { fullPicture = null },
            )
        }

        // The selection's handles, and the one long-press menu above (or below) it
        if (ready != null) SelectionLayer(
            marks = marks,
            geometry = remember(rows, textSizeSp) {
                PageGeometry(
                    textOf = { r -> (currentRows.getOrNull(r) as? BookRow.TextBlock)?.block?.textOrNull },
                    layoutOf = { r ->
                        (currentRows.getOrNull(r) as? BookRow.TextBlock)?.let { displayed[it.key] }?.takeIf { it.styleKey == textSizeSp }?.layout
                    },
                    coordsOf = { r -> placedText[r] },
                    rowsOnScreen = { listState.layoutInfo.visibleItemsInfo.map { it.index } },
                )
            },
            accent = MaterialTheme.colorScheme.primary,
            scrollTick = { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset },
            scrolling = { listState.isScrollInProgress },
            onScrollBy = { listState.dispatchRawDelta(it) },
            topLimitPx = with(density) { (statusTop + if (bar.shown) TOP_BAR_ROOM else 8.dp).toPx() },
            bottomLimitPx = { viewportPx - sheet.coveredDp(navDp) * density.density },
            startDescription = stringResource(R.string.selection_start_handle),
            endDescription = stringResource(R.string.selection_end_handle),
        ) { anchor ->
            val selection = marks.selection
            val id = selection?.let(::sentenceOf)
            val tapped = marks.menuFor?.let { m -> savedHighlights.firstOrNull { it.id == m } }
            if (anchor != null && selection != null && tapped != null) {
                // A tapped highlight's menu: Note / Edit note · Remove · Play from here
                val single = SelectionMath.isSingleWord(selection) { r -> page.text(r) }
                val first = tapped.start.sentence
                SelectionMenu(
                    anchor = anchor,
                    topLimitPx = with(density) { (statusTop + if (bar.shown) TOP_BAR_ROOM else 8.dp).toPx() },
                    belowGapPx = with(density) { 12.dp.toPx() },
                    top = listOf(
                        SelectionMenuItem(stringResource(R.string.menu_define), R.drawable.ic_define, visible = DEFINE_READY && single, closes = false) {
                            marks.parked = true // off the screen now; closed once the card is open
                            define(selection)
                        },
                        SelectionMenuItem(
                            stringResource(if (tapped.note.isNullOrBlank()) R.string.menu_note else R.string.menu_edit_note), R.drawable.ic_note,
                        ) {
                            noteFor = tapped.id
                            PanelTiming.markOpen()
                            panel = OpenPanel.NOTE
                        },
                        SelectionMenuItem(stringResource(R.string.menu_remove), R.drawable.ic_close) { removeHighlight(tapped) },
                    ),
                    second = if (!hasAudio) emptyList() else listOf( // Step 42: an ebook alone: no Play from here
                        if (!ChapterSync.hasAudio(audioChapters, first)) SelectionMenuItem(stringResource(R.string.player_no_audio_here), null) {}
                        else SelectionMenuItem(stringResource(R.string.book_play_from_here), R.drawable.ic_play) {
                            following = true
                            val start = timeline?.startOf(first)
                            if (audio.thisBook && start != null) player.playFrom(start) else player.listenFromSentence(bookId, first)
                        },
                    ),
                    onDone = { marks.clear() },
                    parked = marks.parked,
                )
            } else if (anchor != null && selection != null && id != null && marks.menuFor == null) {
                val marked = id in marks.bookmarked
                val single = SelectionMath.isSingleWord(selection) { r -> (rows.getOrNull(r) as? BookRow.TextBlock)?.block?.textOrNull }
                val audioHere = ChapterSync.hasAudio(audioChapters, id)
                SelectionMenu(
                    anchor = anchor,
                    topLimitPx = with(density) { (statusTop + if (bar.shown) TOP_BAR_ROOM else 8.dp).toPx() },
                    belowGapPx = with(density) { 40.dp.toPx() }, // past the handles
                    top = listOf(
                        // Hidden slots until they work: Define (Step 34, one word only), Highlight and Note (Step 33)
                        SelectionMenuItem(stringResource(R.string.menu_define), R.drawable.ic_define, visible = DEFINE_READY && single, closes = false) {
                            marks.parked = true // off the screen now; closed once the card is open
                            define(selection)
                        },
                        SelectionMenuItem(stringResource(R.string.menu_highlight), R.drawable.ic_highlight, visible = HIGHLIGHTS_READY) {
                            highlight(selection, withNote = false)
                        },
                        SelectionMenuItem(stringResource(R.string.menu_note), R.drawable.ic_note, visible = HIGHLIGHTS_READY) {
                            highlight(selection, withNote = true)
                        },
                        SelectionMenuItem(
                            stringResource(if (marked) R.string.unmark else R.string.bookmark),
                            if (marked) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark,
                        ) { if (marked) onRemoveBookmark(id, true) else onAddBookmark(id, null, true) },
                    ),
                    second = if (!hasAudio) emptyList() else listOf( // Step 42: an ebook alone: no Play from here, no Narrator is here
                        if (!audioHere) SelectionMenuItem(stringResource(R.string.player_no_audio_here), null) {} // says so, and just closes
                        else SelectionMenuItem(stringResource(R.string.book_play_from_here), R.drawable.ic_play) {
                            following = true
                            val start = timeline?.startOf(id)
                            if (audio.thisBook && start != null) player.playFrom(start) else player.listenFromSentence(bookId, id)
                        },
                        // "Narrator is here" (RW2, version 2): this book is in the player (playing or paused), whatever the
                        // chapter's state and wherever the audio is; what the tap does is decided on tap (NarratorHere.tap)
                        SelectionMenuItem(
                            stringResource(R.string.menu_narrator_here), R.drawable.ic_narrator,
                            visible = NARRATOR_HERE_READY && audio.thisBook && narratorMoment != null,
                        ) {
                            val at = narratorMoment ?: return@SelectionMenuItem
                            scope.launch { narratorResult(onNarratorIsHere(id, at), id, at) }
                        },
                    ),
                    onDone = { marks.clear() },
                    parked = marks.parked,
                )
            }
        }

        } // the page layer

        // The player pill: this book (playing, or its saved numbers)
        if (pillBook != null && hasAudio) { // Step 42: an ebook alone has no player
            PlayerPill(
                sheet = sheet,
                live = live,
                book = pillBook,
                loaded = audio.thisBook,
                actions = pillActions(
                    player, onPlay = onPlay, onChapters = { marks.clear(); panel = OpenPanel.CHAPTERS }, onDevLoudness = onDevLoudness,
                    // The ribbon chip: bookmarks the sentence the narrator is reading
                    onBookmark = { scope.launch { player.spokenSentence()?.let { onAddBookmark(it, null, true) } } },
                ),
                modifier = Modifier.align(Alignment.BottomCenter).graphicsLayer { translationY = pillRise.value * density.density },
                noAudioHere = noAudioHere && !audio.playing, // while playing, the pill shows the narrator's real chapter
                syncing = syncing && !noAudioHere,
            )
        }

        // Opening or closing the book: the flying cover, above the pill
        FlyingCover()

        // The panels, over everything
        // The panels, kept built while hidden (Step 34c), so opening one only has to show it
        // Find in this book (Step 42): built only while open (it holds a text box and the keyboard)
        Panel(panel == OpenPanel.FIND, stringResource(R.string.find_title), onDismiss = { panel = OpenPanel.NONE }) {
            FindPanelContent(
                open = panel == OpenPanel.FIND,
                chapters = ready?.chapters.orEmpty(),
                chapterNumber = { id -> findFacts?.let { LibraryModel.textChapterNumber(it, id) } },
            ) { id ->
                panel = OpenPanel.NONE
                following = false // reading somewhere else now: the page doesn't jump back to the narrator
                jumpRequests.value = JumpRequest(id.chapter, id)
            }
        }
        val keyboard0 = LocalSoftwareKeyboardController.current
        Panel(panel == OpenPanel.AA, stringResource(R.string.panel_reading), onDismiss = { panel = OpenPanel.NONE }, keepBuilt = true) {
            AaPanelContent(
                settings = settings ?: ReaderSettings(),
                theme = theme,
                onTextSize = { size ->
                    keeper.freeze() // stay on the same sentence while the text re-flows
                    onSettingsChange((settings ?: ReaderSettings()).copy(textSizeSp = size))
                },
                onTheme = { onSettingsChange((settings ?: ReaderSettings()).copy(theme = it)) },
                onHighlight = { onSettingsChange((settings ?: ReaderSettings()).copy(highlight = it)) },
                narrator = hasAudio, // Step 42: an ebook alone: Size and Theme only
                timing = if (hasAudio) AaTiming(timingDrag ?: timingNow.offsetMs, timingNow.name) else null,
                onTimingChange = { timingDrag = it },
                onTimingDone = { ms ->
                    timingDrag = ms
                    onSaveOffset(timingNow, ms)
                },
                onCheckTiming = {
                    panel = OpenPanel.NONE
                    onCheckTiming()
                },
                // W10: the chapter playing (this book loaded), else the chapter on the page
                onSyncLooksWrong = if (syncReport == null || !hasAudio || audioChapters.isEmpty()) null else ({
                    val chapter = audio.audioChapter.takeIf { audio.thisBook }
                        ?: currentPlace?.let { ChapterSync.audioChapterFor(audioChapters, it) }
                    if (chapter != null) openReport(chapter)
                }),
            )
        }
        // W10: the report panel (a chapter's sync problem): Try a fix runs on, even if it's closed
        Panel(panel == OpenPanel.REPORT && reportChapter != null, stringResource(R.string.report_title), onDismiss = { keyboard0?.hide(); panel = OpenPanel.NONE }) {
            val chapter = reportChapter ?: 0
            val where = listOfNotNull("CH " + chapterLabel(chapter), reportAudioMs?.let(BookmarkText::clock)).joinToString(" · ")
            SyncReportPanelContent(
                key = reportKey,
                where = where,
                progress = reportProgress?.takeIf { it.audioChapter == chapter },
                onCancel = { keyboard0?.hide(); panel = OpenPanel.NONE },
                onTryFix = { choice, note ->
                    keyboard0?.hide()
                    syncReport?.submit(chapter, choice, note, reportAudioMs, currentPlace)
                },
            )
        }
        // The word card: opens once the dictionary has answered (a few ms), the mentions follow
        WordCardPanel(
            card = wordCard,
            page = page,
            audioChapters = audioChapters,
            readyChapters = readiness?.ready,
            live = live,
            onWordClip = onWordClip,
            onPrepareFirst = onPrepareFirst,
            textChapter = { id -> textNumbers.of(id, null) },
            onNarrate = { clip -> player.playWordClip(bookId, clip.fromMs, clip.toMs) },
            onMention = { m ->
                wordCard.open = false
                // Page and audio together, as for a bookmark
                jumpRequests.value = JumpRequest(m.sentence.chapter, m.sentence)
                // (R2: also when this book isn't loaded: its saved listening place moves)
                if (audio.thisBook) following = true
                if (hasAudio) scope.launch { player.jumpWithPage(bookId, onAudioStartOf(m.sentence), m.sentence) }
            },
        )

        // The Note panel: rises above the keyboard; closing it without Save leaves the note as it was
        val noted = noteFor?.let { n -> savedHighlights.firstOrNull { it.id == n } }
        val keyboard = LocalSoftwareKeyboardController.current
        val noteOpen = panel == OpenPanel.NOTE && noted != null
        Panel(noteOpen, stringResource(R.string.note_title), onDismiss = { keyboard?.hide(); panel = OpenPanel.NONE }, keepBuilt = true) {
            // Before any highlight is noted it's built with an empty quote; the text box only takes the keyboard when open
            val h = noted ?: NO_HIGHLIGHT
            NotePanelContent(
                key = h.id,
                quote = if (noted == null) "" else HighlightMath.selectionOf(h, page)?.let(::wordsOf).orEmpty(),
                note = h.note,
                active = noteOpen,
                onSave = { text ->
                    keyboard?.hide()
                    panel = OpenPanel.NONE
                    val before = h.note
                    onSetNote(h.id, text) // an empty note keeps just the highlight
                    if (text.trim() != before.orEmpty()) toast.show(noteSavedWord) { onSetNote(h.id, before) }
                },
                onRemove = {
                    keyboard?.hide()
                    panel = OpenPanel.NONE
                    removeHighlight(h)
                },
            )
        }
        // While the Chapters panel is closed, the preparing progress it shows stays as it was (it changes while syncing)
        val chaptersOpen = panel == OpenPanel.CHAPTERS
        val chaptersReadiness = remember(chaptersOpen, if (chaptersOpen) readiness else Unit) { readiness }
        Panel(chaptersOpen, stringResource(R.string.chapters), onDismiss = { panel = OpenPanel.NONE }, keepBuilt = true) {
            val readiness = chaptersReadiness
            val lines = remember(audioChapters, toc, chaptersOpen, readiness) {
                if (audioChapters.isNotEmpty()) {
                    // Read once when the list is made (it isn't kept up to date 10× a second, so a hidden panel never redraws)
                    val position = androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { live.value }
                        .takeIf { audio.thisBook }?.positionMs
                    chapterLines(audioChapters, position) { i -> BookChapters.name(audioChapters[i], i, numbered) }
                        .map { line -> line.withReadiness(audioChapters, readiness) }
                } else {
                    val current = currentChapter?.let { TableOfContents.current(toc, it) }
                    // Step 48: only real chapters are numbered (the title page, contents, licence… show just their name)
                    val numbers = toc.map { e -> sections.firstOrNull { it.entry == e } }.let { found ->
                        com.trnzdeus.reed.audio.ChapterNumbers.of(found.mapIndexed { i, s ->
                            s?.let(TextFactsLoader::part) ?: com.trnzdeus.reed.audio.ChapterNumbers.Part(listOf(toc[i].title))
                        })
                    }
                    toc.mapIndexed { i, e ->
                        // Step 41h: an entry that starts a chapter is named by that chapter's own heading
                        val name = sections.firstOrNull { it.entry == e }?.name ?: com.trnzdeus.reed.audio.BookSections.tidyName(e.title)
                        // Step 42: a book with no audio shows each chapter's reading time ("19 MIN") instead of its length
                        val minutes = if (hasAudio) null else sections.firstOrNull { it.entry == e }?.section?.words
                            ?.let { context.getString(R.string.chapters_reading_minutes, LibraryModel.readingMinutes(it)).uppercase() }
                        ChapterLine(numbers[i]?.let { "%02d".format(it) }.orEmpty(), ChapterTitles.display(name, numbered), minutes, 0f, e == current, null, e.chapterIndex)
                    }
                }
            }
            val prep = readiness?.takeIf { audioChapters.isNotEmpty() }?.let { r ->
                ChapterPreparing(
                    mode = r.mode,
                    onModeChange = onPrepareMode,
                    estimate = { lengths -> PrepareEstimate.label(PrepareEstimate.millis(lengths, r.timesRealTime)) },
                    onPrepare = onPrepareChapters,
                    onResync = onResync,
                    onRetry = onRetry,
                    onReport = syncReport?.let { { index: Int -> openReport(index) } },
                )
            }
            val bookmarkLines = remember(bookmarks, rows, where) {
                bookmarks.map { b ->
                    val text = where[b.id]?.let { (r, k) ->
                        val block = (rows.getOrNull(r) as? BookRow.TextBlock)?.block
                        val sentence = block?.sentencesOrEmpty?.getOrNull(k)
                        val all = block?.textOrNull
                        if (sentence != null && all != null) all.substring(sentence.start, sentence.end.coerceAtMost(all.length)).trim() else null
                    }.orEmpty()
                    BookmarkLine(
                        b.id, text,
                        BookmarkText.join(textNumbers.label(b.id, b.chapterNumber, b.partName) { context.getString(R.string.bookmark_row_chapter, it) }, b.startMs?.let(BookmarkText::clock)),
                        b.startMs,
                    )
                }
            }
            // Step 43: audio bookmarks waiting for their chapter to be synced, in place among the others (by audio time,
            // or chapter where a sentence bookmark's time isn't known yet)
            val allBookmarkLines = remember(bookmarkLines, audioBookmarks, audioChapters) {
                if (audioBookmarks.isEmpty()) bookmarkLines
                else {
                    val audioLines = audioBookmarks.map { b ->
                        val name = BookChapters.indexAt(audioChapters, b.positionMs)?.let { BookChapters.name(audioChapters[it], it, numbered) }.orEmpty()
                        BookmarkLine(null, name, ListeningLayout.bookmarkLabel(audioChapters, b.positionMs), b.positionMs)
                    }
                    fun place(line: BookmarkLine): Long = line.startMs
                        ?: line.id?.let { id -> ChapterSync.audioChapterFor(audioChapters, id)?.let { audioChapters[it].startMs } } ?: Long.MAX_VALUE
                    (bookmarkLines + audioLines).sortedBy(::place)
                }
            }
            val highlightLines = remember(highlights, page) {
                highlights.map { info ->
                    val h = info.highlight
                    HighlightLine(
                        h.id, HighlightMath.selectionOf(h, page)?.let(::wordsOf).orEmpty(), h.note?.takeIf(String::isNotBlank),
                        BookmarkText.join(textNumbers.label(h.start.sentence, info.chapterNumber, info.partName) { context.getString(R.string.bookmark_row_chapter, it) }, info.startMs?.let(BookmarkText::clock)),
                        h.start.sentence, info.startMs,
                    )
                }
            }
            ChaptersTabsContent(
                tab = chaptersTab,
                onTab = { chaptersTab = it },
                bookmarks = allBookmarkLines,
                onOpenBookmark = { line ->
                    panel = OpenPanel.NONE
                    // Step 43: an audio bookmark: the audio jumps there (loading this book if needed), the page to its chapter
                    if (line.id == null) {
                        val ms = line.startMs ?: return@ChaptersTabsContent
                        BookChapters.indexAt(audioChapters, ms)?.let { i -> ChapterSync.textFor(audioChapters, i)?.start }?.let { jumpRequests.value = JumpRequest(it.chapter, it) }
                        following = true
                        player.moveTo(bookId, ms)
                        return@ChaptersTabsContent
                    }
                    // Page and audio together: the page to the sentence, the audio (if this book is loaded) to its start
                    val id = line.id
                    jumpRequests.value = JumpRequest(id.chapter, id)
                    if (audio.thisBook) following = true
                    if (hasAudio) player.jumpWithPage(bookId, ChapterSync.jumpTarget(audioChapters, line.startMs, id), id)
                },
                onRemoveBookmark = { line -> line.id?.let { onRemoveBookmark(it, true) } ?: line.startMs?.let(onRemoveAudioBookmark) },
                highlights = highlightLines,
                onOpenHighlight = { line ->
                    panel = OpenPanel.NONE
                    // Page and audio together, as for a bookmark: to the highlight's first sentence
                    jumpRequests.value = JumpRequest(line.start.chapter, line.start)
                    if (audio.thisBook) following = true
                    if (hasAudio) player.jumpWithPage(bookId, ChapterSync.jumpTarget(audioChapters, line.startMs, line.start), line.start)
                },
                onRemoveHighlight = { line -> savedHighlights.firstOrNull { it.id == line.id }?.let(::removeHighlight) },
            ) {
                val footer = if (hasAudio) null else stringResource(R.string.chapters_no_audiobook) // Step 42
                // Step 43: "Add audiobook…" (Android's file picker, then the confirm panel)
                val addAudio = onAddAudiobook?.takeIf { !hasAudio }?.let { add -> stringResource(R.string.chapters_add_audiobook) to { panel = OpenPanel.NONE; add() } }
                ChaptersPanelContent(lines, prep, footer, addAudio) { line ->
                    panel = OpenPanel.NONE
                    // Text and audio move together: the text to the chapter's first sentence (Step 41e: it can start inside a
                    // file), the audio to the start paired with it (R2: also when this book isn't loaded: its saved
                    // listening place moves, so Play starts here; a contents row without a time: its paired chapter's start)
                    line.at?.let { jumpRequests.value = JumpRequest(it.chapter, it) } ?: line.page?.let { jumpRequests.value = JumpRequest(it) }
                    if (audio.thisBook) following = true
                    if (hasAudio) player.jumpWithPage(bookId, ChapterSync.jumpTarget(audioChapters, line.startMs, line.at), line.at ?: line.page?.let { SentenceId(it, 0) })
                }
            }
        }

        // RW2: "Move the sync here?" (a far "Narrator is here", or one in another chapter than the audio's)
        val chapterWord = stringResource(R.string.move_sync_chapter)
        fun spoken(index: Int): String = com.trnzdeus.reed.player.PillText.number(audioChapters, index)?.let { chapterWord.format(it) }
            ?: com.trnzdeus.reed.player.PillText.name(audioChapters, index) ?: chapterWord.format(index + 1)
        val ask = moveAsk
        MoveSyncPanel(
            ask,
            thought = ask?.plan?.playingChapter?.let(::spoken).orEmpty(),
            here = ask?.plan?.sentenceChapter?.let(::spoken),
            onCancel = { moveAsk = null },
            onMove = {
                val a = moveAsk
                moveAsk = null
                if (a != null) scope.launch { narratorResult(onMoveSyncHere(a.plan, a.sentence, a.atMs), a.sentence, a.atMs) }
            },
        )

        // The toast, over everything (also over a panel: removing a bookmark there): just above the player, or above the
        // sheet when it's open, like "Back to narrator"
        UndoToast(
            text = toast.current?.text,
            undoLabel = toast.current?.actionLabel ?: stringResource(R.string.toast_undo),
            onUndo = toast.current?.onUndo?.let { { toast.undo() } },
            mono = toast.current?.mono,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp)
                .graphicsLayer { translationY = -(sheet.coveredDp(navDp) + 12) * density.density },
        )
    }
}

/**
 * The book's text as one list: the cover, then every chapter. Opens at the saved sentence (or the cover for a new book),
 * saves where you are while not listening, and jumps where asked (a chapter).
 */
@OptIn(FlowPreview::class)
@Composable
private fun BookPage(
    state: BookUiState.Ready,
    rows: List<BookRow>,
    listState: LazyListState,
    textSizeSp: Int,
    keeper: PositionKeeper,
    displayed: MutableMap<String, DisplayedText>,
    jumpRequests: androidx.compose.runtime.MutableState<JumpRequest?>,
    topPadding: androidx.compose.ui.unit.Dp,
    bottomPaddingPx: Float,
    playing: Boolean,
    highlight: Highlight,
    loadImage: suspend (path: String) -> java.io.File?,
    pictureMoments: PictureMoments,
    onOpenPicture: (Block.Image, java.io.File) -> Unit,
    onPictureMenu: (row: Int, atInWindow: androidx.compose.ui.geometry.Offset) -> Unit,
    onSavePosition: (bookId: String, position: SentenceId, progress: Float?) -> Unit,
    onTapPage: () -> Unit,
    onLongPressText: (row: Int, offset: Int) -> Unit,
    onTapText: (row: Int, offset: Int) -> Boolean,
    marks: PageMarks,
    placedText: MutableMap<Int, LayoutCoordinates>,
    nestedScroll: NestedScrollConnection,
) {
    val density = LocalDensity.current
    val styleKey = textSizeSp
    // Until the saved place is restored, nothing is saved (it would overwrite the bookmark with wherever the text is)
    var restored by rememberSaveable(state.bookId) { mutableStateOf(state.bookmark == null) }
    val currentRows by rememberUpdatedState(rows)
    fun topSpacePx(index: Int): Float = with(density) { currentRows[index].topSpace().toPx() }

    /** The reading position right now: the first sentence that starts on screen. */
    fun currentPosition(): SentenceId? {
        for (visible in listState.layoutInfo.visibleItemsInfo) {
            if (visible.offset + visible.size <= 0) continue
            val row = currentRows.getOrNull(visible.index) as? BookRow.TextBlock ?: continue
            val sentences = row.block.sentencesOrEmpty
            if (sentences.isEmpty()) continue
            val shown = displayed[row.key]?.takeIf { it.styleKey == styleKey } ?: continue
            val y = -visible.offset - topSpacePx(visible.index)
            val line = if (y <= 0f) 0 else shown.layout.getLineForVerticalPosition(y)
            val k = TopSentence.pick(shown.sentenceStarts, shown.layout.getLineStart(line))
            return sentences[k].id
        }
        return null
    }

    val latestState by rememberUpdatedState(state)
    val playingNow by rememberUpdatedState(playing)
    // Places that count as "not moved": the place last saved (at first, the bookmark the book opened at) and the first
    // place measured after opening (see below). They aren't saved again: re-saving the bookmark would only swap its %
    // (worked out from the audio while listening) for one worked out from the text.
    var unmoved by rememberSaveable(state.bookId) { mutableStateOf(listOfNotNull(state.bookmark?.toString())) }
    fun save(position: SentenceId) {
        if (keeper.frozenAt != null || playingNow) return // re-flowing, or listening (then the spoken sentence is saved)
        if (position.toString() in unmoved) return
        unmoved = listOf(position.toString())
        val s = latestState
        val progress = when {
            s.loadingMore -> null
            !listState.canScrollForward -> 1f
            else -> BookProgress.fraction(s.chapters.map { it.sentenceCount }, position)
        }
        onSavePosition(s.bookId, position, progress)
    }

    /** Scrolls so that [id]'s first line is at the top of the page. False if that sentence isn't loaded (yet). */
    suspend fun scrollTo(id: SentenceId, glide: Boolean = false): Boolean {
        val index = currentRows.indexOfFirst { it is BookRow.TextBlock && it.chapter == id.chapter && it.block.sentencesOrEmpty.any { s -> s.id == id } }
        if (index < 0) return false
        val row = currentRows[index] as BookRow.TextBlock
        val k = row.block.sentencesOrEmpty.indexOfFirst { it.id == id }
        // Step 43: a glide (the page moving to the narrator's sentence once its chapter is synced), else a jump
        if (glide) listState.animateScrollToItem(index) else listState.scrollToItem(index)
        if (k == 0) return true
        val shown = withTimeoutOrNull(2_000) {
            snapshotFlow { displayed[row.key]?.takeIf { it.styleKey == styleKey } }.filterNotNull().first()
        } ?: return true
        val lineTop = shown.layout.getLineTop(shown.layout.getLineForOffset(shown.sentenceStarts[k]))
        if (glide) listState.animateScrollToItem(index, ceil(topSpacePx(index) + lineTop).toInt())
        else listState.scrollToItem(index, ceil(topSpacePx(index) + lineTop).toInt())
        return true
    }

    // Open where you left off: wait until the bookmark's chapter has loaded, then jump there
    LaunchedEffect(rows, state.loadingMore, restored) {
        if (restored) return@LaunchedEffect
        val bookmark = state.bookmark ?: run { restored = true; return@LaunchedEffect }
        if (scrollTo(bookmark) || !state.loadingMore) restored = true
    }
    // A chapter picked in the Chapters panel: its first row (picture-only pages: the next one with text)
    val jump = jumpRequests.value
    LaunchedEffect(jump, rows) {
        if (jump == null) return@LaunchedEffect
        if (jump.sentence != null) {
            if (scrollTo(jump.sentence, jump.glide)) { jumpRequests.value = null; restored = true }
            return@LaunchedEffect
        }
        val index = rows.indexOfFirst { it.chapter >= jump.chapter }
        if (index >= 0) {
            listState.scrollToItem(index)
            jumpRequests.value = null
            restored = true
        }
    }
    // Measure the position whenever the scroll or the paragraphs change (cheap); save it 1 s after scrolling stops
    LaunchedEffect(listState, restored) {
        if (!restored) return@LaunchedEffect
        // The first place measured after opening is where you already were: the book scrolled to the bookmark, but if
        // that sentence starts mid-line, the top line begins with the one before it. Saving that would move the
        // bookmark back a sentence on every open.
        var first = true
        snapshotFlow { if (keeper.frozenAt != null) null else currentPosition() }
            .filterNotNull()
            .onEach {
                keeper.last = it
                if (first) {
                    first = false
                    if (unmoved.isNotEmpty()) unmoved = unmoved + it.toString()
                    // Until you scroll, where you are is exactly the bookmark (so play starts from it, too)
                    latestState.bookmark?.let { bookmark -> keeper.last = bookmark }
                }
            }
            .debounce(1_000)
            .collect { save(it) }
    }
    fun saveLatest() {
        if (restored) (keeper.frozenAt ?: keeper.last)?.let { position ->
            keeper.frozenAt = null
            save(position)
        }
    }
    // After a text-size change: once the new layout is ready, put the same sentence back at the top
    LaunchedEffect(styleKey) {
        val anchor = keeper.frozenAt ?: return@LaunchedEffect
        scrollTo(anchor)
        keeper.frozenAt = null
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { saveLatest() }
    DisposableEffect(Unit) { onDispose { saveLatest() } }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(nestedScroll)
                .alpha(if (restored) 1f else 0f) // hidden until the saved place is in place, so the first page never flashes
                .pointerInput(Unit) { detectTapGestures { onTapPage() } },
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(top = topPadding, bottom = with(density) { bottomPaddingPx.toDp() }),
        ) {
            itemsIndexed(rows, key = { _, row -> row.key }) { index, row ->
                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 28.dp)) {
                    Spacer(Modifier.height(row.topSpace()))
                    when {
                        row is BookRow.Cover -> CoverPage(state.book, topPadding = 72.dp)
                        row is BookRow.ChapterTitle -> ChapterTitleText(row.title, textSizeSp)
                        row is BookRow.TextBlock && row.block is Block.Image -> ImageBlock(
                            row.block, row.headingIcon, loadImage,
                            moment = pictureMoments.byRow[index], moments = pictureMoments, row = index,
                            onOpen = { f -> onOpenPicture(row.block, f) },
                            onLongPress = { at -> onPictureMenu(index, at) },
                        )
                        row is BookRow.TextBlock -> {
                            BookTextRow(
                                block = row.block,
                                textSizeSp = textSizeSp,
                                styleKey = styleKey,
                                highlight = highlight,
                                row = index,
                                marks = marks,
                                onDisplayed = { displayed[row.key] = it },
                                onTap = onTapPage,
                                onLongPress = { offset -> onLongPressText(index, offset) },
                                onTapText = { offset -> onTapText(index, offset) },
                                onPlacedText = { placedText[index] = it },
                            )
                            DisposableEffect(row.key) { onDispose { displayed.remove(row.key); placedText.remove(index) } }
                        }
                    }
                }
            }
            if (state.loadingMore) item(key = "loading") { Spinner(Modifier.padding(24.dp)) }
            // Only the cover and nothing to read (e.g. a book of pictures only)
            if (rows.size == 1 && !state.loadingMore) item(key = "no-text") {
                Text(
                    text = stringResource(R.string.reader_no_text),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                )
            }
        }
        if (!restored) Spinner(Modifier.align(Alignment.Center))
    }
}

/**
 * Keeps the spoken line about 40% down the visible page, moving a share of the way every frame (FollowMath). Far away
 * (a seek): jumps. Not synced yet (or its sync is unsure): once per audio chapter, to where the chapter starts ([chapterStart]).
 */
@Composable
private fun FollowNarrator(
    active: Boolean,
    listState: LazyListState,
    rows: List<BookRow>,
    placeState: State<Pair<Int, Int>?>,
    keeper: PositionKeeper,
    layouts: Map<String, DisplayedText>,
    styleKey: Any,
    visibleHeightPx: () -> Float,
    chapterStart: SentenceId?,
    /** Step 45: the chapter's timeline; when it's replaced by better timings (landmarks), the page glides, never jumps. */
    audioChapter: Int = -1,
    timeline: Any? = null,
    /** W8: the row of a picture being read now: its centre is kept in the middle of the visible page instead. */
    pictureRow: () -> Int? = { null },
) {
    val density = LocalDensity.current
    val currentRows by rememberUpdatedState(rows)
    val visible by rememberUpdatedState(visibleHeightPx)
    // Was the page following at chapter level until now (sync still being prepared)? Then the first move glides.
    var justSynced by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        var last = 0L
        while (true) {
            val farRow = withFrameNanos { now ->
                val dt = if (last == 0L) 16_666_667L else now - last
                last = now
                if (keeper.frozenAt != null) return@withFrameNanos null
                pictureRow()?.let { p ->
                    val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == p } ?: return@withFrameNanos p
                    val r = currentRows.getOrNull(p) ?: return@withFrameNanos null
                    val top = with(density) { r.topSpace().toPx() }
                    val bottom = with(density) { 16.dp.toPx() } // ImageBlock's space below an illustration
                    val centre = item.offset + top + (item.size - top - bottom) / 2f
                    val d = centre - visible() * FollowMath.PICTURE_SHARE
                    if (FollowMath.isFar(d, visible())) return@withFrameNanos p
                    justSynced = false
                    val step = FollowMath.step(d, dt)
                    if (step != 0f) listState.dispatchRawDelta(step)
                    return@withFrameNanos null
                }
                val (row, k) = placeState.value ?: return@withFrameNanos null
                val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == row } ?: return@withFrameNanos row
                val r = currentRows.getOrNull(row) as? BookRow.TextBlock ?: return@withFrameNanos null
                val shown = layouts[r.key]?.takeIf { it.styleKey == styleKey }
                val lineTop = shown?.let { it.layout.getLineTop(it.layout.getLineForOffset(it.sentenceStarts.getOrElse(k) { 0 })) } ?: 0f
                val y = item.offset + with(density) { r.topSpace().toPx() } + lineTop
                val d = FollowMath.distance(y, 0f, visible())
                if (FollowMath.isFar(d, visible())) return@withFrameNanos row
                justSynced = false // near: the normal per-frame glide takes it from here
                val step = FollowMath.step(d, dt)
                if (step != 0f) listState.dispatchRawDelta(step)
                null
            }
            if (farRow != null) {
                val offset = -(visible() * FollowMath.TARGET_SHARE).roundToInt()
                when (FollowMath.farMove(justSynced)) {
                    FollowMath.FarMove.GLIDE -> listState.animateScrollToItem(farRow, offset)
                    FollowMath.FarMove.JUMP -> listState.scrollToItem(farRow, offset)
                }
                justSynced = false
            }
        }
    }
    // Step 45: the same chapter's timings replaced (its landmark pass, or a correction): the next far move glides
    var lastTimeline by remember { mutableStateOf<Pair<Int, Any>?>(null) }
    LaunchedEffect(audioChapter, timeline) {
        val previous = lastTimeline
        if (timeline != null && previous != null && previous.first == audioChapter && previous.second !== timeline) justSynced = true
        lastTimeline = timeline?.let { audioChapter to it }
    }
    // Not synced: follow at chapter level (where the chapter starts, once each time the chapter changes)
    LaunchedEffect(active, chapterStart) {
        if (chapterStart != null) justSynced = true // when the sync arrives, glide to the narrator instead of jumping
        if (!active || chapterStart == null) return@LaunchedEffect
        // The row holding the chapter's first sentence (Step 41e: it can be in the middle of a file)
        val index = currentRows.indexOfLast { it.chapter >= 0 && it.at <= chapterStart }.takeIf { it >= 0 }
            ?: currentRows.indexOfFirst { it.chapter >= chapterStart.chapter }
        if (index >= 0) listState.scrollToItem(index)
    }
}

/** The top bar over the page: back, the chapter in mono, Aa, Chapters. Slides up out of the way when hidden. */
@Composable
internal fun TopBar(
    shown: Boolean,
    topInset: androidx.compose.ui.unit.Dp,
    label: String,
    onBack: () -> Unit,
    onAa: () -> Unit,
    onChapters: () -> Unit,
    onFind: () -> Unit = {},
    /** Step 42b: no magnifier for a book with no text. */
    find: Boolean = true,
) {
    val t by animateFloatAsState(if (shown) 1f else 0f, tween(450, easing = Ease), label = "bar")
    if (t == 0f && !shown) return
    val page = MaterialTheme.colorScheme.background
    val ink = MaterialTheme.colorScheme.onBackground
    Row(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                translationY = -(1f - t) * size.height
                alpha = t
            }
            .background(Brush.verticalGradient(0f to page, 0.82f to page, 1f to page.copy(alpha = 0f)))
            .pointerInput(Unit) { detectTapGestures { } } // a tap on the bar between its buttons doesn't hide it
            .padding(top = topInset + 4.dp, start = 10.dp, end = 10.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        IconButton(onClick = onBack) {
            Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.reader_back), tint = ink)
        }
        Text(
            label.uppercase(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = ReedText.mono.copy(letterSpacing = 0.12.em),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (find) IconButton(onClick = onFind) { // Step 42
            Icon(painterResource(R.drawable.ic_search), contentDescription = stringResource(R.string.find_open), tint = ink)
        }
        val aaLabel = stringResource(R.string.book_text_and_theme)
        Box(
            Modifier
                .size(48.dp)
                .clickable(onClick = onAa)
                .semantics { contentDescription = aaLabel },
            contentAlignment = Alignment.Center,
        ) {
            Text("Aa", color = ink, fontFamily = Literata, fontWeight = FontWeight.Medium, fontSize = 19.sp)
        }
        IconButton(onClick = onChapters) {
            Icon(painterResource(R.drawable.ic_toc), contentDescription = stringResource(R.string.chapters), tint = ink)
        }
    }
}

/** The dark "Back to narrator" pill; its arrow points to where the narrator is (up or down the page). */
@Composable
private fun BackToNarrator(below: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .heightIn(min = 48.dp) // a comfortable touch target
            .background(DarkSurface, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(painterResource(R.drawable.ic_expand_more), contentDescription = null, tint = Cream,
            modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = if (below) 0f else 180f }) // points to the narrator
        Text(stringResource(R.string.book_back_to_narrator), color = Cream, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    }
}

@Composable
private fun Spinner(modifier: Modifier = Modifier) {
    CircularProgressIndicator(modifier = modifier, color = MaterialTheme.colorScheme.primary, strokeWidth = 3.dp)
}

@Composable
private fun CouldNotOpen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.reader_could_not_open), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
        Text(stringResource(R.string.reader_could_not_open_body), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        androidx.compose.material3.Button(onClick = onBack) { Text(stringResource(R.string.reader_back)) }
    }
}

/** How long you stay on a chapter before it counts as "the one you're reading" (it then goes first in the sync queue). */
private const val READING_SETTLES_MS = 600L

/** Step 43: where the pill rises from when an ebook gains its audio: below the screen (its height, inset and a little more). */
private const val PILL_RISE_DP = 84f + 12f + 24f

/** A Chapters-panel line with its preparing state (Step 31): ready, not ready (a dot), being prepared (a thin line), or couldn't be prepared (Step 41h). */
private fun ChapterLine.withReadiness(chapters: List<BookChapter>, readiness: Readiness?): ChapterLine {
    val i = audioIndex ?: return this
    if (readiness == null || !SyncPlan.hasText(chapters, i)) return this // audio only, or no audio for its text
    val working = readiness.working == i
    return copy(
        ready = i in readiness.ready,
        preparing = readiness.progress.takeIf { working },
        failed = i in readiness.failed && !working && i !in readiness.ready,
    )
}

/**
 * Step 42: chapter numbers from the text, for a book with no audio (its bookmarks and highlights have no audio chapter
 * to be numbered by). [of] gives the audio's number when there is one, else the text chapter's.
 */
private class TextNumbers {
    var facts: com.trnzdeus.reed.library.TextFacts? = null
    fun of(id: SentenceId, audioNumber: Int?): Int? = audioNumber ?: facts?.let { LibraryModel.textChapterNumber(it, id) }

    /**
     * Step 48: where [id] is, as a label: the audio's chapter number, else the audio part's name ([audioName]), else the
     * text's chapter number, else the text section's name ("Prologue"): never just a time for a part that isn't a chapter.
     */
    fun label(id: SentenceId, audioNumber: Int?, audioName: String?, numbered: (Int) -> String): String? {
        BookmarkText.part(audioNumber, audioName, numbered)?.let { return it }
        val chapter = facts?.let { LibraryModel.textChapter(it, id) } ?: return null
        return BookmarkText.part(chapter.number, chapter.name, numbered)
    }
}
