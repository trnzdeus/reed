package com.trnzdeus.reed.reader

import java.io.File
import com.trnzdeus.reed.ui.theme.readingColorScheme
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.data.ReaderSettings
import androidx.core.view.WindowCompat
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalView
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import android.app.Activity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.trnzdeus.reed.BuildConfig
import com.trnzdeus.reed.R
import com.trnzdeus.reed.player.rememberChapterNumbering
import com.trnzdeus.reed.ui.ChapterTitles
import com.trnzdeus.reed.epub.Block
import com.trnzdeus.reed.epub.BookProgress
import com.trnzdeus.reed.epub.Chapter
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.epub.TableOfContents
import com.trnzdeus.reed.epub.TocEntry
import com.trnzdeus.reed.epub.sentencesOrEmpty
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.ceil

/** Connects the Reader screen to its ViewModel. */
@Composable
fun ReaderRoute(
    bookId: String,
    onBack: () -> Unit,
    onListen: (sentence: SentenceId?, spineIndex: Int?) -> Unit,
    bottomBar: @Composable () -> Unit,
    openAt: OpenAt? = null,
    viewModel: ReaderViewModel = viewModel(factory = ReaderViewModel.Factory),
) {
    LaunchedEffect(bookId, openAt) { viewModel.open(bookId, openAt) }
    // Leaving the Reader frees the book's text, but not when the screen is only being rebuilt for a rotation
    // (then the text, and your place in it, must stay)
    val activity = LocalActivity.current
    DisposableEffect(viewModel) { onDispose { if (activity?.isChangingConfigurations != true) viewModel.close() } }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    // Until you choose a reading theme, the Reader follows the phone: Paper when light, Night when dark
    val theme = settings?.theme ?: if (isSystemInDarkTheme()) ReadingTheme.NIGHT else ReadingTheme.PAPER

    MaterialTheme(colorScheme = readingColorScheme(theme)) {
        ReaderSystemBars(night = theme == ReadingTheme.NIGHT)
        ReaderScreen(
            // Wait for the settings too, so the book is never laid out at the wrong text size first
            state = if (settings == null) ReaderUiState.Loading else state,
            settings = settings ?: ReaderSettings(),
            theme = theme,
            onBack = onBack,
            onSavePosition = viewModel::savePosition,
            onSettingsChange = viewModel::updateSettings,
            loadImage = viewModel::imageFile,
            onListen = onListen,
            bottomBar = bottomBar,
        )
    }
}

/** Status-bar and navigation-bar icons: dark on Paper and Sepia, light on Night. Back to normal when leaving. */
@Composable
internal fun ReaderSystemBars(night: Boolean) {
    val view = LocalView.current
    val systemDark = isSystemInDarkTheme()
    DisposableEffect(night, systemDark) {
        val window = (view.context as? Activity)?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.isAppearanceLightStatusBars = !night
        bars?.isAppearanceLightNavigationBars = !night
        onDispose {
            bars?.isAppearanceLightStatusBars = !systemDark
            bars?.isAppearanceLightNavigationBars = !systemDark
        }
    }
}

/**
 * Remembers the reading position across a change that re-flows the text (text size, the ¶ view).
 * [freeze] keeps the current sentence; the Reader scrolls it back to the top once the new layout is ready.
 */
private class PositionKeeper {
    /** The most recently measured position. Saving on close uses it, because by then the paragraphs may be gone. */
    var last: SentenceId? = null
    /** While set, the text is re-flowing: don't measure or save, and scroll back here when ready. */
    var frozenAt by mutableStateOf<SentenceId?>(null)

    fun freeze() {
        if (frozenAt == null) frozenAt = last
    }
}

/** The book's text, natively drawn: headings, paragraphs and scene breaks, in Reed's reading style. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    state: ReaderUiState,
    settings: ReaderSettings,
    theme: ReadingTheme,
    onBack: () -> Unit,
    onSavePosition: (bookId: String, position: SentenceId, progress: Float?) -> Unit,
    onSettingsChange: (ReaderSettings) -> Unit,
    loadImage: suspend (path: String) -> File?,
    /** Listen, from the page you're reading (its spine index; null if not known yet). */
    onListen: (sentence: SentenceId?, spineIndex: Int?) -> Unit = { _, _ -> },
    bottomBar: @Composable () -> Unit = {},
) {
    var showSentences by rememberSaveable { mutableStateOf(false) }
    var showContents by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val keeper = remember { PositionKeeper() }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val listState = rememberLazyListState()
    // A chapter picked in the Contents list, waiting to be scrolled to (belongs to this screen only)
    val jumpRequests = remember { mutableStateOf<JumpRequest?>(null) }
    val ready = state as? ReaderUiState.Ready
    val items = remember(ready?.chapters) { readerItems(ready?.chapters.orEmpty()) }

    // The chapter list: the book's own table of contents, or the spine if it has none
    val context = LocalContext.current
    val toc = remember(ready?.toc, ready?.chapters) {
        val own = ready?.toc.orEmpty()
        own.ifEmpty { TableOfContents.fromSpine(ready?.chapters.orEmpty()) { context.getString(R.string.reader_section, it) } }
    }
    val currentChapter by remember(items) { derivedStateOf { items.getOrNull(listState.firstVisibleItemIndex)?.chapter } }
    val currentEntry = currentChapter?.let { TableOfContents.current(toc, it) }
    // The chapter's name, shown the same way as in the Player: a page missing from the contents list but with a name
    // of its own (a Dedication page) uses that name; "10" becomes "Chapter 10"
    val numbered = rememberChapterNumbering()
    val currentTitle = currentChapter?.let { index ->
        val page = ready?.chapters?.firstOrNull { it.index == index }
        val ownName = page?.label?.takeIf { toc.none { e -> e.chapterIndex == index } && page.sentenceCount > 0 }
        (ownName ?: currentEntry?.title)?.let { ChapterTitles.display(it, numbered) }
    }

    // Opened from the Player: go to the chapter playing (once per request, so rotating doesn't jump again)
    var handledJump by rememberSaveable { mutableStateOf(0L) }
    val jumpTo = ready?.jumpTo
    LaunchedEffect(jumpTo) {
        if (jumpTo != null && jumpTo.request != handledJump) {
            handledJump = jumpTo.request
            jumpRequests.value = JumpRequest(jumpTo.chapter, jumpTo.sentence)
        }
    }
    val settingsLabel = stringResource(R.string.reader_settings)

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = ready?.title.orEmpty(),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        // Which chapter you're in, under the book title
                        if (currentTitle != null) {
                            Text(
                                text = currentTitle,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.reader_back))
                    }
                },
                actions = {
                    if (ready != null) {
                        IconButton(onClick = { onListen(keeper.last, keeper.last?.chapter ?: currentChapter) }) {
                            Icon(painterResource(R.drawable.ic_headphones), contentDescription = stringResource(R.string.listen))
                        }
                    }
                    if (ready != null) {
                        IconButton(onClick = { showSettings = true }) {
                            Text(
                                text = "Aa",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.semantics { contentDescription = settingsLabel },
                            )
                        }
                    }
                    if (ready != null && toc.isNotEmpty()) {
                        IconButton(onClick = { showContents = true }) {
                            Icon(painterResource(R.drawable.ic_toc), contentDescription = stringResource(R.string.reader_contents))
                        }
                    }
                    // Test-only tool: colour each sentence and show its ID, to check the sentence splitting by eye
                    if (BuildConfig.DEBUG && ready != null) {
                        IconToggleButton(checked = showSentences, onCheckedChange = { keeper.freeze(); showSentences = it }) {
                            Text(
                                text = "¶",
                                style = MaterialTheme.typography.titleLarge,
                                color = if (showSentences) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(4.dp),
                            )
                        }
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
        bottomBar = bottomBar, // the mini player, while a book's audio is loaded
    ) { innerPadding ->
        Box(Modifier.fillMaxSize().padding(innerPadding)) {
            when (state) {
                ReaderUiState.Loading -> Spinner(Modifier.align(Alignment.Center))
                ReaderUiState.CouldNotOpen -> CouldNotOpen(onBack, Modifier.align(Alignment.Center))
                is ReaderUiState.Ready -> BookText(
                    state = state,
                    items = items,
                    listState = listState,
                    showSentences = showSentences,
                    textSizeSp = settings.textSizeSp,
                    keeper = keeper,
                    loadImage = loadImage,
                    onSavePosition = onSavePosition,
                    jumpRequests = jumpRequests,
                )
            }
        }
    }

    if (showSettings && ready != null) {
        ReadingSettingsSheet(
            settings = settings,
            theme = theme,
            onTextSizeStep = { step ->
                val next = settings.withTextSizeStep(step)
                if (next != settings) {
                    keeper.freeze() // stay on the same sentence while the text re-flows
                    onSettingsChange(next)
                }
            },
            onTheme = { onSettingsChange(settings.copy(theme = it)) },
            onDismiss = { showSettings = false },
        )
    }

    if (showContents && ready != null) {
        ContentsSheet(
            entries = toc,
            current = currentEntry,
            onPick = { entry ->
                showContents = false
                jumpRequests.value = JumpRequest(entry.chapterIndex)
            },
            onDismiss = { showContents = false },
        )
    }
}

/**
 * "Please scroll to this chapter", or exactly to [sentence] if given (a new object each time, so tapping the same chapter
 * twice still works).
 */
private class JumpRequest(val chapter: Int, val sentence: SentenceId? = null)

/** One row of the Reader's list. */
private sealed interface ReaderItem {
    val key: String
    val chapter: Int

    /** A chapter name from the table of contents, used only when the chapter has no heading of its own. */
    data class ChapterTitle(override val chapter: Int, val title: String) : ReaderItem {
        override val key get() = "t$chapter"
    }

    /** @param headingIcon a picture right next to a heading at the start of a chapter (a chapter icon) */
    data class TextBlock(
        override val chapter: Int,
        val index: Int,
        val block: Block,
        val firstInChapter: Boolean,
        val headingIcon: Boolean = false,
    ) : ReaderItem {
        override val key get() = "b$chapter-$index"
    }
}

private fun readerItems(chapters: List<Chapter>): List<ReaderItem> = buildList {
    for (chapter in chapters) {
        if (chapter.blocks.isEmpty()) continue // title pictures etc.: nothing to show until images arrive
        val hasOwnHeading = chapter.blocks.take(3).any { it is Block.Heading }
        val title = chapter.title
        if (!hasOwnHeading && title != null) add(ReaderItem.ChapterTitle(chapter.index, title))
        chapter.blocks.forEachIndexed { i, block ->
            val nextToHeading = block is Block.Image && i < 4 &&
                (chapter.blocks.getOrNull(i - 1) is Block.Heading || chapter.blocks.getOrNull(i + 1) is Block.Heading)
            add(ReaderItem.TextBlock(chapter.index, i, block, firstInChapter = i == 0 && (hasOwnHeading || title == null), headingIcon = nextToHeading))
        }
    }
}

/**
 * Space above each row. Kept in ONE place because the position maths needs to know it exactly
 * (to tell how far into a paragraph's text the top of the screen is).
 */
private fun ReaderItem.topSpace(isFirstRow: Boolean): Dp {
    val space = when (this) {
        is ReaderItem.ChapterTitle -> if (chapter > 0) 48 else 24
        is ReaderItem.TextBlock -> {
            val chapterStart = firstInChapter && chapter > 0
            when (block) {
                is Block.Heading -> if (chapterStart) 48 else 24
                is Block.Paragraph -> if (chapterStart) 40 else 0
                Block.SceneBreak -> 0
                is Block.Image -> if (chapterStart) 48 else if (headingIcon || block.isIcon) 12 else 8
            }
        }
    }
    return (space + if (isFirstRow) 8 else 0).dp
}

@OptIn(FlowPreview::class)
@Composable
private fun BookText(
    state: ReaderUiState.Ready,
    items: List<ReaderItem>,
    listState: LazyListState,
    showSentences: Boolean,
    textSizeSp: Int,
    keeper: PositionKeeper,
    loadImage: suspend (path: String) -> File?,
    onSavePosition: (bookId: String, position: SentenceId, progress: Float?) -> Unit,
    jumpRequests: MutableState<JumpRequest?>,
) {
    val density = LocalDensity.current
    // Identifies the current text layout. Paragraph layouts made before a size (or ¶) change carry the old key
    // and are ignored, so positions are only ever measured on the new layout.
    val styleKey = textSizeSp to showSentences
    // The latest layout of every paragraph currently on screen (by row key)
    val displayed = remember { mutableStateMapOf<String, DisplayedText>() }
    // Has the saved position been restored yet (or the chapter from the Player been reached)? Until then nothing is
    // saved, or it would overwrite the bookmark with wherever the text happens to be while it loads
    var restored by rememberSaveable(state.bookId) { mutableStateOf(state.bookmark == null && state.jumpTo == null) }

    // Always use the LATEST rows (more chapters keep arriving while the book loads), never the ones from
    // when these functions were first created
    val currentItems by rememberUpdatedState(items)

    fun topSpacePx(index: Int): Float = with(density) { currentItems[index].topSpace(index == 0).toPx() }

    /** The reading position right now: the first sentence that starts on screen. */
    fun currentPosition(): SentenceId? {
        for (visible in listState.layoutInfo.visibleItemsInfo) {
            if (visible.offset + visible.size <= 0) continue // completely above the top edge
            val row = currentItems.getOrNull(visible.index) as? ReaderItem.TextBlock ?: continue
            val sentences = row.block.sentencesOrEmpty
            if (sentences.isEmpty()) continue
            val shown = displayed[row.key]?.takeIf { it.styleKey == styleKey } ?: continue
            // How far into this paragraph's text the top of the screen is
            val y = -visible.offset - topSpacePx(visible.index)
            val line = if (y <= 0f) 0 else shown.layout.getLineForVerticalPosition(y)
            val k = TopSentence.pick(shown.sentenceStarts, shown.layout.getLineStart(line))
            return sentences[k].id
        }
        return null
    }

    val latestState by rememberUpdatedState(state)
    fun save(position: SentenceId) {
        if (keeper.frozenAt != null) return // the text is re-flowing: this isn't a real position
        val s = latestState
        val progress = when {
            s.loadingMore -> null // total not known yet: keep the old progress
            !listState.canScrollForward -> 1f // scrolled to the very end: finished
            else -> BookProgress.fraction(s.chapters.map { it.sentenceCount }, position)
        }
        onSavePosition(s.bookId, position, progress)
    }

    /** Scrolls so that [id]'s first line is at the top of the screen. False if that sentence isn't loaded (yet). */
    suspend fun scrollTo(id: SentenceId): Boolean {
        val index = items.indexOfFirst { it is ReaderItem.TextBlock && it.chapter == id.chapter && it.block.sentencesOrEmpty.any { s -> s.id == id } }
        if (index < 0) return false
        val row = items[index] as ReaderItem.TextBlock
        val k = row.block.sentencesOrEmpty.indexOfFirst { it.id == id }
        listState.scrollToItem(index)
        if (k == 0) return true // the paragraph's first sentence: show the whole paragraph, with its space above
        val shown = withTimeoutOrNull(2_000) {
            snapshotFlow { displayed[row.key]?.takeIf { it.styleKey == styleKey } }.filterNotNull().first()
        } ?: return true
        val lineTop = shown.layout.getLineTop(shown.layout.getLineForOffset(shown.sentenceStarts[k]))
        // Round UP, so measuring again lands on this same line, never the one above
        listState.scrollToItem(index, ceil(topSpacePx(index) + lineTop).toInt())
        return true
    }

    // Open where you left off: wait until the bookmark's chapter has loaded, then jump there
    LaunchedEffect(items, state.loadingMore, restored) {
        if (restored) return@LaunchedEffect
        val bookmark = state.bookmark ?: run {
            if (state.jumpTo == null) restored = true // else: done when the jump below has happened
            return@LaunchedEffect
        }
        if (scrollTo(bookmark) || !state.loadingMore) restored = true // not found even when fully loaded: start at the top
    }

    // A chapter picked in the Contents list: jump to its first row (picture-only chapters: the next one with text)
    val jump = jumpRequests.value
    LaunchedEffect(jump, items) {
        if (jump == null) return@LaunchedEffect
        if (jump.sentence != null) {
            // The sentence being spoken (from the Listen view or the Player): its line at the top of the screen
            if (scrollTo(jump.sentence)) {
                jumpRequests.value = null
                restored = true
            }
            return@LaunchedEffect // else: not loaded yet; this runs again when more chapters arrive
        }
        val index = items.indexOfFirst { it.chapter >= jump.chapter }
        if (index >= 0) {
            listState.scrollToItem(index)
            jumpRequests.value = null
            restored = true
        } // else: that chapter hasn't loaded yet; this runs again when more chapters arrive
    }

    // Measure the position whenever the scroll or the paragraphs on screen change (cheap), and keep the latest.
    // Save it to the database once the scrolling has settled for a second.
    LaunchedEffect(listState, restored) {
        if (!restored) return@LaunchedEffect
        snapshotFlow { if (keeper.frozenAt != null) null else currentPosition() }
            .filterNotNull()
            .onEach { keeper.last = it }
            .debounce(1_000)
            .collect { save(it) }
    }
    // …and save straight away when the app goes to the background or the Reader closes
    fun saveLatest() {
        if (restored) (keeper.frozenAt ?: keeper.last)?.let { position ->
            keeper.frozenAt = null
            save(position)
        }
    }

    // After a text-size (or ¶) change: once the new layout is ready, put the same sentence back at the top
    LaunchedEffect(styleKey) {
        val anchor = keeper.frozenAt ?: return@LaunchedEffect
        scrollTo(anchor)
        keeper.frozenAt = null
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { saveLatest() }
    DisposableEffect(Unit) { onDispose { saveLatest() } }

    if (items.isEmpty() && !state.loadingMore) {
        Text(
            text = stringResource(R.string.reader_no_text),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(32.dp),
        )
        return
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            // Hidden until the saved position is in place, so the first page never flashes
            modifier = Modifier.fillMaxSize().alpha(if (restored) 1f else 0f),
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(bottom = 48.dp),
        ) {
            itemsIndexed(items, key = { _, item -> item.key }) { index, item ->
                // At most ~640 dp wide, so lines stay comfortable to read on tablets
                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 24.dp)) {
                    Spacer(Modifier.height(item.topSpace(index == 0)))
                    when {
                        item is ReaderItem.ChapterTitle -> ChapterTitleText(item.title, textSizeSp)
                        item is ReaderItem.TextBlock && item.block is Block.Image -> ImageBlock(item.block, item.headingIcon, loadImage)
                        item is ReaderItem.TextBlock -> {
                            BlockText(item.block, showSentences, textSizeSp, styleKey) { displayed[item.key] = it }
                            DisposableEffect(item.key) { onDispose { displayed.remove(item.key) } }
                        }
                    }
                }
            }
            if (state.loadingMore) {
                item(key = "loading") { Spinner(Modifier.padding(24.dp)) }
            }
        }
        if (!restored) Spinner(Modifier.align(Alignment.Center))
    }
}

/** The chapter list, as a sheet sliding up from the bottom. The current chapter is highlighted. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContentsSheet(entries: List<TocEntry>, current: TocEntry?, onPick: (TocEntry) -> Unit, onDismiss: () -> Unit) {
    val currentIndex = entries.indexOf(current)
    val sheetState = rememberModalBottomSheetState()
    // Open the list scrolled so the current chapter is visible (a couple of entries above it show too)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (currentIndex - 2).coerceAtLeast(0))
    val currentLabel = stringResource(R.string.reader_current_chapter)
    val numbered = rememberChapterNumbering()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Text(
            text = stringResource(R.string.reader_contents),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
            itemsIndexed(entries) { index, entry ->
                val isCurrent = index == currentIndex
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onPick(entry) }
                        .semantics { if (isCurrent) stateDescription = currentLabel }
                        .padding(start = 24.dp + 16.dp * entry.depth, end = 24.dp, top = 14.dp, bottom = 14.dp),
                ) {
                    Text(
                        text = (if (isCurrent) "•  " else "") + ChapterTitles.display(entry.title, numbered),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun Spinner(modifier: Modifier = Modifier) {
    CircularProgressIndicator(modifier = modifier, color = MaterialTheme.colorScheme.primary, strokeWidth = 3.dp)
}

@Composable
private fun CouldNotOpen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.reader_could_not_open),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = stringResource(R.string.reader_could_not_open_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = onBack) { Text(stringResource(R.string.reader_back)) }
    }
}
