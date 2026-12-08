package com.trnzdeus.reed.comic

import com.trnzdeus.reed.data.ComicFit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Step 48b: zoom, pan and fit inside a page (the prototype's maths). */
class PageZoomTest {
    // A Pixel-8-like area and a 2:3 page fitted whole: 1000 × 1500 in a 1000 × 2000 area
    private val areaW = 1000f
    private val areaH = 2000f
    private val box = PageFit.screen(1200, 1800, areaW, areaH)

    /** Where page point ([vx], [vy]) (from the page's centre, unzoomed) is on screen with [view]. */
    private fun onScreen(view: PageZoom.View, vx: Float, vy: Float) = (areaW / 2 + view.x + vx * view.zoom) to (areaH / 2 + view.y + vy * view.zoom)

    /** The page point under screen point ([sx], [sy]). */
    private fun under(view: PageZoom.View, sx: Float, sy: Float) = ((sx - areaW / 2 - view.x) / view.zoom) to ((sy - areaH / 2 - view.y) / view.zoom)

    @Test
    fun aDoubleTapZoomsToTwoPointTwoAndTheTappedPointStaysPut() {
        val tap = 600f to 900f
        val point = under(PageZoom.View(), tap.first, tap.second)
        val z = PageZoom.doubleTap(PageZoom.View(), tap.first, tap.second, box, areaW, areaH, PageZoom.View())
        assertEquals(2.2f, z.zoom, 1e-4f)
        val (sx, sy) = onScreen(z, point.first, point.second)
        assertEquals(tap.first, sx, 0.5f)
        assertEquals(tap.second, sy, 0.5f)
        // and again: back to the whole page
        assertEquals(PageZoom.View(), PageZoom.doubleTap(z, 10f, 10f, box, areaW, areaH, PageZoom.View()))
    }

    @Test
    fun aPinchKeepsItsMiddleStillAndStaysBetweenOneAndFour() {
        val start = PageZoom.View(2f, 100f, -50f)
        val mid = 400f to 1200f
        val point = under(start, mid.first, mid.second)
        val z = PageZoom.zoomAt(start, 3f, mid.first, mid.second, box, areaW, areaH)
        val (sx, sy) = onScreen(z, point.first, point.second)
        assertEquals(mid.first, sx, 0.5f)
        assertEquals(mid.second, sy, 0.5f)
        assertEquals(4f, PageZoom.zoomAt(start, 9f, 500f, 1000f, box, areaW, areaH).zoom, 0f)
        assertEquals(1f, PageZoom.zoomAt(start, 0.3f, 500f, 1000f, box, areaW, areaH).zoom, 0f)
    }

    @Test
    fun aTapNearTheEdgeCantPullThePageOffTheScreen() {
        // zooming at the very corner: the page's corner stays at the screen's edge (clamped), never leaves a gap
        val z = PageZoom.zoomAt(PageZoom.View(), 2.2f, 0f, 0f, box, areaW, areaH)
        val (mx, my) = PageZoom.bounds(box, 2.2f, areaW, areaH)
        assertEquals(mx, z.x, 0.01f)
        assertTrue(z.y <= my + 0.01f)
        assertEquals((1000f * 2.2f - 1000f) / 2, mx, 0.01f)
        assertEquals((1500f * 2.2f - 2000f) / 2, my, 0.01f)
    }

    @Test
    fun whileZoomedTheDragMovesThePageAndOnlyThenTheStrip() {
        val view = PageZoom.View(2f, 0f, 0f) // the page is 2000 wide: 500 each way to its edges
        // 300 left: the page moves, the strip doesn't
        val (a, strip1) = PageZoom.drag(view, 0f, -300f, 40f, box, areaW, areaH)
        assertEquals(-300f, a.x, 0f)
        assertEquals(40f, a.y, 0f)
        assertEquals(0f, strip1, 0f)
        // another 300: 200 more reaches the edge, the last 100 goes to the strip (towards the next page)
        val (b, strip2) = PageZoom.drag(a, 0f, -300f, 0f, box, areaW, areaH)
        assertEquals(-500f, b.x, 0f)
        assertEquals(-100f, strip2, 0f)
        // coming back: the strip goes back to its place first, then the page moves
        val (c, strip3) = PageZoom.drag(b, -100f, 150f, 0f, box, areaW, areaH)
        assertEquals(100f, strip3, 0f)
        assertEquals(-450f, c.x, 0f)
        // not zoomed and fitted whole: everything goes to the strip, as in Step 48
        val (d, strip4) = PageZoom.drag(PageZoom.View(), 0f, -80f, 30f, box, areaW, areaH)
        assertEquals(PageZoom.View(), d)
        assertEquals(-80f, strip4, 0f)
    }

    @Test
    fun theFitsGiveTheRightBoxesAndStartingPlaces() {
        // a 2:3 page in a 1000 × 2000 area: Screen fits the width (the page is wider than the area's shape)
        assertEquals(PageFit.Box(0f, 250f, 1000f, 1500f), PageFit.of(ComicFit.SCREEN, 1200, 1800, areaW, areaH))
        assertEquals(PageFit.Box(0f, 250f, 1000f, 1500f), PageFit.of(ComicFit.WIDTH, 1200, 1800, areaW, areaH))
        val tall = PageFit.of(ComicFit.HEIGHT, 1200, 1800, areaW, areaH)
        assertEquals(-166.667f, tall.left, 0.01f)
        assertEquals(0f, tall.top, 0.01f)
        assertEquals(1333.333f, tall.width, 0.01f)
        assertEquals(2000f, tall.height, 0.01f)
        // a spread (2:1): Screen whole; Height pans sideways and starts at the left (or the right, right to left)
        val spread = PageFit.of(ComicFit.HEIGHT, 3600, 1800, areaW, areaH)
        assertEquals(4000f, spread.width, 0.01f)
        assertEquals(1500f, PageZoom.start(ComicFit.HEIGHT, false, spread, areaW, areaH).x, 0.01f)
        assertEquals(-1500f, PageZoom.start(ComicFit.HEIGHT, true, spread, areaW, areaH).x, 0.01f)
        // a long strip (1:3) by Width: starts at its top
        val strip = PageFit.of(ComicFit.WIDTH, 1000, 3000, areaW, areaH)
        assertEquals(3000f, strip.height, 0.01f)
        assertEquals(500f, PageZoom.start(ComicFit.WIDTH, false, strip, areaW, areaH).y, 0.01f)
        assertEquals(PageZoom.View(), PageZoom.start(ComicFit.SCREEN, true, box, areaW, areaH))
        // a page fitted much larger than the screen is decoded at most at twice the screen's area
        val (w, h) = PageFit.decodeSize(8000, 4000, spread, 2f * areaW * areaH)
        assertTrue(w.toFloat() * h <= 2f * areaW * areaH + 4000)
        assertEquals(2f, w.toFloat() / h, 0.01f)
    }

    @Test
    fun theSharpPieceIsTheVisiblePartAtScreenDetail() {
        // a 4000 × 6000 scan fitted whole (1000 × 1500), screen-size picture 1000 wide
        val big = PageFit.screen(4000, 6000, areaW, areaH)
        // not zoomed: nothing to gain
        assertNull(PageZoom.sharpPiece(PageZoom.View(), big, 4000, 6000, 1000, areaW, areaH))
        // 2× in the middle: the page is 2000 × 3000 on screen, so the middle half of its width and two thirds of its height
        val piece = PageZoom.sharpPiece(PageZoom.View(2f, 0f, 0f), big, 4000, 6000, 1000, areaW, areaH)
        assertNotNull(piece!!)
        assertEquals(PageZoom.PieceRect(1000, 1000, 3000, 5000), piece.rect)
        // 2 picture px per screen px: decoded at half size, so about one pixel per screen pixel
        assertEquals(2, piece.sample)
        assertEquals(PageFit.Box(250f, 250f, 500f, 1000f), piece.at)
        // 4×: a quarter of the width, at full detail
        val four = PageZoom.sharpPiece(PageZoom.View(4f, 0f, 0f), big, 4000, 6000, 1000, areaW, areaH)!!
        assertEquals(1, four.sample)
        assertEquals(1000, four.rect.right - four.rect.left)
        // a small picture already shown at full detail: nothing to gain
        assertNull(PageZoom.sharpPiece(PageZoom.View(2f, 0f, 0f), box, 900, 1350, 900, areaW, areaH))
        assertTrue(piece.near(piece.copy(rect = piece.rect.copy(left = 1002))))
        assertFalse(piece.near(four))
    }

    // ---- F3: momentum

    private val density = 2.625f // a Pixel 8

    @Test
    fun aFasterFlingGoesFurtherAndLongerTheWayTheFingerMoved() {
        val slow = PageZoom.Fling.distance(1000f, density)
        val fast = PageZoom.Fling.distance(4000f, density)
        assertTrue(slow > 0f)
        assertTrue(fast > slow * 2f) // distance grows faster than speed, as in Android
        assertEquals(-fast, PageZoom.Fling.distance(-4000f, density), 0.01f)
        assertEquals(0f, PageZoom.Fling.distance(0f, density), 0f)
        assertTrue(PageZoom.Fling.durationMs(fast, density) > PageZoom.Fling.durationMs(slow, density))
        // a list-like feel: a brisk 4000 px/s flick glides somewhere between a quarter and two screens, for 0.5–3 s
        assertTrue(fast in 500f..4000f)
        assertTrue(PageZoom.Fling.durationMs(fast, density) in 500f..3000f)
    }

    @Test
    fun theGlideStartsFastAndSlowsSmoothlyToAStop() {
        assertEquals(0f, PageZoom.Fling.fraction(0f), 0f)
        assertEquals(1f, PageZoom.Fling.fraction(1f), 0f)
        var last = 0f
        var lastStep = Float.MAX_VALUE
        for (i in 1..20) {
            val f = PageZoom.Fling.fraction(i / 20f)
            val step = f - last
            assertTrue("moves on at $i", step >= 0f)
            assertTrue("slows down at $i", step <= lastStep + 1e-4f)
            last = f
            lastStep = step
        }
        assertTrue(PageZoom.Fling.fraction(0.1f) > 0.2f) // most of the way early, like a list
        assertTrue(1f - PageZoom.Fling.fraction(0.95f) < 0.01f) // and almost still at the end
    }

    @Test
    fun aFlingStopsExactlyAtThePagesEdgeAndNeverPastIt() {
        val view = PageZoom.View(2.2f, 0f, 0f)
        val (mx, my) = PageZoom.bounds(box, 2.2f, areaW, areaH)
        val g = PageZoom.fling(view, -20000f, 0f, density, box, areaW, areaH)!!
        assertEquals(-mx, g.at(g.ms).x, 0.01f) // to the edge, not past it
        assertEquals(0f, g.dy, 0f)
        for (t in 0..100) assertTrue(g.at(g.ms * t / 100f).x >= -mx - 0.01f)
        // the cut glide still slows to a soft stop: its last tenth moves far less than its first
        val first = g.at(g.ms * 0.1f).x - g.at(0f).x
        val lastBit = g.at(g.ms).x - g.at(g.ms * 0.9f).x
        assertTrue(kotlin.math.abs(lastBit) < kotlin.math.abs(first) / 10f)
        // already against that edge: nothing to glide
        assertNull(PageZoom.fling(view.copy(x = -mx, y = my), -5000f, 3000f, density, box, areaW, areaH))
        // a gentle fling that stays inside goes its natural distance
        val soft = PageZoom.fling(view, 0f, 800f, density, box, areaW, areaH)!!
        assertEquals(PageZoom.Fling.distance(800f, density), soft.dy, 0.01f)
        assertTrue(soft.dy < my)
    }

    @Test
    fun aSlowLetGoIsAStopAndATouchFreezesTheGlideWhereItIs() {
        val view = PageZoom.View(2f, 0f, 0f)
        assertNull(PageZoom.fling(view, 40f * density, -40f * density, density, box, areaW, areaH))
        val g = PageZoom.fling(view, 3000f, 0f, density, box, areaW, areaH)!!
        // the reader shows at(t) each frame; a touch at t cancels the glide, so the page stays at at(t), between start and end
        val touched = g.at(g.ms / 3f)
        assertTrue(touched.x > 0f && touched.x < g.dx)
        assertEquals(view.zoom, touched.zoom, 0f)
    }

    @Test
    fun aPinchFollowsTheFingersAndGivesWaySoftlyPastItsLimits() {
        val start = PageZoom.View(2f, 0f, 0f)
        val point = under(start, 500f, 1000f)
        // both fingers move 80 px right while spreading: the page point stays between them
        val p = PageZoom.pinch(start, 2.5f, 500f, 1000f, 580f, 1000f, box, areaW, areaH)
        val (sx, sy) = onScreen(p, point.first, point.second)
        assertEquals(580f, sx, 0.5f)
        assertEquals(1000f, sy, 0.5f)
        // past 4×: some give, less than the fingers ask, never past 5×
        val over = PageZoom.pinch(start, 6f, 500f, 1000f, 500f, 1000f, box, areaW, areaH)
        assertTrue(over.zoom > 4f && over.zoom < 5f)
        assertEquals(5f, PageZoom.rubber(100f), 0f)
        assertEquals(0.7f, PageZoom.rubber(0.01f), 1e-6f)
        // letting go eases back into range
        assertEquals(4f, PageZoom.pinchEnd(over, 500f, 1000f, box, areaW, areaH).zoom, 0f)
        val under1 = PageZoom.pinch(start, 0.8f, 500f, 1000f, 500f, 1000f, box, areaW, areaH)
        assertTrue(under1.zoom < 1f)
        assertEquals(PageZoom.View(), PageZoom.pinchEnd(under1, 500f, 1000f, box, areaW, areaH))
        // in range: just where it is
        assertEquals(p, PageZoom.pinchEnd(p, 580f, 1000f, box, areaW, areaH))
    }

    @Test
    fun thePillSaysTheZoom() {
        assertEquals("2.2×", PageZoom.label(2.2f))
        assertEquals("4.0×", PageZoom.label(4f))
        assertTrue(PageZoom.View(1.2f).zoomed)
        assertFalse(PageZoom.View(1.04f).zoomed)
    }
}
