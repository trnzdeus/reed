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
    const val SHARP_AFTER_MS = 150L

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
