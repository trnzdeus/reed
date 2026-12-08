package com.trnzdeus.reed.comic

import com.trnzdeus.reed.data.ComicFit
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Zoom and pan inside a page (Step 48b, design.md "Comics" › Page reader; the prototype's cmZoomAt / cmBounds / cmClamp).
 * Pure Kotlin: tested on the Mac.
 *
 * A page's [PageFit.Box] is centred on the area; [View] moves it by ([View.x], [View.y]) px and scales it by [View.zoom]
 * around its centre. Everything is in the area's px (0, 0 = its top-left corner).
 */
object PageZoom {
    const val MIN = 1f
    const val MAX = 4f
    /** Double-tap zooms to this (design: "~2.2×"). */
    const val DOUBLE_TAP = 2.2f
    /** Above this the page counts as zoomed (the pill shows, edge taps stop turning). */
    const val ZOOMED = 1.05f
    /** Two taps this close in time and place are a double-tap. */
    const val DOUBLE_TAP_MS = 300L
    const val DOUBLE_TAP_SLOP_DP = 30f
    /** The sharp piece is decoded this long after zooming or panning stops. */
    const val SHARP_AFTER_MS = 100L

    data class View(val zoom: Float = 1f, val x: Float = 0f, val y: Float = 0f) {
        val zoomed: Boolean get() = zoom > ZOOMED
    }

    /** How far the page can move each way (px): half of how much larger than the area it is, zoomed. */
    fun bounds(box: PageFit.Box, zoom: Float, areaW: Float, areaH: Float): Pair<Float, Float> =
        max(0f, (box.width * zoom - areaW) / 2) to max(0f, (box.height * zoom - areaH) / 2)

    fun clamp(view: View, box: PageFit.Box, areaW: Float, areaH: Float): View {
        val (mx, my) = bounds(box, view.zoom, areaW, areaH)
        return view.copy(x = view.x.coerceIn(-mx, mx).plain(), y = view.y.coerceIn(-my, my).plain())
    }

    /** −0 as 0 (so an unmoved view equals [View]()). */
    private fun Float.plain(): Float = if (this == 0f) 0f else this

    /**
     * The part of a page shown first with [fit]: Screen the whole page; Width its top; Height the side you start reading
     * from (left, or right for right to left). Not zoomed.
     */
    fun start(fit: ComicFit, rtl: Boolean, box: PageFit.Box, areaW: Float, areaH: Float): View {
        val (mx, my) = bounds(box, 1f, areaW, areaH)
        return when (fit) {
            ComicFit.SCREEN -> View()
            ComicFit.WIDTH -> View(y = my)
            ComicFit.HEIGHT -> View(x = if (rtl) -mx else mx)
        }
    }

    /**
     * Zooms to [zoom] keeping the page point under ([px], [py]) where it is (a double-tap's point, a pinch's middle),
     * starting from [from]. Clamped to [MIN]–[MAX] and to the page's edges.
     */
    fun zoomAt(from: View, zoom: Float, px: Float, py: Float, box: PageFit.Box, areaW: Float, areaH: Float): View {
        val z = zoom.coerceIn(MIN, MAX)
        val cx = areaW / 2
        val cy = areaH / 2
        // the point on the page (from its centre, unzoomed) under the finger
        val vx = (px - cx - from.x) / from.zoom
        val vy = (py - cy - from.y) / from.zoom
        return clamp(View(z, px - cx - vx * z, py - cy - vy * z), box, areaW, areaH)
    }

    /**
     * The finger moved ([dx], [dy]) px. Sideways, the strip first goes back towards its place if it was pulled
     * ([strip] ≠ 0); then the page moves inside its edges; what's left past an edge moves the strip (so a zoomed page only
     * turns once its edge is reached). Up and down only moves the page. Returns the new view and how far to move the strip.
     */
    fun drag(view: View, strip: Float, dx: Float, dy: Float, box: PageFit.Box, areaW: Float, areaH: Float): Pair<View, Float> {
        val (mx, my) = bounds(box, view.zoom, areaW, areaH)
        var d = dx
        var stripDx = 0f
        if (strip != 0f) {
            val ns = strip + d
            if (strip * ns <= 0f) {
                stripDx = -strip
                d = ns
            } else {
                stripDx = d
                d = 0f
            }
        }
        var x = view.x
        if (d != 0f) {
            val nx = x + d
            x = nx.coerceIn(-mx, mx)
            stripDx += nx - x
        }
        return View(view.zoom, x.plain(), (view.y + dy).coerceIn(-my, my).plain()) to stripDx
    }

    /** [from] → [to] at [t] (0–1): for the double-tap's glide. */
    fun lerp(from: View, to: View, t: Float): View =
        View(from.zoom + (to.zoom - from.zoom) * t, from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t)

    /** A double-tap at ([px], [py]): zoom in to [DOUBLE_TAP] there, or back out when zoomed. */
    fun doubleTap(view: View, px: Float, py: Float, box: PageFit.Box, areaW: Float, areaH: Float, unzoomed: View): View =
        if (view.zoomed) clamp(unzoomed, box, areaW, areaH) else zoomAt(view, DOUBLE_TAP, px, py, box, areaW, areaH)

    // ---- F3: momentum (a fling after a drag) and a pinch that follows the fingers

    /** How long a double-tap's or a pinch's ease back glides (ms; design.md "Comics": ~250 ms, ease-out). */
    const val ZOOM_GLIDE_MS = 250
    /** A pinch past [MIN] / [MAX] gives way this much of the extra (then eases back on letting go). */
    private const val RUBBER = 0.35f
    private const val RUBBER_LOW = MIN * 0.7f
    private const val RUBBER_HIGH = MAX * 1.25f

    /** The zoom a pinch shows for the fingers' [zoom]: past 1× or 4× it gives way less and less (a soft limit). */
    fun rubber(zoom: Float): Float = when {
        zoom < MIN -> max(RUBBER_LOW, MIN - (MIN - zoom) * RUBBER)
        zoom > MAX -> min(RUBBER_HIGH, MAX + (zoom - MAX) * RUBBER)
        else -> zoom
    }

    /**
     * A pinch: [zoom] from [from] (the view when the pinch started at [startX], [startY]), the fingers' middle now at
     * ([midX], [midY]). The page point that was between the fingers stays between them (it moves with them); the zoom gives
     * way softly past 1× and 4× ([rubber]); the page never leaves a gap at its edges.
     */
    fun pinch(
        from: View, zoom: Float, startX: Float, startY: Float, midX: Float, midY: Float,
        box: PageFit.Box, areaW: Float, areaH: Float,
    ): View {
        val z = rubber(zoom)
        val vx = (startX - areaW / 2 - from.x) / from.zoom
        val vy = (startY - areaH / 2 - from.y) / from.zoom
        return clamp(View(z, midX - areaW / 2 - vx * z, midY - areaH / 2 - vy * z), box, areaW, areaH)
    }

    /** Letting go of a pinch: past 1× or 4× it eases back into range around the fingers' last middle; else just clamped. */
    fun pinchEnd(view: View, midX: Float, midY: Float, box: PageFit.Box, areaW: Float, areaH: Float): View =
        if (view.zoom in MIN..MAX) clamp(view, box, areaW, areaH)
        else zoomAt(view, view.zoom.coerceIn(MIN, MAX), midX, midY, box, areaW, areaH)

    /**
     * Android's own fling (the same feel as scrolling a list): OverScroller's / Compose's spline-based decay, ported so the
     * maths is tested on the Mac. A finger speed in px/s gives a distance and a duration; the glide follows the spline.
     */
    object Fling {
        private const val INFLEXION = 0.35f
        private const val START_TENSION = 0.5f
        private const val END_TENSION = 1.0f
        private const val P1 = START_TENSION * INFLEXION
        private const val P2 = 1f - END_TENSION * (1f - INFLEXION)
        private const val SAMPLES = 100
        /** Android's ViewConfiguration.getScrollFriction(). */
        private const val FRICTION = 0.015f
        private val DECELERATION = (ln(0.78) / ln(0.9)).toFloat()
        /** Slower than this (dp/s) is a stop, not a fling (Android's minimum fling speed is 50 dp/s). */
        const val MIN_DP_PER_S = 50f

        private val positions = FloatArray(SAMPLES + 1).also { pos ->
            var xMin = 0f
            for (i in 0 until SAMPLES) {
                val alpha = i.toFloat() / SAMPLES
                var xMax = 1f
                var x: Float
                var coef: Float
                while (true) {
                    x = xMin + (xMax - xMin) / 2f
                    coef = 3f * x * (1f - x)
                    val tx = coef * ((1f - x) * P1 + x * P2) + x * x * x
                    if (abs(tx - alpha) < 1e-5f) break
                    if (tx > alpha) xMax = x else xMin = x
                }
                pos[i] = coef * ((1f - x) * START_TENSION + x) + x * x * x
            }
            pos[SAMPLES] = 1f
        }

        private fun physical(density: Float): Float = 9.80665f * 39.37f * density * 160f * 0.84f

        /** How far (px, signed) a fling at [velocity] px/s travels before it stops. */
        fun distance(velocity: Float, density: Float): Float {
            if (velocity == 0f) return 0f
            val k = FRICTION * physical(density)
            val l = ln(INFLEXION * abs(velocity) / k)
            return Math.copySign((k * kotlin.math.exp(DECELERATION / (DECELERATION - 1f) * l)).toDouble(), velocity.toDouble()).toFloat()
        }

        /** How long (ms) a fling that travels [distance] px takes. */
        fun durationMs(distance: Float, density: Float): Float {
            if (distance == 0f) return 0f
            val k = FRICTION * physical(density)
            val l = ln(abs(distance) / k) * (DECELERATION - 1f) / DECELERATION
            return 1000f * kotlin.math.exp(l / (DECELERATION - 1f))
        }

        /** The share (0–1) of the distance travelled at time share [t] (0–1): fast at first, slowing smoothly to 0. */
        fun fraction(t: Float): Float {
            if (t <= 0f) return 0f
            if (t >= 1f) return 1f
            val i = (SAMPLES * t).toInt()
            val tInf = i.toFloat() / SAMPLES
            val dInf = positions[i]
            val dSup = positions[i + 1]
            return dInf + (t - tInf) * (dSup - dInf) * SAMPLES
        }
    }

    /**
     * A page gliding after a fling: each axis travels its own [dx] / [dy] (px) in [msX] / [msY] along Android's fling
     * curve, from [from]. A fling that would run past the page's edge is cut to end exactly there, slowing to a soft stop
     * (no bounce); it never moves the strip, so it never turns the page.
     */
    data class Glide(val from: View, val dx: Float, val dy: Float, val msX: Float, val msY: Float) {
        val ms: Float get() = max(msX, msY)
        fun at(ms: Float): View = View(
            from.zoom,
            (from.x + dx * Fling.fraction(if (msX > 0f) ms / msX else 1f)).plain(),
            (from.y + dy * Fling.fraction(if (msY > 0f) ms / msY else 1f)).plain(),
        )
    }

    /**
     * The glide after letting go of a drag at ([vx], [vy]) px/s, or null when there's nothing to glide (too slow, or
     * already against the edges it's thrown at). [density] = px per dp.
     */
    fun fling(view: View, vx: Float, vy: Float, density: Float, box: PageFit.Box, areaW: Float, areaH: Float): Glide? {
        val min = Fling.MIN_DP_PER_S * density
        if (abs(vx) < min && abs(vy) < min) return null
        val (mx, my) = bounds(box, view.zoom, areaW, areaH)
        fun axis(v: Float, at: Float, edge: Float): Float {
            if (abs(v) < min) return 0f
            val d = Fling.distance(v, density)
            return (at + d).coerceIn(-edge, edge) - at
        }
        val dx = axis(vx, view.x, mx)
        val dy = axis(vy, view.y, my)
        if (abs(dx) < 0.5f && abs(dy) < 0.5f) return null
        return Glide(view, dx, dy, Fling.durationMs(dx, density), Fling.durationMs(dy, density))
    }

    /** What the pill says: "2.2×". */
    fun label(zoom: Float): String = "%.1f×".format(java.util.Locale.ROOT, zoom)

    /**
     * The visible part of a page, for the sharp piece: a rectangle in the picture's own pixels, and the power-of-two
     * shrink to decode it with (the largest that still gives at least one picture pixel per screen pixel). Null when the
     * screen-size picture is already as sharp as it can be shown ([decodedW] px wide, of a [pageW] px picture) or nothing
     * of the page is on screen.
     */
    fun sharpPiece(view: View, box: PageFit.Box, pageW: Int, pageH: Int, decodedW: Int, areaW: Float, areaH: Float): Piece? {
        if (pageW <= 0 || pageH <= 0 || box.width <= 0f) return null
        val shownW = box.width * view.zoom // the page's width on screen (px)
        // the screen-size picture already has a pixel for every screen pixel (or every picture pixel): nothing to gain
        if (decodedW >= min(pageW.toFloat(), shownW) * 0.95f) return null
        // the area's corners in the page's own (unzoomed) coordinates: 0..box.width × 0..box.height
        fun toPage(sx: Float, sy: Float): Pair<Float, Float> =
            ((sx - areaW / 2 - view.x) / view.zoom + box.width / 2) to ((sy - areaH / 2 - view.y) / view.zoom + box.height / 2)
        val (l, t) = toPage(0f, 0f)
        val (r, b) = toPage(areaW, areaH)
        val left = max(0f, l)
        val top = max(0f, t)
        val right = min(box.width, r)
        val bottom = min(box.height, b)
        if (right - left < 1f || bottom - top < 1f) return null
        val f = pageW / box.width // picture px per page px
        val perScreenPx = f / view.zoom // picture px per screen px
        val sample = if (perScreenPx < 2f) 1 else 2f.pow(floor(ln(perScreenPx) / ln(2f))).toInt().coerceAtLeast(1)
        val px = PieceRect(
            (left * f).toInt().coerceIn(0, pageW - 1),
            (top * f).toInt().coerceIn(0, pageH - 1),
            (right * f).toInt().coerceIn(1, pageW),
            (bottom * f).toInt().coerceIn(1, pageH),
        )
        if (px.right <= px.left || px.bottom <= px.top) return null
        // where that piece is drawn on the page (page px, unzoomed: the page's own zoom scales it up)
        return Piece(px, sample, PageFit.Box(px.left / f, px.top / f, (px.right - px.left) / f, (px.bottom - px.top) / f))
    }

    /** A rectangle in a picture's pixels. */
    data class PieceRect(val left: Int, val top: Int, val right: Int, val bottom: Int)

    /** A sharp piece to decode: [rect] of the picture at 1/[sample] size, drawn at [at] on the page. */
    data class Piece(val rect: PieceRect, val sample: Int, val at: PageFit.Box) {
        /** Roughly the same piece (no need to decode again). */
        fun near(other: Piece?): Boolean = other != null && other.sample == sample &&
            abs(other.rect.left - rect.left) < 4 && abs(other.rect.top - rect.top) < 4 &&
            abs(other.rect.right - rect.right) < 4 && abs(other.rect.bottom - rect.bottom) < 4
    }
}
