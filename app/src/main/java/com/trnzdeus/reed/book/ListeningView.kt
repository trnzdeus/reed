package com.trnzdeus.reed.book

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.audio.BookChapters
import com.trnzdeus.reed.audio.PlayerState
import com.trnzdeus.reed.audio.ReedAudioPlayer
import com.trnzdeus.reed.data.AudioBookmark
import com.trnzdeus.reed.data.AudioBookmarkEvent
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.ReaderSettings
import com.trnzdeus.reed.library.BookCover
import com.trnzdeus.reed.player.PillBook
import com.trnzdeus.reed.player.PlayerPill
import com.trnzdeus.reed.player.PlayerSheetState
import com.trnzdeus.reed.player.SheetMath
import com.trnzdeus.reed.player.pillActions
import com.trnzdeus.reed.player.rememberChapterNumbering
import com.trnzdeus.reed.ui.ImmersiveBars
import com.trnzdeus.reed.ui.ToastState
import com.trnzdeus.reed.ui.steadyNavBottom
import com.trnzdeus.reed.ui.steadyStatusTop
import com.trnzdeus.reed.ui.UndoToast
import com.trnzdeus.reed.ui.cover.FlyingCover
import com.trnzdeus.reed.ui.cover.LISTEN_OPEN_SLOT
import com.trnzdeus.reed.ui.cover.LISTEN_SLOT
import com.trnzdeus.reed.ui.cover.LocalCoverTransition
import com.trnzdeus.reed.ui.cover.coverSlot
import com.trnzdeus.reed.ui.cover.reportPlanned
import com.trnzdeus.reed.ui.theme.FrauncesTitle
import com.trnzdeus.reed.ui.theme.resolvedTheme
import kotlinx.coroutines.flow.Flow
import kotlin.math.roundToInt

/** Which panel is open over the listening view. */
private enum class ListeningPanel { NONE, AA, CHAPTERS }

/** The top bar's height under the status bar (its buttons are 48 dp, with 4 + 8 dp around them). */
private const val TOP_BAR_DP = 60f

/**
 * The listening view (Step 42b, design.md "More kinds of books" → "Audiobook only"): the Book screen of an audiobook
 * with no text. The cover centred in the space above the player, sized by it (96–264 dp tall, growing live as the sheet
 * is dragged down), the title and author under it; the player sheet opens expanded. The top bar (back, chapter, Aa,
 * Chapters) shows and hides with a tap on the background. Nothing is decoded to open it.
 */
@Composable
fun ListeningView(
    book: Book,
    settings: ReaderSettings?,
    live: State<PlayerState>,
    /** The player has this book loaded. */
    loaded: Boolean,
    audioChapters: List<BookChapter>,
    pillBook: PillBook?,
    player: ReedAudioPlayer,
    sheet: PlayerSheetState,
    onBack: () -> Unit,
    onDevLoudness: (() -> Unit)?,
    onSettingsChange: (ReaderSettings) -> Unit,
    bookmarks: List<AudioBookmark>,
    bookmarkEvents: Flow<AudioBookmarkEvent>,
    onAddBookmark: (positionMs: Long, createdAt: Long?, announce: Boolean) -> Unit,
    onRemoveBookmark: (positionMs: Long, announce: Boolean) -> Unit,
    /** Step 43: "+ Add the ebook to read along" and "Add ebook…" (Android's file picker, then the confirm panel). */
    onAddEbook: () -> Unit = {},
    /** The toast, shared with the Book screen (Step 43). */
    toastState: ToastState? = null,
    /** Step 43: the view is fading out over the page (the book gained its text): no cover flight or toast of its own. */
    leaving: Boolean = false,
) {
    val density = LocalDensity.current
    val context = LocalContext.current
    // F2: the bars' sizes whether or not they show (the page never moves when they come and go)
    val statusTop = steadyStatusTop()
    val navDp = steadyNavBottom().value
    val numbered = rememberChapterNumbering()
    val theme = resolvedTheme(settings?.theme)
    var panel by rememberSaveable { mutableStateOf(ListeningPanel.NONE) }
    var tab by rememberSaveable { mutableStateOf(ChaptersTab.CHAPTERS) }
    val bar = rememberTopBarState(autoHide = false)
    // the phone's own bars hidden while listening; they peek when the top bar is shown (F2)
    ImmersiveBars(controlsShown = bar.shown)
    BackHandler(enabled = panel != ListeningPanel.NONE) { panel = ListeningPanel.NONE }

    // The sheet opens expanded when the book opens (design); the cover flies to where it will be once it's open
    // (only when it opens: not again when the screen is rebuilt, a rotation or a fold, after it was dragged down)
    var sheetOpened by rememberSaveable(book.id) { mutableStateOf(false) }
    LaunchedEffect(book.id) {
        if (!sheetOpened && !sheet.isOpen && !leaving) sheet.open()
        sheetOpened = true
    }

    // Where the audio is: the player's place while it has this book, else the saved place
    val positionMs = if (loaded) live.value.positionMs else pillBook?.positionMs

    // ---- The toast: bookmarks made with the sheet's ribbon chip or from the notification / lock screen
    val scope = rememberCoroutineScope()
    val ownToast = remember { ToastState(scope) }
    val toast = toastState ?: ownToast
    val bookmarkedWord = stringResource(R.string.toast_bookmarked)
    val removedWord = stringResource(R.string.toast_bookmark_removed)
    val latestChapters by rememberUpdatedState(audioChapters)
    val latestAdd by rememberUpdatedState(onAddBookmark)
    val latestRemove by rememberUpdatedState(onRemoveBookmark)
    LaunchedEffect(bookmarkEvents) {
        bookmarkEvents.collect { event ->
            val ms = event.bookmark.positionMs
            when (event) {
                is AudioBookmarkEvent.Added -> toast.show(ListeningLayout.bookmarkToast(bookmarkedWord, latestChapters, ms)) { latestRemove(ms, false) }
                is AudioBookmarkEvent.Removed -> toast.show(removedWord) { latestAdd(ms, event.bookmark.createdAt, false) }
            }
        }
    }

    val transition = LocalCoverTransition.current
    Box(Modifier.fillMaxSize()) {
        // The page: while the book opens it fades in and rises from 22 dp below; closing reverses it
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    if (transition != null) {
                        alpha = transition.bookAlpha.value
                        translationY = transition.bookOffsetDp.value * density.density
                    }
                }
                .background(MaterialTheme.colorScheme.background)
                .pointerInput(Unit) { detectTapGestures { bar.toggle() } },
        ) {
            val coverName = stringResource(R.string.listening_cover, book.title)
            Layout(
                content = {
                    BookCover(book, Modifier.coverSlot(LISTEN_SLOT).semantics { contentDescription = coverName }, keepShape = false)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            book.title,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontFamily = FrauncesTitle,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 22.sp,
                            lineHeight = 27.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleLarge.copy(lineBreak = LineBreak.Heading), // balanced lines
                        )
                        if (book.author.isNotBlank()) Text(
                            book.author,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        // Step 43 (design): an outlined pill with an accent "+" disc
                        AddEbookPill(onAddEbook, Modifier.padding(top = 18.dp))
                    }
                },
                modifier = Modifier.fillMaxSize(),
            ) { measurables, constraints ->
                val w = constraints.maxWidth
                val h = constraints.maxHeight
                val dp = density.density
                val text = measurables[1].measure(Constraints(maxWidth = (w - 64 * dp).roundToInt().coerceAtLeast(0)))
                val textDp = text.height / dp
                val spaceTopDp = statusTop.value + TOP_BAR_DP
                // The space above the player, read while laying out: dragging the sheet moves the cover without
                // rebuilding anything (design: the space drives the cover size every frame)
                fun coverRect(coveredDp: Float): Rect {
                    val spaceDp = h / dp - spaceTopDp - coveredDp
                    val coverH = ListeningLayout.coverHeightDp(spaceDp, textDp)
                    val top = ListeningLayout.groupTopDp(spaceTopDp, spaceDp, coverH + ListeningLayout.COVER_GAP_DP + textDp)
                    val coverW = coverH * 2f / 3f
                    val left = (w / dp - coverW) / 2f
                    return Rect(left * dp, top * dp, (left + coverW) * dp, (top + coverH) * dp)
                }
                val now = coverRect(sheet.coveredDp(navDp))
                val cover = measurables[0].measure(Constraints.fixed(now.width.roundToInt(), now.height.roundToInt()))
                layout(w, h) {
                    // Where the cover lands when the book opens: its place with the sheet fully open
                    transition?.reportPlanned(LISTEN_OPEN_SLOT, coverRect(SheetMath.SHEET_HEIGHT + navDp))
                    cover.place(now.left.roundToInt(), now.top.roundToInt())
                    text.place((w - text.width) / 2, (now.bottom + ListeningLayout.COVER_GAP_DP * dp).roundToInt())
                }
            }
        }

        // The top bar: back, the chapter, Aa (Theme only), Chapters; no Find (there's no text)
        TopBar(
            shown = bar.shown,
            topInset = statusTop,
            label = ListeningLayout.chapterLabel(audioChapters, positionMs, numbered),
            onBack = onBack,
            onAa = { panel = ListeningPanel.AA },
            onChapters = { panel = ListeningPanel.CHAPTERS },
            find = false,
        )

        // The player: the sheet (opened above), with its ribbon chip bookmarking the audio time
        PlayerPill(
            sheet = sheet,
            live = live,
            book = pillBook ?: PillBook(book, null, null, "0%", 0f),
            loaded = loaded,
            actions = pillActions(
                player,
                onPlay = { if (loaded) player.playPause() else player.load(book.id) },
                onChapters = { panel = ListeningPanel.CHAPTERS },
                onDevLoudness = onDevLoudness,
                onBookmark = { if (loaded) onAddBookmark(live.value.positionMs, null, true) },
            ),
            modifier = Modifier.align(Alignment.BottomCenter),
        )

        // Opening or closing: the flying cover, above the player (while fading out over the page, the page draws it)
        if (!leaving) FlyingCover()

        Panel(panel == ListeningPanel.AA, stringResource(R.string.panel_reading), onDismiss = { panel = ListeningPanel.NONE }) {
            AaPanelContent(
                settings = settings ?: ReaderSettings(),
                theme = theme,
                onTextSize = {},
                onTheme = { onSettingsChange((settings ?: ReaderSettings()).copy(theme = it)) },
                onHighlight = {},
                narrator = false,
                textSize = false, // Theme only: there's no text
            )
        }
        Panel(panel == ListeningPanel.CHAPTERS, stringResource(R.string.chapters), onDismiss = { panel = ListeningPanel.NONE }) {
            val lines = remember(audioChapters, panel) {
                chapterLines(audioChapters, positionMs) { i -> BookChapters.name(audioChapters[i], i, numbered) }
            }
            val bookmarkLines = remember(bookmarks, audioChapters) {
                bookmarks.map { b ->
                    val name = BookChapters.indexAt(audioChapters, b.positionMs)?.let { BookChapters.name(audioChapters[it], it, numbered) }.orEmpty()
                    BookmarkLine(null, name, ListeningLayout.bookmarkLabel(audioChapters, b.positionMs), b.positionMs)
                }
            }
            ChaptersTabsContent(
                tab = tab,
                onTab = { tab = it },
                bookmarks = bookmarkLines,
                onOpenBookmark = { line ->
                    panel = ListeningPanel.NONE
                    line.startMs?.let { player.moveTo(book.id, it) }
                },
                onRemoveBookmark = { line -> line.startMs?.let { onRemoveBookmark(it, true) } },
                highlights = emptyList(),
                highlightsEmpty = stringResource(R.string.highlights_need_text),
            ) {
                // Durations; no preparing (nothing to sync); the bottom row says what this book is, and "Add ebook…" (Step 43)
                val addEbook = stringResource(R.string.chapters_add_ebook) to { panel = ListeningPanel.NONE; onAddEbook() }
                ChaptersPanelContent(lines, preparing = null, footer = stringResource(R.string.chapters_audiobook_only), footerAction = addEbook) { line ->
                    panel = ListeningPanel.NONE
                    line.startMs?.let { player.moveTo(book.id, it) }
                }
            }
        }

        if (!leaving) UndoToast(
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

/** Step 43: "+ Add the ebook to read along": an outlined pill with an accent "+" disc (design.md "Audiobook only"). */
@Composable
private fun AddEbookPill(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onBackground
    val accent = MaterialTheme.colorScheme.primary
    androidx.compose.foundation.layout.Row(
        modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .border(1.dp, ink.copy(alpha = 0.28f), CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 8.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp).clip(CircleShape).background(accent), contentAlignment = Alignment.Center) {
            Text("+", color = MaterialTheme.colorScheme.onPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(
            stringResource(R.string.listening_add_ebook),
            color = ink,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 10.dp),
        )
    }
}
