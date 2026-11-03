package com.trnzdeus.reed.reader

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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.trnzdeus.reed.BuildConfig
import com.trnzdeus.reed.R
import com.trnzdeus.reed.epub.Block
import com.trnzdeus.reed.epub.Chapter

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
    ReaderScreen(state = state, onBack = onBack)
}

/** The book's text, natively drawn: headings, paragraphs and scene breaks, in Reed's reading style. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(state: ReaderUiState, onBack: () -> Unit) {
    var showSentences by rememberSaveable { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = (state as? ReaderUiState.Ready)?.title.orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.reader_back))
                    }
                },
                actions = {
                    // Test-only tool: colour each sentence and show its ID, to check the sentence splitting by eye
                    if (BuildConfig.DEBUG && state is ReaderUiState.Ready) {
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
                ReaderUiState.Loading -> CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = MaterialTheme.colorScheme.primary,
                )
                ReaderUiState.CouldNotOpen -> CouldNotOpen(onBack, Modifier.align(Alignment.Center))
                is ReaderUiState.Ready -> BookText(state, showSentences)
            }
        }
    }
}

/** One row of the Reader's list. */
private sealed interface ReaderItem {
    val key: String

    /** A chapter name from the table of contents, used only when the chapter has no heading of its own. */
    data class ChapterTitle(val chapter: Int, val title: String) : ReaderItem {
        override val key get() = "t$chapter"
    }

    data class TextBlock(val chapter: Int, val index: Int, val block: Block, val firstInChapter: Boolean) : ReaderItem {
        override val key get() = "b$chapter-$index"
    }
}

private fun readerItems(chapters: List<Chapter>): List<ReaderItem> = buildList {
    for (chapter in chapters) {
        if (chapter.blocks.isEmpty()) continue // title pictures etc.: nothing to show until images arrive
        val hasOwnHeading = chapter.blocks.take(3).any { it is Block.Heading }
        if (!hasOwnHeading && chapter.title != null) add(ReaderItem.ChapterTitle(chapter.index, chapter.title!!))
        chapter.blocks.forEachIndexed { i, block ->
            add(ReaderItem.TextBlock(chapter.index, i, block, firstInChapter = i == 0 && (hasOwnHeading || chapter.title == null)))
        }
    }
}

@Composable
private fun BookText(state: ReaderUiState.Ready, showSentences: Boolean) {
    val items = remember(state.chapters) { readerItems(state.chapters) }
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
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(top = 8.dp, bottom = 48.dp),
    ) {
        items(items, key = { it.key }) { item ->
            // At most ~640 dp wide, so lines stay comfortable to read on tablets
            Box(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 24.dp)) {
                when (item) {
                    is ReaderItem.ChapterTitle -> ChapterTitleText(item.title, topSpace = item.chapter > 0)
                    is ReaderItem.TextBlock -> BlockText(item.block, showSentences, chapterStart = item.firstInChapter && item.chapter > 0)
                }
            }
        }
        if (state.loadingMore) {
            item(key = "loading") {
                CircularProgressIndicator(
                    modifier = Modifier.padding(24.dp),
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidth = 2.dp,
                )
            }
        }
    }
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
