package com.trnzdeus.reed.book

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.trnzdeus.reed.epub.SentenceId
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What the reader has marked on the page: the selection (long-press) and the bookmarked sentences. The rows read these
 * only while PAINTING, so selecting or bookmarking repaints the rows it touches without rebuilding the page.
 */
@Stable
class PageMarks {
    var selection by mutableStateOf<TextSelection?>(null)
    var bookmarked by mutableStateOf<Set<SentenceId>>(emptySet())
    /** The reader's highlights, per row: the part each covers (Step 33). */
    var highlights by mutableStateOf<Map<Int, List<RowMark>>>(emptyMap())
    /** A tapped highlight whose menu is open (the selection then shows its words, without handles). */
    var menuFor by mutableStateOf<Long?>(null)

    /** The menu has been moved off the screen and is about to close (Define: the card opens first). */
    var parked by mutableStateOf(false)

    /** Closes the selection, and a highlight's menu. */
    fun clear() {
        selection = null
        menuFor = null
        parked = false
    }
}

/** The selection's tint and the bookmark ribbon, drawn behind a paragraph's text. */
class MarkShapes {
    private var key: Triple<TextLayoutResult, Int, Int>? = null
    private var path = Path()

    /** One rounded strip per line of [a, b), the height of the letters (like the narrator's tint). */
    fun selection(l: TextLayoutResult, a: Int, b: Int, radiusPx: Float): Path {
        val k = Triple(l, a, b)
        if (k == key) return path
        key = k
        path = Path()
        val em = with(l.layoutInput.density) { l.layoutInput.style.fontSize.toPx() }
        HighlightShapes.forEachLine(l, a, b) { line, x, y ->
            val base = l.getLineBaseline(line)
            val rect = Rect(HighlightShapes.left(l, x), base - 0.98f * em, HighlightShapes.right(l, y), base + 0.30f * em)
            path.addRoundRect(RoundRect(rect, CornerRadius(radiusPx)))
        }
        return path
    }
}

/**
 * The "Marker" wash of one row's highlights (design v4.3.1): behind the lower part of each line, from 55% to 94% of the
 * line's height, continuous across words, spaces and line breaks. Cached per layout and marks, so a frame of the
 * narrator's sweep costs one cached path.
 */
class MarkerShapes {
    private var key: Pair<TextLayoutResult, List<RowMark>>? = null
    private var path = Path()

    fun wash(l: TextLayoutResult, marks: List<RowMark>): Path {
        val k = l to marks
        if (k == key) return path
        key = k
        path = Path()
        val length = l.layoutInput.text.length
        for (m in marks) {
            val a = m.start.coerceIn(0, length)
            val b = m.end.coerceIn(0, length)
            if (b <= a) continue
            val first = l.getLineForOffset(a)
            val last = l.getLineForOffset(b - 1)
            for (line in first..last) {
                val top = l.getLineTop(line)
                val h = l.getLineBottom(line) - top
                val left = if (line == first) l.getBoundingBox(a).left else l.getLineLeft(line)
                val right = if (line == last) l.getBoundingBox(b - 1).right else maxOf(l.getLineRight(line), left)
                path.addRect(Rect(minOf(left, right), top + 0.55f * h, maxOf(left, right), top + 0.94f * h))
            }
        }
        return path
    }
}

/** A highlight's note: a small accent dot just after its last letter, at the height of the small letters. */
fun DrawScope.drawNoteDot(l: TextLayoutResult, end: Int, color: Color) {
    val length = l.layoutInput.text.length
    if (end <= 0 || length == 0) return
    var last = (end - 1).coerceIn(0, length - 1)
    val text = l.layoutInput.text
    while (last > 0 && text[last].isWhitespace()) last--
    val line = l.getLineForOffset(last)
    val em = with(l.layoutInput.density) { l.layoutInput.style.fontSize.toPx() }
    // Small and close, so it stays inside the space before the next word
    drawCircle(color, 2.dp.toPx(), Offset(l.getBoundingBox(last).right + 2.8.dp.toPx(), l.getLineBaseline(line) - 0.32f * em))
}

/** The accent ribbon (10×17 dp, notched bottom) in the right margin beside the line where [offset] is. */
fun DrawScope.drawRibbon(l: TextLayoutResult, offset: Int, color: Color) {
    val line = l.getLineForOffset(offset.coerceIn(0, maxOf(0, l.layoutInput.text.length - 1)))
    val w = 10.dp.toPx()
    val h = 17.dp.toPx()
    val x = size.width + 9.dp.toPx() // in the 28 dp margin
    val y = (l.getLineTop(line) + l.getLineBottom(line)) / 2f - h / 2f
    val ribbon = Path().apply {
        moveTo(x, y)
        lineTo(x + w, y)
        lineTo(x + w, y + h)
        lineTo(x + w / 2f, y + h - 4.dp.toPx())
        lineTo(x, y + h)
        close()
    }
    drawPath(ribbon, color)
}

/** Where things are on the page, for the handles: each text row's text, layout and place on screen. */
class PageGeometry(
    val textOf: (row: Int) -> String?,
    val layoutOf: (row: Int) -> TextLayoutResult?,
    val coordsOf: (row: Int) -> LayoutCoordinates?,
    val rowsOnScreen: () -> List<Int>,
)

/**
 * The selection's two handles (accent teardrops, 48 dp to touch) and the menu's place. Dragging a handle moves that end
 * of the selection word by word, and scrolls the page slowly near the top or bottom. [scrollTick] reads the page's
 * scroll, so the handles follow it; [menu] gets the selection's box in window px (null while a handle is dragged or
 * the page scrolls).
 */
@Composable
fun SelectionLayer(
    marks: PageMarks,
    geometry: PageGeometry,
    accent: Color,
    scrollTick: () -> Any,
    scrolling: () -> Boolean,
    onScrollBy: (Float) -> Unit,
    topLimitPx: Float,
    bottomLimitPx: () -> Float,
    startDescription: String,
    endDescription: String,
    menu: @Composable (anchor: Rect?) -> Unit,
) {
    val selection = marks.selection ?: return
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val radius = with(density) { 11.dp.toPx() }
    val half = with(density) { 24.dp.toPx() }
    // Where this layer is (state: the menu can only be placed once it's known, so it's placed again then)
    var rootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val root = object { val coords get() = rootCoords }
    var dragging by remember { mutableStateOf<SelectionEnd?>(null) }
    val finger = remember { object { var at = Offset.Zero } }
    var edge by remember { mutableIntStateOf(0) }
    val latestBottom by rememberUpdatedState(bottomLimitPx)

    /** Where [end]'s handle points (the bottom of the line at that end), in this layer's px; null when it's off the page. */
    fun pointOf(end: SelectionEnd): Offset? {
        val sel = marks.selection ?: return null
        val p = if (end == SelectionEnd.START) sel.start else sel.end
        val l = geometry.layoutOf(p.row) ?: return null
        val c = geometry.coordsOf(p.row)?.takeIf { it.isAttached } ?: return null
        val r = root.coords?.takeIf { it.isAttached } ?: return null
        val length = l.layoutInput.text.length
        if (length == 0) return null
        val at = if (end == SelectionEnd.START) p.offset.coerceIn(0, length - 1) else (p.offset - 1).coerceIn(0, length - 1)
        val box = l.getBoundingBox(at)
        val x = if (end == SelectionEnd.START) box.left else box.right
        return r.localPositionOf(c, Offset(x, l.getLineBottom(l.getLineForOffset(at))))
    }

    /** The top of the selection's first line, in this layer's px. */
    fun topOf(): Float? {
        val sel = marks.selection ?: return null
        val l = geometry.layoutOf(sel.start.row) ?: return null
        val c = geometry.coordsOf(sel.start.row)?.takeIf { it.isAttached } ?: return null
        val r = root.coords?.takeIf { it.isAttached } ?: return null
        val at = sel.start.offset.coerceIn(0, maxOf(0, l.layoutInput.text.length - 1))
        return r.localPositionOf(c, Offset(0f, l.getLineTop(l.getLineForOffset(at)))).y
    }

    /** Moves the dragged end to the word under the finger (the line just above the handle's point). */
    fun follow(end: SelectionEnd) {
        val r = root.coords?.takeIf { it.isAttached } ?: return
        val target = finger.at + Offset(if (end == SelectionEnd.START) radius else -radius, -radius - half * 0.25f)
        var best: Pair<Int, Offset>? = null
        var bestGap = Float.MAX_VALUE
        for (row in geometry.rowsOnScreen()) {
            val c = geometry.coordsOf(row)?.takeIf { it.isAttached } ?: continue
            if (geometry.layoutOf(row) == null) continue
            val local = c.localPositionOf(r, target)
            val gap = when {
                local.y < 0 -> -local.y
                local.y > c.size.height -> local.y - c.size.height
                else -> 0f
            }
            if (gap < bestGap) {
                bestGap = gap
                best = row to local
            }
        }
        val (row, local) = best ?: return
        val l = geometry.layoutOf(row) ?: return
        val c = geometry.coordsOf(row) ?: return
        val inside = Offset(local.x.coerceIn(0f, c.size.width.toFloat()), local.y.coerceIn(0f, c.size.height - 1f))
        val before = marks.selection ?: return
        val after = SelectionMath.drag(before, end, TextPoint(row, l.getOffsetForPosition(inside)), geometry.textOf)
        if (after != before) {
            marks.selection = after
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        // Near the top or bottom of the page: scroll slowly that way
        edge = when {
            finger.at.y < topLimitPx + half -> -1
            finger.at.y > latestBottom() - half -> 1
            else -> 0
        }
    }

    LaunchedEffect(edge, dragging) {
        val end = dragging ?: return@LaunchedEffect
        if (edge == 0) return@LaunchedEffect
        val step = with(density) { 6.dp.toPx() } * edge
        while (true) {
            withFrameNanos { }
            onScrollBy(step)
            follow(end)
        }
    }

    Box(Modifier.fillMaxSize().onPlaced { rootCoords = it }) {
        // A tapped highlight's menu shows its words without handles (it's changed with Note and Remove, not dragged)
        if (marks.menuFor == null) for (end in SelectionEnd.entries) {
            val placed = remember { object { var topLeft = Offset.Zero } }
            Box(
                Modifier
                    .offset {
                        scrollTick() // follow the page as it scrolls
                        marks.selection // and the selection as it changes
                        val p = pointOf(end) ?: return@offset IntOffset(-100_000, -100_000)
                        val centre = Offset(if (end == SelectionEnd.START) p.x - radius else p.x + radius, p.y + radius)
                        placed.topLeft = centre - Offset(half, half)
                        IntOffset(placed.topLeft.x.roundToInt(), placed.topLeft.y.roundToInt())
                    }
                    .size(48.dp)
                    .testTag(if (end == SelectionEnd.START) START_HANDLE_TAG else END_HANDLE_TAG)
                    .semantics { contentDescription = if (end == SelectionEnd.START) startDescription else endDescription }
                    .pointerInput(end) {
                        detectDragGestures(
                            onDragStart = { at ->
                                finger.at = placed.topLeft + at
                                dragging = end
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                finger.at += amount
                                follow(end)
                            },
                            onDragEnd = { dragging = null; edge = 0 },
                            onDragCancel = { dragging = null; edge = 0 },
                        )
                    }
                    .drawBehind { drawTeardrop(end, radius, accent) },
            )
        }
    }

    // The menu: above (or below) the selection, while nothing moves
    scrollTick()
    val anchor = if (dragging != null || scrolling()) null else run {
        val r = root.coords?.takeIf { it.isAttached } ?: return@run null
        val a = pointOf(SelectionEnd.START)
        val b = pointOf(SelectionEnd.END)
        if (a == null && b == null) return@run null
        val top = topOf() ?: topLimitPx
        val bottom = b?.y ?: (a?.y ?: top)
        val left = minOf(a?.x ?: b!!.x, b?.x ?: a!!.x)
        val right = maxOf(a?.x ?: b!!.x, b?.x ?: a!!.x)
        val tl = r.localToWindow(Offset(left, top))
        Rect(tl, Size(abs(right - left), (bottom - top).coerceAtLeast(1f)))
    }
    menu(anchor)
}

/** A teardrop: a circle with one square corner pointing at the text (top-right for the start, top-left for the end). */
private fun DrawScope.drawTeardrop(end: SelectionEnd, radius: Float, color: Color) {
    val c = center
    drawCircle(color, radius, c)
    val corner = if (end == SelectionEnd.START) Offset(c.x, c.y - radius) else Offset(c.x - radius, c.y - radius)
    drawRect(color, topLeft = corner, size = Size(radius, radius))
}

const val START_HANDLE_TAG = "selection-start"
const val END_HANDLE_TAG = "selection-end"
