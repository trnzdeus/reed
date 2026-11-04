package com.trnzdeus.reed.reader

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
    viewModel: ReaderViewModel = viewModel(factory = ReaderViewModel.Factory),
) {
    LaunchedEffect(bookId) { viewModel.open(bookId) }
    DisposableEffect(viewModel) { onDispose { viewModel.close() } }
    val state by viewModel.state.collectAsStateWithLifecycle()
    ReaderScreen(state = state, onBack = onBack, onSavePosition = viewModel::savePosition)
}

/** The book's text, natively drawn: headings, paragraphs and scene breaks, in Reed's reading style. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    state: ReaderUiState,
    onBack: () -> Unit,
    onSavePosition: (bookId: String, position: SentenceId, progress: Float?) -> Unit,
) {
    var showSentences by rememberSaveable { mutableStateOf(false) }
    var showContents by rememberSaveable { mutableStateOf(false) }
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
                        if (currentEntry != null) {
                            Text(
                                text = currentEntry.title,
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
                    if (ready != null && toc.isNotEmpty()) {
                        IconButton(onClick = { showContents = true }) {
                            Icon(painterResource(R.drawable.ic_toc), contentDescription = stringResource(R.string.reader_contents))
                        }
                    }
                    // Test-only tool: colour each sentence and show its ID, to check the sentence splitting by eye
                    if (BuildConfig.DEBUG && ready != null) {
                        IconToggleButton(checked = showSentences, onCheckedChange = { showSentences = it }) {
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
                    onSavePosition = onSavePosition,
                    jumpRequests = jumpRequests,
                )
            }
        }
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

/** "Please scroll to this chapter" (a new object each time, so tapping the same chapter twice still works). */
private class JumpRequest(val chapter: Int)

/** One row of the Reader's list. */
private sealed interface ReaderItem {
    val key: String
    val chapter: Int

    /** A chapter name from the table of contents, used only when the chapter has no heading of its own. */
    data class ChapterTitle(override val chapter: Int, val title: String) : ReaderItem {
        override val key get() = "t$chapter"
    }

    data class TextBlock(override val chapter: Int, val index: Int, val block: Block, val firstInChapter: Boolean) : ReaderItem {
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
            add(ReaderItem.TextBlock(chapter.index, i, block, firstInChapter = i == 0 && (hasOwnHeading || title == null)))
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
    onSavePosition: (bookId: String, position: SentenceId, progress: Float?) -> Unit,
    jumpRequests: MutableState<JumpRequest?>,
) {
    val density = LocalDensity.current
    // The latest layout of every paragraph currently on screen (by row key)
    val displayed = remember { mutableStateMapOf<String, DisplayedText>() }
    // Has the saved position been restored yet? Until then nothing is saved (or it would overwrite the bookmark)
    var restored by rememberSaveable(state.bookId) { mutableStateOf(state.bookmark == null) }

    // Always use the LATEST rows (more chapters keep arriving while the book loads), never the ones from
    // when these functions were first created
    val currentItems by rememberUpdatedState(items)
    // The most recently measured position. Saving on close uses it, because by then the paragraphs may be gone.
    val lastPosition = remember { arrayOfNulls<SentenceId>(1) }

    fun topSpacePx(index: Int): Float = with(density) { currentItems[index].topSpace(index == 0).toPx() }

    /** The reading position right now: the first sentence that starts on screen. */
    fun currentPosition(): SentenceId? {
        for (visible in listState.layoutInfo.visibleItemsInfo) {
            if (visible.offset + visible.size <= 0) continue // completely above the top edge
            val row = currentItems.getOrNull(visible.index) as? ReaderItem.TextBlock ?: continue
            val sentences = row.block.sentencesOrEmpty
            if (sentences.isEmpty()) continue
            val shown = displayed[row.key] ?: continue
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
        val shown = withTimeoutOrNull(2_000) { snapshotFlow { displayed[row.key] }.filterNotNull().first() } ?: return true
        val lineTop = shown.layout.getLineTop(shown.layout.getLineForOffset(shown.sentenceStarts[k]))
        // Round UP, so measuring again lands on this same line, never the one above
        listState.scrollToItem(index, ceil(topSpacePx(index) + lineTop).toInt())
        return true
    }

    // Open where you left off: wait until the bookmark's chapter has loaded, then jump there
    LaunchedEffect(items, state.loadingMore, restored) {
        if (restored) return@LaunchedEffect
        val bookmark = state.bookmark ?: run { restored = true; return@LaunchedEffect }
        if (scrollTo(bookmark) || !state.loadingMore) restored = true // not found even when fully loaded: start at the top
    }

    // A chapter picked in the Contents list: jump to its first row (picture-only chapters: the next one with text)
    val jump = jumpRequests.value
    LaunchedEffect(jump, items) {
        if (jump == null) return@LaunchedEffect
        val index = items.indexOfFirst { it.chapter >= jump.chapter }
        if (index >= 0) {
            listState.scrollToItem(index)
            jumpRequests.value = null
        } // else: that chapter hasn't loaded yet; this runs again when more chapters arrive
    }

    // Measure the position whenever the scroll or the paragraphs on screen change (cheap), and keep the latest.
    // Save it to the database once the scrolling has settled for a second.
    LaunchedEffect(listState, restored) {
        if (!restored) return@LaunchedEffect
        snapshotFlow { currentPosition() }
            .filterNotNull()
            .onEach { lastPosition[0] = it }
            .debounce(1_000)
            .collect { save(it) }
    }
    // …and save straight away when the app goes to the background or the Reader closes
    fun saveLatest() {
        if (restored) lastPosition[0]?.let(::save)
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
                    when (item) {
                        is ReaderItem.ChapterTitle -> ChapterTitleText(item.title)
                        is ReaderItem.TextBlock -> {
                            BlockText(item.block, showSentences) { displayed[item.key] = it }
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
                        text = (if (isCurrent) "•  " else "") + entry.title,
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
