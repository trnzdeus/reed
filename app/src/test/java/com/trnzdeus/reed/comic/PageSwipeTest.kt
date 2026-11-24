package com.trnzdeus.reed.comic

import com.trnzdeus.reed.comic.PageSwipe.Release
import com.trnzdeus.reed.comic.PageSwipe.Tap
import org.junit.Assert.assertEquals
import org.junit.Test

/** Step 48: how the page strip answers the finger (the prototype's numbers). */
class PageSwipeTest {
    private val w = 1000f

    @Test
    fun theStripFollowsTheFingerAndRubberBandsAtBothEnds() {
        assertEquals(-120f, PageSwipe.drag(0f, -120f, page = 3, count = 12), 0f)
        assertEquals(120f, PageSwipe.drag(0f, 120f, page = 3, count = 12), 0f)
        assertEquals(35f, PageSwipe.drag(0f, 100f, page = 0, count = 12), 1e-4f) // nothing before page 1
        assertEquals(-35f, PageSwipe.drag(0f, -100f, page = 11, count = 12), 1e-4f) // nothing after the last
        assertEquals(-100f, PageSwipe.drag(0f, -100f, page = 0, count = 12), 0f) // page 1 forwards is fine
        // pulled back across the middle: only the part past it is damped
        assertEquals(17.5f, PageSwipe.drag(-20f, 70f, page = 0, count = 12), 1e-4f)
    }

    @Test
    fun aSlowDragTurnsPastSixteenPercent() {
        assertEquals(Release.Stay, PageSwipe.release(-150f, 0f, w, 3, 12))
        assertEquals(Release.Turn(4), PageSwipe.release(-170f, 0f, w, 3, 12))
        assertEquals(Release.Turn(2), PageSwipe.release(170f, 0f, w, 3, 12))
    }

    @Test
    fun aQuickFlickTurnsAndAFlickBackCancels() {
        assertEquals(Release.Turn(4), PageSwipe.release(-40f, -0.5f, w, 3, 12)) // short but quick
        assertEquals(Release.Stay, PageSwipe.release(-40f, -0.3f, w, 3, 12)) // short and not quick enough
        assertEquals(Release.Stay, PageSwipe.release(-300f, 0.2f, w, 3, 12)) // far, but flicked back
        assertEquals(Release.Turn(4), PageSwipe.release(-300f, 0.1f, w, 3, 12)) // far, a slight drift back is no flick
    }

    @Test
    fun pastTheLastPageIsTheEndAndBeforeTheFirstStays() {
        assertEquals(Release.End, PageSwipe.release(-200f, -1f, w, 11, 12))
        assertEquals(Release.Stay, PageSwipe.release(200f, 1f, w, 0, 12))
    }

    @Test
    fun theOuterTwentyEightPercentTurnsAndTheMiddleShowsTheControls() {
        assertEquals(Tap.Previous, PageSwipe.tap(270f, w))
        assertEquals(Tap.Middle, PageSwipe.tap(290f, w))
        assertEquals(Tap.Middle, PageSwipe.tap(710f, w))
        assertEquals(Tap.Next, PageSwipe.tap(730f, w))
    }

    @Test
    fun aPageFitsTheScreenWholeAndIsDecodedAtThatSize() {
        val box = PageFit.screen(4000, 6000, 1080f, 2400f)
        assertEquals(1080f, box.width, 0.01f)
        assertEquals(1620f, box.height, 0.01f)
        assertEquals(390f, box.top, 0.01f)
        assertEquals(1080 to 1620, PageFit.decodeSize(4000, 6000, box)) // never the full 4000 × 6000
        val spread = PageFit.screen(2400, 1200, 1080f, 2400f)
        assertEquals(540f, spread.height, 0.01f)
        assertEquals(400 to 600, PageFit.decodeSize(400, 600, PageFit.screen(400, 600, 1080f, 2400f))) // small: as it is
    }
}
