package com.trnzdeus.reed.comic

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import com.trnzdeus.reed.data.ComicFit
import com.trnzdeus.reed.data.ReadableComic
import com.trnzdeus.reed.ui.cover.CoverMath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long a page turn glides (the prototype's .36 s with its ease). */
private const val TURN_MS = 360

/**
 * The page reader's state and what it can do (Steps 48, 48b): the page shown, the strip's pull, the open turn, the
 * zoom and pan of the page shown, fit and direction, the controls. The gestures ([comicGestures]), the keys and the
 * controls all act through it, so a turn works the same however it started.
 *
 * Only the page shown has its own [View]: the others are shown at their [start] (so turning resets the zoom, and a page
 * fitted by Width opens at its top).
 */
@Stable
class ComicReaderState(
    val comic: ReadableComic,
    private val scope: CoroutineScope,
    startPage: Int,
    fit: ComicFit,
    rtl: Boolean,
    /** The page shown changed (saved as the place). */
    private val onPage: (Int) -> Unit,
    /** A turn past the last page: "The end of <title>". */
    private val onEnd: () -> Unit,
) {
    val count = comic.pages.size

    var page by mutableIntStateOf(startPage.coerceIn(0, count - 1))
        private set
    /** The strip's pull, px as seen on screen (+ = pulled right). */
    var offset by mutableFloatStateOf(0f)
        private set
    var fit by mutableStateOf(fit)
        private set
    var rtl by mutableStateOf(rtl)
        private set
    var controls by mutableStateOf(true)
        private set
    var controlsShownAt by mutableLongStateOf(System.nanoTime())
        private set

    // The page shown's zoom and pan, and which page it belongs to (−1 = none: every page at its start)
    private var shownView by mutableStateOf(PageZoom.View())
    private var viewPage by mutableIntStateOf(-1)

    // The layout: the strip's width (the whole screen) and the safe area the pages fit in
    var widthPx by mutableFloatStateOf(1f)
        private set
    var areaLeft = 0f
        private set
    var areaTop = 0f
        private set
    var areaW by mutableFloatStateOf(1f)
        private set
    var areaH by mutableFloatStateOf(1f)
        private set

    private var settling: Job? = null
    private var turning: Int? = null
    private var zooming: Job? = null
    private var middleTap: Job? = null

    fun layout(widthPx: Float, left: Float, top: Float, areaW: Float, areaH: Float) {
        this.widthPx = widthPx
        areaLeft = left
        areaTop = top
        if (areaW != this.areaW || areaH != this.areaH) viewPage = -1
        this.areaW = areaW
        this.areaH = areaH
    }

    fun boxOf(i: Int): PageFit.Box {
        val p = comic.pages[i]
        return PageFit.of(fit, p.width, p.height, areaW, areaH)
    }

    fun startOf(i: Int): PageZoom.View = PageZoom.start(fit, rtl, boxOf(i), areaW, areaH)

    /** Page [i]'s zoom and pan right now. */
    fun viewOf(i: Int): PageZoom.View = if (viewPage == i) shownView else startOf(i)

    val zoomed: Boolean get() = viewOf(page).zoomed

    private fun setView(v: PageZoom.View) {
        shownView = v
        viewPage = page
    }

    fun showControls(on: Boolean) {
        controls = on
        if (on) controlsShownAt = System.nanoTime()
    }

    /** Dragging the scrubber keeps the controls up. */
    fun keepControls() {
        controlsShownAt = System.nanoTime()
    }

    // ---- turning

    /**
     * A turn still gliding when the finger comes down again (quick flipping): it's finished at once, so no turn is lost;
     * the strip keeps its exact place on screen (the offset moves by one page as the page number does).
     */
    fun finishTurn() {
        settling?.cancel()
        val to = turning ?: return
        turning = null
        if (to == page) return
        offset -= PageSwipe.target(to, page, widthPx, rtl)
        page = to
        showControls(false)
        onPage(to)
    }

    /** Glides the strip to [to] (a page next to this one, or this one again), then shows it. */
    fun settleTo(to: Int, end: Boolean = false) {
        finishTurn()
        turning = to
        settling = scope.launch {
            animate(offset, PageSwipe.target(to, page, widthPx, rtl), animationSpec = tween(TURN_MS, easing = CoverMath.Ease)) { v, _ -> offset = v }
            turning = null
            if (to != page) {
                page = to
                offset = 0f
                showControls(false) // every turn gives the art the whole screen
                onPage(to)
            }
            if (end) onEnd()
        }
    }

    /** Turns [by] pages in reading order (+1 = the next). */
    fun turn(by: Int) {
        finishTurn() // a tap during a glide turns on from the page the glide was going to
        val to = page + by
        when {
            to >= count -> {
                // past the last page: a small nudge and "The end of <title>"
                settling = scope.launch {
                    animate(offset, -widthPx * 0.06f * PageSwipe.side(rtl), animationSpec = tween(120)) { v, _ -> offset = v }
                    animate(offset, 0f, animationSpec = tween(TURN_MS, easing = CoverMath.Ease)) { v, _ -> offset = v }
                }
                onEnd()
            }
            to < 0 -> Unit
            else -> settleTo(to)
        }
    }

    /** A jump (the scrubber, the Pages panel): no glide. */
    fun goTo(to: Int) {
        val i = to.coerceIn(0, count - 1)
        settling?.cancel()
        turning = null
        offset = 0f
        if (i != page) {
            page = i
            onPage(i)
        }
    }

    /** Let go after dragging the strip: turn, spring back, or "The end". [velocity] in dp/ms (+ = moving right). */
    fun release(velocity: Float) {
        when (val r = PageSwipe.release(offset, velocity, widthPx, page, count, rtl = rtl)) {
            PageSwipe.Release.Stay -> settleTo(page)
            PageSwipe.Release.End -> settleTo(page, end = true)
            is PageSwipe.Release.Turn -> settleTo(r.page)
        }
    }

    /** A second finger landed: the strip goes back to its place (the gesture is a pinch now). */
    fun stripBack() {
        if (offset != 0f) settleTo(page)
    }

    // ---- zoom and pan

    /** The finger moved ([dx], [dy]) px: inside the page first, then the strip ([panOnly]: never the strip). */
    fun drag(dx: Float, dy: Float, panOnly: Boolean = false) {
        stopZoom()
        val (v, stripDx) = PageZoom.drag(viewOf(page), if (panOnly) 0f else offset, dx, dy, boxOf(page), areaW, areaH)
        setView(v)
        if (!panOnly && stripDx != 0f) offset = PageSwipe.drag(offset, stripDx, page, count, rtl)
    }

    /**
     * A pinch: [zoom] from [from] (the view when it started with the fingers' middle at [start]), the middle now at [mid]
     * (screen px): the point between the fingers moves with them; past 1× / 4× it gives way softly.
     */
    fun pinch(from: PageZoom.View, zoom: Float, start: Offset, mid: Offset) {
        stopZoom()
        setView(
            PageZoom.pinch(
                from, zoom, start.x - areaLeft, start.y - areaTop, mid.x - areaLeft, mid.y - areaTop, boxOf(page), areaW, areaH,
            ),
        )
    }

    /** The pinch's fingers lifted with their middle at [mid] (screen px): past 1× or 4× the page eases back into range. */
    fun pinchEnd(mid: Offset) {
        if (viewPage != page) return
        val target = PageZoom.pinchEnd(shownView, mid.x - areaLeft, mid.y - areaTop, boxOf(page), areaW, areaH)
        if (target != shownView) glideTo(target)
    }

    /**
     * Let go of a drag on the page at ([vx], [vy]) px/s: it glides on with Android's fling and slows to a stop at the
     * page's edges; a touch stops it ([stopZoom]). It never moves the strip, so it never turns the page.
     */
    fun fling(vx: Float, vy: Float, density: Float) {
        stopZoom()
        clampView()
        val glide = PageZoom.fling(viewOf(page), vx, vy, density, boxOf(page), areaW, areaH) ?: return
        val on = page
        zooming = scope.launch {
            val start = withFrameNanos { it }
            var last = start
            var frames = 0
            var worst = 0L
            while (true) {
                val now = withFrameNanos { it }
                if (page != on) break
                frames++
                worst = maxOf(worst, now - last)
                last = now
                val ms = (now - start) / 1_000_000f
                setView(glide.at(ms))
                if (ms >= glide.ms) break
            }
            lastGlide = GlideStats(frames, (last - start) / 1_000_000L, worst / 1_000_000f)
            android.util.Log.i("ReedComic", "glide ${lastGlide}")
        }
    }

    /** How the last fling's glide ran (frames drawn, how long, the longest gap between two frames): for the tests. */
    data class GlideStats(val frames: Int, val ms: Long, val worstFrameMs: Float)
    var lastGlide: GlideStats? = null
        private set
    /** A glide or a zoom is running (the tests wait for it). */
    val gliding: Boolean get() = zooming?.isActive == true

    /** A double-tap at [at] (screen px): zoom to 2.2× there, or back out. */
    fun doubleTap(at: Offset) {
        val v = viewOf(page)
        glideTo(PageZoom.doubleTap(v, at.x - areaLeft, at.y - areaTop, boxOf(page), areaW, areaH, startOf(page)))
    }

    /** The keyboard's zoom (Ctrl + = / −, the zoom keys): by [factor] around the middle of the screen. */
    fun zoomBy(factor: Float) {
        val v = viewOf(page)
        val to = (v.zoom * factor).coerceIn(PageZoom.MIN, PageZoom.MAX)
        val target = if (to <= PageZoom.MIN) PageZoom.clamp(startOf(page), boxOf(page), areaW, areaH)
        else PageZoom.zoomAt(v, to, areaW / 2, areaH / 2, boxOf(page), areaW, areaH)
        glideTo(target)
    }

    fun clampView() {
        if (viewPage == page) setView(PageZoom.clamp(shownView, boxOf(page), areaW, areaH))
    }

    private fun glideTo(target: PageZoom.View) {
        stopZoom()
        val from = viewOf(page)
        zooming = scope.launch {
            animate(0f, 1f, animationSpec = tween(PageZoom.ZOOM_GLIDE_MS, easing = CoverMath.Ease)) { t, _ -> setView(PageZoom.lerp(from, target, t)) }
        }
    }

    fun stopZoom() {
        zooming?.cancel()
        zooming = null
    }

    // ---- taps

    /** A tap in the middle (or anywhere on a zoomed page): shows or hides the controls, after the double-tap's wait. */
    fun middleTap() {
        middleTap?.cancel()
        middleTap = scope.launch {
            delay(PageSwipe.TAP_WAIT_MS)
            showControls(!controls)
        }
    }

    fun cancelMiddleTap() {
        middleTap?.cancel()
    }

    // ---- Page view

    fun changeFit(to: ComicFit) {
        if (to == fit) return
        stopZoom()
        fit = to
        viewPage = -1
    }

    fun changeDirection(toRtl: Boolean) {
        if (toRtl == rtl) return
        finishTurn()
        stopZoom()
        offset = 0f
        rtl = toRtl
        viewPage = -1
    }
}
