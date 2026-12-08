package com.trnzdeus.reed.comic

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.book.Panel
import com.trnzdeus.reed.ui.ImmersiveBars
import com.trnzdeus.reed.ui.steadySafeArea
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.ComicDirection
import com.trnzdeus.reed.data.ComicFit
import com.trnzdeus.reed.data.ReadableComic
import com.trnzdeus.reed.data.ReaderSettings
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.ui.ToastState
import com.trnzdeus.reed.ui.UndoToast
import com.trnzdeus.reed.ui.cover.COMIC_SLOT
import com.trnzdeus.reed.ui.cover.CoverMath
import com.trnzdeus.reed.ui.cover.FlyingCover
import com.trnzdeus.reed.ui.cover.LocalCoverTransition
import com.trnzdeus.reed.ui.cover.forgetSlot
import com.trnzdeus.reed.ui.cover.reportPlanned
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.DarkSurface
import com.trnzdeus.reed.ui.theme.ReedText
import com.trnzdeus.reed.ui.theme.ComicSurround
import android.app.Activity
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.trnzdeus.reed.data.comics.ComicThumbs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

/** Test tags (Steps 48, 48b). */
const val COMIC_STAGE_TAG = "comic-stage"
const val COMIC_CONTROLS_TAG = "comic-controls"
const val COMIC_ZOOM_PILL_TAG = "comic-zoom-pill"
const val COMIC_RIBBON_TAG = "comic-ribbon"
const val COMIC_PAGE_MARK_TAG = "comic-page-mark"
const val COMIC_PAGES_BUTTON_TAG = "comic-pages-button"

/** The sharp piece of a zoomed page: which page, which part, and the picture. */
private class Sharp(val page: Int, val piece: PageZoom.Piece, val picture: ImageBitmap)

/**
 * The page reader (Steps 48 and 48b, design.md "Comics" › Page reader; prototype v13):
 * - the page on the darker surround, fitted by Screen, Width or Height (Page view), panned when larger than the screen;
 * - swipe (the strip follows the finger, rubber band at both ends, flick and flick back), the outer 28% taps, the arrow
 *   keys; right to left (manga) mirrors all of it;
 * - double-tap zoom (2.2×) and pinch (1–4×), dragging around a zoomed page, turning once its edge is reached, the
 *   "2.2× · double-tap to reset" pill; a zoomed page is sharpened by decoding just its visible part ([PageRegion]);
 * - the controls: the top bar (back, caption, Aa = Page view, the grid = Pages), the bottom pill ("4 / 12", the scrubber,
 *   the page ribbon), the 2 dp progress line; the Pages panel (thumbnails, bookmarks); "The end of <title>".
 */
@Composable
fun ComicReader(
    comic: ReadableComic,
    book: Book,
    theme: ReadingTheme,
    settings: ReaderSettings?,
    onSettingsChange: (ReaderSettings) -> Unit,
    onBack: () -> Unit,
    /** The page shown changed (0 = the first): save it as the comic's place. */
    onPage: (Int) -> Unit,
    toastState: ToastState,
    /** The bookmarked pages (0 = the first). */
    bookmarks: List<Int> = emptyList(),
    /** Bookmark page (true) or remove its bookmark (false). */
    onBookmark: (Int, Boolean) -> Unit = { _, _ -> },
    /** The fit or direction changed: remembered for this comic. */
    onView: (ComicFit, ComicDirection) -> Unit = { _, _ -> },
    /** For the tests: the reader's state (zoom, pan, the glide), once it's made. */
    onState: (ComicReaderState) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val context = LocalContext.current
    val transition = LocalCoverTransition.current
    val savePage by rememberUpdatedState(onPage)
    val endText = stringResource(R.string.comic_the_end, book.title)
    val saved = rememberSaveable(comic.id) { mutableStateOf(comic.page ?: 0) }
    val state = remember(comic.id) {
        ComicReaderState(
            comic, scope, saved.value, comic.fit, comic.direction == ComicDirection.RTL,
            onPage = { saved.value = it; savePage(it) },
            onEnd = { toastState.show(endText) },
        )
    }
    LaunchedEffect(state) { onState(state) }
    val count = state.count
    val page = state.page
    var aa by remember { mutableStateOf(false) }
    var pagesPanel by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(PagesTab.PAGES) }
    // pictures decoded, or a PDF's pages drawn live (Step 50)
    val renderer = remember(comic.id) { PageRenderer.of(comic) }
    val cache = remember(comic.id) { PageCache(comic.pages, renderer, scope) }
    val thumbnails = remember(comic.id) { Thumbnails(comic.pages, scope, makeMissing = comic.pdf == null) }
    var sharp by remember { mutableStateOf<Sharp?>(null) }
    val focus = remember { FocusRequester() }
    // F1 (Terry, 8 Dec 2026): black around the page in every theme, so the controls on it are cream (the dark controls'
    // colour); the caption is cream at 70% (contrast ~7:1 on black, WCAG AA), the progress line cream on a faint track
    val surround = ComicSurround
    val accent = MaterialTheme.colorScheme.primary
    val ink = Cream
    val secondary = Cream.copy(alpha = 0.70f)
    val marked = remember(bookmarks) { bookmarks.toSet() }
    // light status-bar and navigation-bar icons on the black surround; the theme's own icons come back on leaving
    val view = LocalView.current
    if (!view.isInEditMode) DisposableEffect(theme) {
        val bars = (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.isAppearanceLightStatusBars = false
        bars?.isAppearanceLightNavigationBars = false
        onDispose {
            val light = theme != ReadingTheme.NIGHT
            bars?.isAppearanceLightStatusBars = light
            bars?.isAppearanceLightNavigationBars = light
        }
    }

    // the phone's own bars hidden while reading; they peek when the comic controls are shown (F2)
    ImmersiveBars(controlsShown = state.controls)

    DisposableEffect(comic.id) {
        onDispose {
            renderer.close()
            thumbnails.clear()
        }
    }
    BackHandler {
        when {
            aa -> aa = false
            pagesPanel -> pagesPanel = false
            else -> onBack()
        }
    }
    LaunchedEffect(page) { cache.focus(page) }
    // A picture comic added before thumbnails were kept (fix step after the comics timing session): its missing ones are
    // made in the background, once, after the first page is on screen (PDFs' page files are thumbnails already)
    LaunchedEffect(comic.id) {
        if (comic.pdf != null) return@LaunchedEffect
        snapshotFlow { cache[state.page] != null }.first { it }
        delay(THUMBS_AFTER_MS)
        ComicThumbs.makeMissing(comic.pages.map { it.file }, lanes = 1) // one at a time: you're reading
    }
    // The controls hide by themselves a while after they're shown (design: "~3 s")
    LaunchedEffect(state.controls, state.controlsShownAt, aa, pagesPanel) {
        if (state.controls && !aa && !pagesPanel) {
            delay(PageSwipe.CONTROLS_MS)
            state.showControls(false)
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val bookmarkedText = stringResource(R.string.comic_bookmarked)
    val removedText = stringResource(R.string.comic_bookmark_removed)
    val ltrText = stringResource(R.string.comic_ltr)
    val rtlText = stringResource(R.string.comic_rtl)
    val swipeLeft = stringResource(R.string.comic_swipe_left)
    val swipeRight = stringResource(R.string.comic_swipe_right)

    fun toggleBookmark(i: Int) {
        val on = i !in marked
        onBookmark(i, on)
        val mono = context.getString(R.string.comic_page_mono, i + 1)
        toastState.show(if (on) bookmarkedText else removedText, mono = mono, onUndo = { onBookmark(i, !on) })
        state.keepControls()
    }

    // The reader (with its surround) fades up from 22 dp while the book opens, like the book page; the flying cover stays
    // out of that layer
    Box(Modifier.fillMaxSize()) {
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                if (transition != null) {
                    alpha = transition.bookAlpha.value
                    translationY = transition.bookOffsetDp.value * density.density
                }
            }
            .background(surround),
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        // The page fits inside the safe area (clear of the status bar, the camera cut-out and the gesture bar)
        // (F2: the bars' sizes whether or not they show, so the page stays put when they come and go)
        val insets = steadySafeArea()
        val insetL = insets.getLeft(density, LayoutDirection.Ltr).toFloat()
        val insetT = insets.getTop(density).toFloat()
        val insetR = insets.getRight(density, LayoutDirection.Ltr).toFloat()
        val insetB = insets.getBottom(density).toFloat()
        val areaW = (widthPx - insetL - insetR).coerceAtLeast(1f)
        val areaH = (heightPx - insetT - insetB).coerceAtLeast(1f)
        state.layout(widthPx, insetL, insetT, areaW, areaH)
        LaunchedEffect(areaW, areaH, state.fit) { cache.resize(areaW, areaH, state.page, state.fit) }

        // A zoomed page (or one larger than the screen-size picture) gets its visible part decoded sharp, a moment after
        // zooming or panning stops; it's dropped when not needed any more (zoomed out, turned)
        LaunchedEffect(comic.id) {
            snapshotFlow { Triple(state.page, state.viewOf(state.page), state.fit) to cache[state.page]?.width }
                .collectLatest { (key, decodedW) ->
                    val (p, view, _) = key
                    val source = comic.pages[p]
                    val piece = decodedW?.let {
                        PageZoom.sharpPiece(view, state.boxOf(p), source.width, source.height, it, state.areaW, state.areaH)
                    }
                    if (piece == null) {
                        sharp = null
                        return@collectLatest
                    }
                    val now = sharp
                    if (now != null && now.page == p && piece.near(now.piece)) return@collectLatest
                    delay(PageZoom.SHARP_AFTER_MS)
                    val bitmap = renderer.piece(p, piece, view.zoom) ?: return@collectLatest
                    sharp = Sharp(p, piece, bitmap.asImageBitmap())
                }
        }

        // Where page 1 sits: the opening cover lands there, and closing on page 1 flies back from there (only when the
        // cover is page 1: a ComicInfo FrontCover elsewhere opens and closes with a fade)
        CoverSlot(state, insetL, insetT)

        // ---- the page strip: the page and its neighbours, each in its own screen-wide slot
        Box(
            Modifier
                .fillMaxSize()
                .testTag(COMIC_STAGE_TAG)
                .focusRequester(focus)
                .focusable()
                .onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when {
                        e.key == Key.ZoomIn || (e.isCtrlPressed && (e.key == Key.Equals || e.key == Key.Plus || e.key == Key.NumPadAdd)) -> { state.zoomBy(1.25f); true }
                        e.key == Key.ZoomOut || (e.isCtrlPressed && (e.key == Key.Minus || e.key == Key.NumPadSubtract)) -> { state.zoomBy(1f / 1.25f); true }
                        e.key == Key.DirectionRight -> { state.turn(PageSwipe.key(right = true, rtl = state.rtl)); true }
                        e.key == Key.DirectionLeft -> { state.turn(PageSwipe.key(right = false, rtl = state.rtl)); true }
                        e.key == Key.PageDown -> { state.turn(1); true }
                        e.key == Key.PageUp -> { state.turn(-1); true }
                        else -> false
                    }
                }
                .comicGestures(state),
        ) {
            for (i in (page - 1)..(page + 1)) {
                if (i !in 0 until count) continue
                val box = state.boxOf(i)
                val hidden = i == 0 && transition?.hidden?.contains(COMIC_SLOT) == true
                Box(
                    Modifier
                        .offset { IntOffset((PageSwipe.slot(i, state.page, widthPx, state.rtl) + state.offset).roundToInt(), 0) }
                        .size(with(density) { widthPx.toDp() }, with(density) { heightPx.toDp() })
                        .clipToBounds(),
                ) {
                    Box(
                        Modifier
                            .offset { IntOffset((insetL + box.left).roundToInt(), (insetT + box.top).roundToInt()) }
                            .size(with(density) { box.width.toDp() }, with(density) { box.height.toDp() })
                            .graphicsLayer {
                                val v = state.viewOf(i)
                                translationX = v.x
                                translationY = v.y
                                scaleX = v.zoom
                                scaleY = v.zoom
                                alpha = if (hidden) 0f else 1f
                            }
                            .shadow(10.dp, RectangleShape, clip = false, ambientColor = Color.Black.copy(alpha = 0.45f), spotColor = Color.Black.copy(alpha = 0.45f))
                            .background(PagePaper)
                            .semantics { contentDescription = context.getString(R.string.comic_page_of, i + 1, count) },
                    ) {
                        val picture = cache[i]
                        if (picture != null) {
                            Image(picture, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
                        } else if (cache.failed(i)) {
                            Text(
                                stringResource(R.string.comic_page_failed),
                                color = Color(0xFF6B5A52), style = ReedText.mono.copy(fontSize = 10.5.sp),
                                modifier = Modifier.align(Alignment.Center).padding(16.dp),
                            )
                        }
                        // the sharp piece, exactly over its part of the page (the page's zoom scales it with the page)
                        val piece = sharp?.takeIf { it.page == i }
                        if (piece != null) {
                            val at = piece.piece.at
                            Image(
                                piece.picture, contentDescription = null, contentScale = ContentScale.FillBounds,
                                modifier = Modifier
                                    .offset { IntOffset(at.left.roundToInt(), at.top.roundToInt()) }
                                    .size(with(density) { at.width.toDp() }, with(density) { at.height.toDp() }),
                            )
                        }
                        if (i in marked) Ribbon(accent, 13.dp, 22.dp, Modifier.align(Alignment.TopEnd).padding(end = 14.dp).testTag(COMIC_PAGE_MARK_TAG))
                    }
                }
            }
        }

        // ---- the zoom pill (while zoomed; its own scope, so zooming only redraws the pill)
        ZoomPill(state, Modifier.align(Alignment.TopCenter).padding(top = with(density) { insetT.toDp() } + 52.dp))

        // ---- the controls (shown on opening; hidden after ~3 s and on every turn)
        val controls = state.controls
        val shown by animateFloatAsState(if (controls) 1f else 0f, tween(300, easing = CoverMath.Ease), label = "comicControls")
        val caption = stringResource(R.string.comic_caption, book.title, page + 1, count).uppercase()
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .testTag(COMIC_CONTROLS_TAG)
                .graphicsLayer { alpha = shown; translationY = -(1f - shown) * 14.dp.toPx() }
                .background(Brush.verticalGradient(0f to surround, 0.55f to surround, 1f to surround.copy(alpha = 0f)))
                .padding(top = with(density) { insetT.toDp() } + 4.dp, start = 10.dp, end = 10.dp, bottom = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBox(stringResource(R.string.reader_back), controls, onBack) {
                Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
            }
            Text(
                caption, color = secondary, style = ReedText.mono.copy(fontSize = 10.5.sp, letterSpacing = 0.14.em),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                textAlign = TextAlign.Center,
            )
            IconBox(stringResource(R.string.comic_aa), controls, { aa = true }) {
                Text("Aa", color = ink, fontFamily = com.trnzdeus.reed.ui.theme.Literata, fontSize = 19.sp)
            }
            IconBox(stringResource(R.string.comic_pages), controls, { tab = PagesTab.PAGES; pagesPanel = true }, Modifier.testTag(COMIC_PAGES_BUTTON_TAG)) {
                Icon(painterResource(R.drawable.ic_pages), contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
            }
        }

        // The bottom pill: "4 / 12", the scrubber (right to left: from the right) and the page's ribbon
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 12.dp, end = 12.dp, bottom = with(density) { insetB.toDp() } + 14.dp)
                .graphicsLayer { alpha = shown; translationY = (1f - shown) * 14.dp.toPx() }
                .fillMaxWidth()
                .height(60.dp)
                .shadow(14.dp, RoundedCornerShape(30.dp), clip = false)
                .background(DarkSurface, RoundedCornerShape(30.dp))
                .padding(start = 20.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${page + 1} / $count", color = Cream, style = ReedText.mono.copy(fontSize = 12.sp, letterSpacing = 0.06.em),
                modifier = Modifier.widthIn(min = 52.dp),
            )
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f)) {
                if (count > 1) CompositionLocalProvider(LocalLayoutDirection provides if (state.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    Slider(
                        value = page.toFloat(),
                        onValueChange = { v ->
                            if (!state.controls) return@Slider
                            state.keepControls()
                            state.goTo(v.roundToInt())
                        },
                        valueRange = 0f..(count - 1).toFloat(),
                        enabled = controls,
                        colors = SliderDefaults.colors(
                            thumbColor = Cream, activeTrackColor = Cream, inactiveTrackColor = Color(0xFF5D4447),
                            disabledThumbColor = Cream, disabledActiveTrackColor = Cream, disabledInactiveTrackColor = Color(0xFF5D4447),
                        ),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = context.getString(R.string.comic_go_to_page) },
                    )
                }
            }
            val on = page in marked
            val ribbonLabel = stringResource(if (on) R.string.comic_unbookmark_page else R.string.comic_bookmark_page)
            Box(
                Modifier
                    .padding(start = 4.dp)
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(enabled = controls, role = Role.Button) { toggleBookmark(page) }
                    .semantics { contentDescription = ribbonLabel; stateDescription = if (on) bookmarkedText else "" }
                    .testTag(COMIC_RIBBON_TAG),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(if (on) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark),
                    contentDescription = null, tint = Cream, modifier = Modifier.size(20.dp),
                )
            }
        }

        // The 2 dp progress line along the very bottom, always shown (right to left: it grows from the right)
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.dp).background(ink.copy(alpha = 0.10f))) {
            Box(
                Modifier
                    .align(if (state.rtl) Alignment.CenterEnd else Alignment.CenterStart)
                    .fillMaxWidth((page + 1f) / count)
                    .fillMaxHeight()
                    .background(Cream), // F1: cream in every theme (Paper's and Sepia's oxblood would vanish on black)
            )
        }

        UndoToast(
            text = toastState.current?.text,
            undoLabel = toastState.current?.actionLabel ?: stringResource(R.string.toast_undo),
            onUndo = toastState.current?.onUndo?.let { { toastState.undo() } },
            mono = toastState.current?.mono,
            modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = with(density) { insetB.toDp() } + 88.dp),
        )

        Panel(aa, stringResource(R.string.comic_page_view), onDismiss = { aa = false }) {
            PageViewContent(
                fit = state.fit,
                rtl = state.rtl,
                onFit = { fit ->
                    state.changeFit(fit)
                    onView(fit, if (state.rtl) ComicDirection.RTL else ComicDirection.LTR)
                },
                onDirection = { rtl ->
                    if (rtl != state.rtl) {
                        state.changeDirection(rtl)
                        onView(state.fit, if (rtl) ComicDirection.RTL else ComicDirection.LTR)
                        toastState.show(if (rtl) rtlText else ltrText, mono = if (rtl) swipeRight else swipeLeft)
                    }
                },
                settings = settings ?: ReaderSettings(),
                theme = theme,
                onTheme = { onSettingsChange((settings ?: ReaderSettings()).copy(theme = it)) },
            )
        }
        Panel(pagesPanel, stringResource(R.string.comic_pages), onDismiss = { pagesPanel = false }, showTitle = false) {
            PagesPanelContent(
                tab = tab,
                onTab = { tab = it },
                count = count,
                current = page,
                bookmarks = bookmarks,
                labels = remember(comic.id) { comic.pages.map { it.label } },
                rtl = state.rtl,
                thumbnails = thumbnails,
                onOpen = { i ->
                    pagesPanel = false
                    state.goTo(i)
                },
                onRemoveBookmark = { i -> onBookmark(i, false) },
            )
        }
    }
        // Opening at page 1: the cover flies into the page (it's the same picture)
        FlyingCover()
    }
}

/** "2.2× · double-tap to reset", shown while the page is zoomed. */
@Composable
private fun ZoomPill(state: ComicReaderState, modifier: Modifier) {
    val zoom = state.viewOf(state.page).zoom
    val shown by animateFloatAsState(if (zoom > PageZoom.ZOOMED) 0.92f else 0f, tween(250), label = "zoomPill")
    if (shown <= 0f) return
    Text(
        stringResource(R.string.comic_zoom_pill, PageZoom.label(zoom)).uppercase(),
        color = Cream, style = ReedText.mono.copy(fontSize = 10.5.sp, letterSpacing = 0.12.em), maxLines = 1,
        modifier = modifier
            .graphicsLayer { alpha = shown }
            .background(DarkSurface, CircleShape)
            .padding(horizontal = 12.dp, vertical = 7.dp)
            .testTag(COMIC_ZOOM_PILL_TAG),
    )
}

/** Reports where page 1 is on screen for the cover's flight (Step 48), zoomed or not; only when the cover is page 1. */
@Composable
private fun CoverSlot(state: ComicReaderState, insetL: Float, insetT: Float) {
    val transition = LocalCoverTransition.current ?: return
    if (state.page == 0 && state.comic.coverPage == 0) {
        val box = state.boxOf(0)
        val v = state.viewOf(0)
        val w = box.width * v.zoom
        val h = box.height * v.zoom
        val l = insetL + state.areaW / 2 + v.x - w / 2
        val t = insetT + state.areaH / 2 + v.y - h / 2
        transition.reportPlanned(COMIC_SLOT, Rect(l, t, l + w, t + h))
    } else {
        transition.forgetSlot(COMIC_SLOT)
    }
}

/** A 48 dp round button in the top bar; it only takes taps while the controls are shown. */
@Composable
private fun IconBox(label: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier.size(48.dp).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** How long after the first page is on screen the missing thumbnails of an older comic start (never while it opens). */
private const val THUMBS_AFTER_MS = 1_000L
