package com.trnzdeus.reed.comic

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.book.AaPanelContent
import com.trnzdeus.reed.book.Panel
import com.trnzdeus.reed.data.Book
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
import com.trnzdeus.reed.ui.theme.comicSurround
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Test tags (Step 48). */
const val COMIC_STAGE_TAG = "comic-stage"
const val COMIC_CONTROLS_TAG = "comic-controls"

/** The page under a picture that isn't decoded yet (or can't be): the prototype's paper. */
private val PagePaper = Color(0xFFFBF6EC)

/** How long a page turn glides (the prototype's .36 s with its ease). */
private const val TURN_MS = 360

/**
 * The page reader (Step 48, design.md "Comics" › Page reader; prototype v13). This step: the page shown whole (fit
 * Screen) on the darker surround; swipe (the strip follows the finger, rubber band at both ends, flick and flick back),
 * the outer 28% taps, keyboard arrows; a tap in the middle shows or hides the controls, which also hide by themselves
 * after ~3 s and on every turn; the top bar (back, "<TITLE> · PAGE 4 OF 12", Aa with Theme only); the dark bottom pill
 * ("4 / 12" and a scrubber); the 2 dp progress line; "The end of <title>". No player pill. Zoom, fit, right-to-left, the
 * Pages panel and page bookmarks come in Step 48b.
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
) {
    val count = comic.pages.size
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val context = LocalContext.current
    val transition = LocalCoverTransition.current
    var page by rememberSaveable(comic.id) { mutableIntStateOf((comic.page ?: 0).coerceIn(0, count - 1)) }
    // The strip's offset (px): negative = pulled towards the next page
    var offset by remember { mutableFloatStateOf(0f) }
    var settling by remember { mutableStateOf<Job?>(null) }
    // The page a turn is gliding to (null = none): a new touch during the glide finishes that turn at once
    var turning by remember { mutableStateOf<Int?>(null) }
    var controls by remember { mutableStateOf(true) }
    var controlsShownAt by remember { mutableLongStateOf(System.nanoTime()) }
    var aa by remember { mutableStateOf(false) }
    val cache = remember(comic.id) { PageCache(comic.pages, scope) }
    val focus = remember { FocusRequester() }
    val surround = comicSurround(theme)
    val accent = MaterialTheme.colorScheme.primary
    val ink = MaterialTheme.colorScheme.onBackground
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val savePage by rememberUpdatedState(onPage)
    val endText = stringResource(R.string.comic_the_end, book.title)

    BackHandler { if (aa) aa = false else onBack() }
    LaunchedEffect(page) { cache.focus(page) }
    // The controls hide by themselves a while after they're shown (design: "~3 s")
    LaunchedEffect(controls, controlsShownAt, aa) {
        if (controls && !aa) {
            delay(PageSwipe.CONTROLS_MS)
            controls = false
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    fun showControls(on: Boolean) {
        controls = on
        if (on) controlsShownAt = System.nanoTime()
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
        val insets = WindowInsets.safeDrawing
        val insetL = insets.getLeft(density, androidx.compose.ui.unit.LayoutDirection.Ltr).toFloat()
        val insetT = insets.getTop(density).toFloat()
        val insetR = insets.getRight(density, androidx.compose.ui.unit.LayoutDirection.Ltr).toFloat()
        val insetB = insets.getBottom(density).toFloat()
        val areaW = (widthPx - insetL - insetR).coerceAtLeast(1f)
        val areaH = (heightPx - insetT - insetB).coerceAtLeast(1f)
        LaunchedEffect(areaW, areaH) { cache.resize(areaW, areaH, page) }

        // Where page 1 sits: the opening cover lands there, and closing on page 1 flies back from there
        val first = comic.pages.first()
        val firstBox = PageFit.screen(first.width, first.height, areaW, areaH)
        if (page == 0) {
            transition?.reportPlanned(COMIC_SLOT, Rect(insetL + firstBox.left, insetT + firstBox.top, insetL + firstBox.left + firstBox.width, insetT + firstBox.top + firstBox.height))
        } else {
            transition?.forgetSlot(COMIC_SLOT)
        }

        /**
         * A turn still gliding when the finger comes down again (quick flipping): it's finished at once, so no turn is lost;
         * the strip keeps its exact place on screen (the offset is moved by one page width as the page number moves).
         */
        fun finishTurn() {
            settling?.cancel()
            val to = turning ?: return
            turning = null
            if (to == page) return
            offset += (to - page) * widthPx
            page = to
            showControls(false)
            savePage(to)
        }

        /** Glides the strip to [to] (a page next to this one, or this one again), then shows it. */
        fun settleTo(to: Int, end: Boolean = false) {
            finishTurn()
            turning = to
            settling = scope.launch {
                val target = when {
                    to > page -> -widthPx
                    to < page -> widthPx
                    else -> 0f
                }
                animate(offset, target, animationSpec = tween(TURN_MS, easing = CoverMath.Ease)) { v, _ -> offset = v }
                turning = null
                if (to != page) {
                    page = to
                    offset = 0f
                    showControls(false) // every turn gives the art the whole screen
                    savePage(to)
                }
                if (end) toastState.show(endText)
            }
        }

        fun turn(by: Int) {
            finishTurn() // a tap during a glide turns on from the page the glide was going to
            val to = page + by
            when {
                to >= count -> {
                    // past the last page: a small nudge and "The end of <title>"
                    settling = scope.launch {
                        animate(offset, -widthPx * 0.06f, animationSpec = tween(120)) { v, _ -> offset = v }
                        animate(offset, 0f, animationSpec = tween(TURN_MS, easing = CoverMath.Ease)) { v, _ -> offset = v }
                    }
                    toastState.show(endText)
                }
                to < 0 -> Unit
                else -> settleTo(to)
            }
        }

        // ---- the page strip: the page and its neighbours
        Box(
            Modifier
                .fillMaxSize()
                .testTag(COMIC_STAGE_TAG)
                .focusRequester(focus)
                .focusable()
                .onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (e.key) {
                        Key.DirectionRight, Key.PageDown -> { turn(1); true }
                        Key.DirectionLeft, Key.PageUp -> { turn(-1); true }
                        else -> false
                    }
                }
                .pointerInput(count, widthPx) {
                    val slop = PageSwipe.TAP_SLOP * density.density
                    var tapJob: Job? = null
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        finishTurn()
                        val tracker = VelocityTracker()
                        tracker.addPosition(down.uptimeMillis, down.position)
                        var moved = 0f
                        var dragging = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                tracker.addPosition(change.uptimeMillis, change.position)
                                val quick = change.uptimeMillis - down.uptimeMillis < PageSwipe.TAP_MS
                                if (!dragging && moved < slop && quick) {
                                    when (PageSwipe.tap(change.position.x, widthPx)) {
                                        PageSwipe.Tap.Previous -> turn(-1)
                                        PageSwipe.Tap.Next -> turn(1)
                                        PageSwipe.Tap.Middle -> {
                                            tapJob?.cancel()
                                            tapJob = scope.launch {
                                                delay(PageSwipe.TAP_WAIT_MS)
                                                showControls(!controls)
                                            }
                                        }
                                    }
                                } else {
                                    val v = tracker.calculateVelocity().x / 1000f / density.density // dp per ms
                                    when (val r = PageSwipe.release(offset, v, widthPx, page, count, density.density)) {
                                        PageSwipe.Release.Stay -> settleTo(page)
                                        PageSwipe.Release.End -> settleTo(page, end = true)
                                        is PageSwipe.Release.Turn -> settleTo(r.page)
                                    }
                                }
                                break
                            }
                            val dx = change.positionChange().x
                            moved += abs(change.positionChange().x) + abs(change.positionChange().y)
                            tracker.addPosition(change.uptimeMillis, change.position)
                            if (!dragging && moved >= slop) dragging = true
                            if (dragging) {
                                offset = PageSwipe.drag(offset, dx, page, count)
                                change.consume()
                            }
                        }
                    }
                },
        ) {
            for (i in (page - 1)..(page + 1)) {
                if (i !in 0 until count) continue
                val p = comic.pages[i]
                val box = PageFit.screen(p.width, p.height, areaW, areaH)
                val hidden = i == 0 && transition?.hidden?.contains(COMIC_SLOT) == true
                Box(
                    Modifier
                        .offset { IntOffset(((i - page) * widthPx + offset + insetL + box.left).roundToInt(), (insetT + box.top).roundToInt()) }
                        .size(with(density) { box.width.toDp() }, with(density) { box.height.toDp() })
                        .graphicsLayer { alpha = if (hidden) 0f else 1f }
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
                }
            }
        }

        // ---- the controls (shown on opening; hidden after ~3 s and on every turn)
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
            val enabled = controls
            IconBox(stringResource(R.string.reader_back), enabled, onBack) {
                Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
            }
            Text(
                caption, color = secondary, style = ReedText.mono.copy(fontSize = 10.5.sp, letterSpacing = 0.14.em),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            IconBox(stringResource(R.string.comic_aa), enabled, { aa = true }) {
                Text("Aa", color = ink, fontFamily = com.trnzdeus.reed.ui.theme.Literata, fontSize = 19.sp)
            }
        }

        // The bottom pill: "4 / 12" and the scrubber (the ribbon arrives in Step 48b)
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 12.dp, end = 12.dp, bottom = with(density) { insetB.toDp() } + 14.dp)
                .graphicsLayer { alpha = shown; translationY = (1f - shown) * 14.dp.toPx() }
                .fillMaxWidth()
                .height(60.dp)
                .shadow(14.dp, RoundedCornerShape(30.dp), clip = false)
                .background(DarkSurface, RoundedCornerShape(30.dp))
                .padding(start = 20.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${page + 1} / $count", color = Cream, style = ReedText.mono.copy(fontSize = 12.sp, letterSpacing = 0.06.em),
                modifier = Modifier.widthIn(min = 52.dp),
            )
            Spacer(Modifier.width(12.dp))
            if (count > 1) Slider(
                value = page.toFloat(),
                onValueChange = { v ->
                    if (!controls) return@Slider
                    val to = v.roundToInt().coerceIn(0, count - 1)
                    if (to != page) {
                        settling?.cancel()
                        turning = null
                        offset = 0f
                        page = to
                        controlsShownAt = System.nanoTime() // dragging the scrubber keeps the controls up
                        savePage(to)
                    }
                },
                valueRange = 0f..(count - 1).toFloat(),
                enabled = controls,
                colors = SliderDefaults.colors(
                    thumbColor = Cream, activeTrackColor = Cream, inactiveTrackColor = Color(0xFF5D4447),
                    disabledThumbColor = Cream, disabledActiveTrackColor = Cream, disabledInactiveTrackColor = Color(0xFF5D4447),
                ),
                modifier = Modifier.weight(1f).semantics { contentDescription = context.getString(R.string.comic_go_to_page) },
            )
        }

        // The 2 dp progress line along the very bottom, always shown
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.dp).background(ink.copy(alpha = 0.10f))) {
            Box(Modifier.fillMaxWidth((page + 1f) / count).height(2.dp).background(accent))
        }

        UndoToast(
            text = toastState.current?.text,
            undoLabel = toastState.current?.actionLabel ?: stringResource(R.string.toast_undo),
            onUndo = toastState.current?.onUndo?.let { { toastState.undo() } },
            mono = toastState.current?.mono,
            modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = with(density) { insetB.toDp() } + 88.dp),
        )

        Panel(aa, stringResource(R.string.comic_page_view), onDismiss = { aa = false }) {
            AaPanelContent(
                settings = settings ?: ReaderSettings(),
                theme = theme,
                onTextSize = {},
                onTheme = { onSettingsChange((settings ?: ReaderSettings()).copy(theme = it)) },
                onHighlight = {},
                narrator = false,
                textSize = false, // Theme only for now (Fit and Reading come in Step 48b)
            )
        }
    }
        // Opening at page 1: the cover flies into the page (it's the same picture)
        FlyingCover()
    }
}

/** A 48 dp round button in the top bar; it only takes taps while the controls are shown. */
@Composable
private fun IconBox(label: String, enabled: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { content() }
}
