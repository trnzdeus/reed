package com.trnzdeus.reed.listen

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.trnzdeus.reed.R
import com.trnzdeus.reed.audio.BookChapters
import com.trnzdeus.reed.audio.PlayerState
import com.trnzdeus.reed.audio.ReedAudioPlayer
import com.trnzdeus.reed.audio.sync.PositionPredictor
import com.trnzdeus.reed.audio.sync.SyncStatus
import com.trnzdeus.reed.data.ReaderSettings
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.epub.Block
import com.trnzdeus.reed.epub.TextStyle as BookTextStyle
import com.trnzdeus.reed.epub.sentencesOrEmpty
import com.trnzdeus.reed.player.MiniPlayer
import com.trnzdeus.reed.player.SyncLine
import com.trnzdeus.reed.player.rememberChapterNumbering
import com.trnzdeus.reed.reader.ImageBlock
import com.trnzdeus.reed.reader.ReaderSystemBars
import com.trnzdeus.reed.reader.headingStyle
import com.trnzdeus.reed.reader.paragraphStyle
import com.trnzdeus.reed.ui.theme.readingColorScheme
import kotlin.math.abs

/** Connects the Listen view to the audio player. */
@Composable
fun ListenRoute(
    player: ReedAudioPlayer,
    onBack: () -> Unit,
    /** The Reader, at the sentence being spoken. */
    onRead: () -> Unit,
    onOpenPlayer: () -> Unit,
    viewModel: ListenViewModel = viewModel(factory = ListenViewModel.Factory),
) {
    // The player's state changes 10× a second (its position). Only the frame-by-frame highlight and the small play bar
    // read it directly; the rest of the screen uses [view], which changes only with the chapter, sync or play/pause,
    // so the page isn't rebuilt 10× a second
    val live = player.state.collectAsStateWithLifecycle()
    val view by remember { derivedStateOf { ListenView.of(live.value) } }
    val content by viewModel.content.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    // While this view shows, the player reports its position 10× a second (fresher corrections for the prediction)
    DisposableEffect(player) {
        player.followClosely(true)
        onDispose { player.followClosely(false) }
    }

    // The audio chapter playing: show its text (again when its sync finishes, to load the map)
    val audioChapter = view.audioChapter
    val chapter = view.chapter
    val synced = view.sync is SyncStatus.Synced
    LaunchedEffect(view.bookId, audioChapter, chapter, synced) {
        val bookId = view.bookId ?: return@LaunchedEffect
        if (audioChapter != null && chapter != null) viewModel.show(bookId, audioChapter, chapter, synced)
    }

    val theme = settings?.theme ?: if (isSystemInDarkTheme()) ReadingTheme.NIGHT else ReadingTheme.PAPER
    MaterialTheme(colorScheme = readingColorScheme(theme)) {
        ReaderSystemBars(night = theme == ReadingTheme.NIGHT)
        ListenScreen(
            view = view,
            live = live,
            content = content,
            settings = settings ?: ReaderSettings(),
            onBack = onBack,
            onRead = onRead,
            onOpenPlayer = onOpenPlayer,
            onPlayPause = player::playPause,
            onPlayFrom = player::playFrom,
            onSpoken = { bookId, sentence, now -> viewModel.saveBookmark(bookId, sentence, now) },
            loadImage = viewModel::imageFile,
        )
    }
}

/** What the Listen view's page depends on: changes with the chapter, its sync or play/pause, not with the clock. */
data class ListenView(
    val bookId: String?,
    val isLoaded: Boolean,
    val isPlaying: Boolean,
    val audioChapter: Int?,
    val chapter: com.trnzdeus.reed.data.BookChapter?,
    val sync: SyncStatus?,
) {
    companion object {
        fun of(s: PlayerState) = ListenView(
            s.bookId, s.isLoaded, s.isPlaying, s.currentChapterIndex, s.currentChapterIndex?.let(s.chapters::getOrNull), s.sync,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListenScreen(
    view: ListenView,
    /** The player's state as it changes (10× a second); read only where the clock matters. */
    live: State<PlayerState>,
    content: ListenContent,
    settings: ReaderSettings,
    onBack: () -> Unit,
    onRead: () -> Unit,
    onOpenPlayer: () -> Unit,
    onPlayPause: () -> Unit,
    onPlayFrom: (positionMs: Long) -> Unit,
    onSpoken: (bookId: String, sentence: com.trnzdeus.reed.epub.SentenceId, now: Boolean) -> Unit,
    loadImage: suspend (bookId: String, path: String) -> java.io.File?,
) {
    val numbered = rememberChapterNumbering()
    val title = view.audioChapter?.let { i -> view.chapter?.let { BookChapters.name(it, i, numbered) } }.orEmpty()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.listen_back))
                    }
                },
                actions = {
                    IconButton(onClick = onRead) {
                        Icon(painterResource(R.drawable.ic_menu_book), contentDescription = stringResource(R.string.player_read))
                    }
                },
            )
        },
        // The play bar shows the time, so it alone follows the clock, and only once per second shown (it shows whole
        // seconds, so redrawing it for every report would be wasted work)
        bottomBar = {
            val bar by remember(live) {
                derivedStateOf { live.value.let { it.copy(positionMs = it.positionMs / 1000 * 1000, positionAtNanos = 0) } }
            }
            if (view.isLoaded) MiniPlayer(bar, onPlayPause = onPlayPause, onOpen = onOpenPlayer)
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (content) {
                ListenContent.Loading -> Message(stringResource(R.string.listen_loading))
                ListenContent.NoText -> Message(stringResource(R.string.listen_no_text))
                ListenContent.CouldNotOpen -> Message(stringResource(R.string.reader_could_not_open))
                is ListenContent.Text -> ListenText(view, live, content, settings.textSizeSp + 2, onPlayFrom, onSpoken, loadImage)
            }
        }
    }
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/** How a row is drawn: all of it already spoken, sentence k of it being spoken (k ≥ 0), or not reached yet. */
private const val NOT_YET = -1
private const val ALL_SPOKEN = Int.MAX_VALUE

private fun markFor(row: Int, place: Pair<Int, Int>?): Int = when {
    place == null -> NOT_YET
    row < place.first -> ALL_SPOKEN
    row == place.first -> place.second
    else -> NOT_YET
}

@Composable
private fun ListenText(
    view: ListenView,
    live: State<PlayerState>,
    content: ListenContent.Text,
    textSizeSp: Int,
    onPlayFrom: (Long) -> Unit,
    onSpoken: (String, com.trnzdeus.reed.epub.SentenceId, Boolean) -> Unit,
    loadImage: suspend (String, String) -> java.io.File?,
) {
    val listState = rememberLazyListState()
    val timeline = content.timeline

    // ---- Which sentence is being spoken: worked out every screen frame while playing ----
    val predictor = remember { PositionPredictor() }
    var spoken by remember(content) { mutableIntStateOf(-1) } // index in the timeline, −1 = none
    LaunchedEffect(content, view.isPlaying) {
        if (timeline.isEmpty) return@LaunchedEffect
        fun update(nowNanos: Long) {
            val s = live.value
            predictor.report(s.positionMs, s.positionAtNanos, s.speed, s.isPlaying && !s.isBuffering)
            val i = timeline.indexAt(predictor.predict(nowNanos))
            if (i != spoken) spoken = i // only a CHANGE redraws anything
        }
        if (view.isPlaying) {
            while (true) withFrameNanos(::update) // every screen frame
        } else {
            // Paused: only when the position changes (a seek, a tap on a sentence)
            snapshotFlow { live.value.positionMs }.collect { update(System.nanoTime()) }
        }
    }
    val spokenId = if (spoken >= 0) timeline.idAt(spoken) else null
    val place = spokenId?.let(content.where::get) // row, sentence in the row
    // The same, as a State the rows read only while PAINTING: a new sentence repaints them, nothing is rebuilt or re-measured
    val placeState = rememberUpdatedState(place)

    // The shared bookmark follows the narrator (at most every 5 s), and the latest is kept when leaving
    val latestSpoken by rememberUpdatedState(spokenId)
    LaunchedEffect(spokenId) { spokenId?.let { onSpoken(content.bookId, it, false) } }
    DisposableEffect(content.bookId) { onDispose { latestSpoken?.let { onSpoken(content.bookId, it, true) } } }

    // ---- Following: keep the spoken sentence centred, until you scroll by hand ----
    var following by remember { mutableStateOf(true) }
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { if (it is DragInteraction.Start) following = false }
    }
    val layouts = remember(content) { HashMap<Int, TextLayoutResult>() }
    LaunchedEffect(place, following) {
        val (row, k) = place ?: return@LaunchedEffect
        if (following) centre(listState, layouts, content, row, k)
    }

    Column(Modifier.fillMaxSize()) {
        // Not synced yet: say so; the text is there to read, without highlighting, until the sync is ready
        if (timeline.isEmpty) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                SyncLine(view.sync)
                Text(stringResource(R.string.listen_chapter_level), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val half = maxHeight / 2
            LazyColumn(
                state = listState,
                // Room above the first and below the last sentence, so even those can sit in the middle
                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = half * 0.8f, bottom = half),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(content.items, key = { _, item -> item.key }) { row, item ->
                    Box(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                        ListenBlock(
                            item = item,
                            mark = { markFor(row, placeState.value) },
                            textSizeSp = textSizeSp,
                            onLayout = { layouts[row] = it },
                            onTapSentence = { k ->
                                val id = item.block.sentencesOrEmpty.getOrNull(k)?.id
                                val start = id?.let(timeline::startOf)
                                if (start != null) {
                                    following = true
                                    onPlayFrom(start)
                                }
                            },
                            loadImage = { path -> loadImage(content.bookId, path) },
                        )
                    }
                }
            }

            // Scrolled away by hand: a button back to the narrator (the arrow points to where they are)
            val first = listState.firstVisibleItemIndex
            if (!following && place != null) {
                val above = place.first < first
                ExtendedFloatingActionButton(
                    onClick = { following = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    icon = {
                        Icon(painterResource(R.drawable.ic_expand_more), contentDescription = null,
                            modifier = Modifier.size(20.dp).rotate(if (above) 180f else 0f))
                    },
                    text = { Text(stringResource(R.string.listen_back_to_current)) },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
                )
            }
        }
    }
}

/**
 * Scrolls so that sentence [k] of row [row] is in the middle of the screen: an eased glide when it's near (the usual
 * case, the next sentence), a jump when it's far away (after a seek). A newer sentence cancels a glide still running
 * (this runs inside a LaunchedEffect keyed by the sentence), so at 3× the glides never queue up.
 */
private suspend fun centre(listState: LazyListState, layouts: Map<Int, TextLayoutResult>, content: ListenContent.Text, row: Int, k: Int) {
    fun delta(): Float? {
        val info = listState.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == row } ?: return null
        val layout = layouts[row]
        val sentence = content.items[row].block.sentencesOrEmpty.getOrNull(k)
        val middle = if (layout != null && sentence != null && sentence.end <= layout.layoutInput.text.length) {
            val top = layout.getLineTop(layout.getLineForOffset(sentence.start))
            val bottom = layout.getLineBottom(layout.getLineForOffset((sentence.end - 1).coerceAtLeast(sentence.start)))
            // A very long sentence: keep its first lines in view rather than its middle
            minOf((top + bottom) / 2, top + (info.viewportEndOffset - info.viewportStartOffset) / 3f)
        } else {
            item.size / 2f
        }
        val centre = (info.viewportStartOffset + info.viewportEndOffset) / 2f
        return item.offset + middle - centre
    }
    val viewport = listState.layoutInfo.let { it.viewportEndOffset - it.viewportStartOffset }
    val d = delta()
    if (d == null || abs(d) > viewport * 1.5f) {
        // Far away: jump there, then fine-tune once it's laid out
        listState.scrollToItem(row)
        withFrameNanos { }
        delta()?.let { listState.scrollBy(it) }
    } else if (abs(d) > 1f) {
        listState.animateScrollBy(d, tween(durationMillis = 450, easing = FastOutSlowInEasing))
    }
}

/** One row: a heading or paragraph (sentences marked as spoken / being spoken / to come), a scene break or a picture. */
@Composable
private fun ListenBlock(
    item: ListenItem,
    mark: () -> Int,
    textSizeSp: Int,
    onLayout: (TextLayoutResult) -> Unit,
    onTapSentence: (Int) -> Unit,
    loadImage: suspend (String) -> java.io.File?,
) {
    when (val block = item.block) {
        is Block.Heading -> SpokenText(block.text, block.styles, block.sentences, mark, headingStyle(block.level, textSizeSp),
            TextAlign.Center, bottomDp = 18, onLayout, onTapSentence)
        is Block.Paragraph -> SpokenText(block.text, block.styles, block.sentences, mark, paragraphStyle(textSizeSp),
            TextAlign.Start, bottomDp = (textSizeSp * 0.8f).toInt(), onLayout, onTapSentence)
        is Block.Image -> Box(Modifier.padding(bottom = 16.dp)) { ImageBlock(block, headingIcon = item.headingIcon, loadFile = loadImage) }
        Block.SceneBreak -> Text(
            stringResource(R.string.reader_scene_break),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
        )
    }
}

/**
 * A heading or paragraph. Its text never changes as the narrator moves on: the marks are only PAINTED over it, so a new
 * sentence costs a repaint, not a rebuild and re-measure of the paragraph (that kept the main thread busy at 3×):
 * - behind the spoken sentence: a soft tint of the accent colour;
 * - over the sentences already spoken: the page colour at 50%, which dims the letters (the page around them is that
 *   colour already, so it doesn't change);
 * - over the spoken sentence: the accent colour, blended "lighten" on light pages (dark letters take the lighter
 *   oxblood, the light page stays) or "darken" on Night (the reverse), so only the letters change colour.
 * No extra drawing layer is needed for any of this (that made it slower).
 */
@Composable
private fun SpokenText(
    text: String,
    styles: List<com.trnzdeus.reed.epub.StyleSpan>,
    sentences: List<com.trnzdeus.reed.epub.Sentence>,
    mark: () -> Int,
    style: androidx.compose.ui.text.TextStyle,
    align: TextAlign,
    bottomDp: Int,
    onLayout: (TextLayoutResult) -> Unit,
    onTapSentence: (Int) -> Unit,
) {
    val ink = MaterialTheme.colorScheme.onBackground
    val page = MaterialTheme.colorScheme.background
    val accent = MaterialTheme.colorScheme.primary
    val night = page.luminance() < 0.5f
    // On Night the accent is cream like the text, so the tint carries the highlight: a little stronger there
    val tint = accent.copy(alpha = if (night) 0.18f else 0.12f)
    val wash = page.copy(alpha = 0.5f)
    val accentBlend = if (night) BlendMode.Darken else BlendMode.Lighten
    val shown = remember(text, styles) {
        buildAnnotatedString {
            append(text)
            styles.forEach {
                addStyle(
                    when (it.style) {
                        BookTextStyle.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
                        BookTextStyle.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
                    },
                    it.start, it.end,
                )
            }
        }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val paths = remember { MarkPaths() }
    Text(
        text = shown,
        style = style,
        color = ink,
        textAlign = align,
        onTextLayout = { layout = it; onLayout(it) },
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = bottomDp.dp)
            .drawBehind {
                val l = layout ?: return@drawBehind
                paths.update(l, sentences, mark())
                paths.spoken?.let { drawPath(it, tint) }
            }
            .drawWithContent {
                drawContent()
                val l = layout ?: return@drawWithContent
                paths.update(l, sentences, mark())
                paths.before?.let { drawPath(it, wash) }
                paths.spoken?.let { drawPath(it, accent, blendMode = accentBlend) }
            }
            .pointerInput(sentences) {
                detectTapGestures { position ->
                    val l = layout ?: return@detectTapGestures
                    val offset = l.getOffsetForPosition(position)
                    val k = sentences.indexOfLast { it.start <= offset }
                    if (k >= 0) onTapSentence(k)
                }
            },
    )
}

/** The shapes of a paragraph's marks, worked out once per layout and mark (not on every repaint). */
private class MarkPaths {
    private var layout: TextLayoutResult? = null
    private var mark = NOT_YET - 1
    var before: Path? = null
        private set
    var spoken: Path? = null
        private set

    fun update(l: TextLayoutResult, sentences: List<com.trnzdeus.reed.epub.Sentence>, m: Int) {
        if (l === layout && m == mark) return
        layout = l
        mark = m
        val length = l.layoutInput.text.length
        before = null
        spoken = null
        when {
            m == ALL_SPOKEN -> before = l.getPathForRange(0, length)
            m >= 0 && m < sentences.size -> {
                val s = sentences[m]
                if (s.start > 0) before = l.getPathForRange(0, s.start.coerceAtMost(length))
                spoken = l.getPathForRange(s.start.coerceAtMost(length), s.end.coerceAtMost(length))
            }
        }
    }
}
