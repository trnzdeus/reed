package com.trnzdeus.reed.book

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** W8 / Step 52b: the picture moment's maths (docs/design.md "Pictures read aloud", prototype v14 `picUpdate()`). Made-up lines. */
class PictureMomentTest {

    // A 300 × 210 picture (the prototype's) with two read lines, each word timed
    private val l1 = PictureMoment.Line(38f, 137f, 238f, 150f, "Do not light the lamp", longArrayOf(10_000, 10_300, 10_600, 10_900, 11_100))
    private val l2 = PictureMoment.Line(56f, 156f, 166f, 169f, "of the moon.", longArrayOf(11_500, 11_700, 11_900))
    private val m = PictureMoment(3, 0, 300f, 210f, listOf(l1, l2))

    @Test
    fun theMomentRunsFromBeforeTheFirstWordToAfterTheLast() {
        assertEquals(10_000L, m.startMs)
        assertEquals(11_900L + PictureMomentStyle.LAST_WORD_MS, m.endMs)
        assertFalse(m.isActive(10_000 - 700))
        assertTrue(m.isActive(10_000 - 699))
        assertTrue(m.isActive(m.endMs + 899))
        assertFalse(m.isActive(m.endMs + 900))
        assertFalse("the band waits for 0.15 s before the first word", m.isReading(9_800))
        assertTrue(m.isReading(9_850))
        assertFalse(m.isReading(m.endMs))
    }

    @Test
    fun theBandFadesInAndOut() {
        assertEquals(0f, m.bandAlpha(9_000), 0f)
        assertEquals(1f, m.bandAlpha(9_850), 0f)
        assertEquals(1f, m.bandAlpha(m.endMs), 0f)
        assertEquals(0.5f, m.bandAlpha(m.endMs + 175), 0.01f)
        assertEquals(0f, m.bandAlpha(m.endMs + 350), 0f)
    }

    @Test
    fun theSweepFollowsEachTimedWord() {
        assertEquals(0f, m.position(9_000), 0f)
        assertEquals("word 2 (\"not\") starts at character 3", 3f, m.position(10_300), 0.01f)
        assertEquals("word 5 (\"lamp\") at 17", 17f, m.position(11_100), 0.01f)
        // line 2 starts after line 1's 21 characters + the line break
        assertEquals(22f, m.position(11_500), 0.01f)
        assertEquals(m.chars.toFloat(), m.position(m.endMs), 0f)
        // it never goes back
        var last = -1f
        for (t in 9_000L..13_000L step 25) { val p = m.position(t); assertTrue(p >= last); last = p }
    }

    @Test
    fun wordsThatDontMatchTheTextAreSpreadEvenly() {
        val odd = PictureMoment(0, 0, 100f, 100f, listOf(PictureMoment.Line(0f, 0f, 100f, 10f, "abcdefghij", longArrayOf(0, 1_000))))
        assertEquals(5f, odd.position(1_000), 0.01f)
        assertEquals(10f, odd.position(1_000 + PictureMomentStyle.LAST_WORD_MS), 0.01f)
    }

    @Test
    fun theWashCoversWhatIsStillToCome() {
        // before line 1: fully washed, no edge
        val before = m.wash(0, 0f)!!
        assertFalse(before.withEdge)
        assertTrue(before.edgeFrom < l1.x0)
        // halfway through line 1: an edge round the sweep point, solid to the end of the line
        val pos = m.position(10_600)
        val w = m.wash(0, pos)!!
        assertTrue(w.withEdge)
        val sx = m.sweepX(0, pos)
        assertEquals(sx - 6f, w.edgeFrom, 0.01f)
        assertEquals(sx + 6f, w.solidFrom, 0.01f)
        assertTrue(w.to >= l1.x1)
        // line 1 finished: no wash; line 2 not reached: fully washed
        val later = m.position(11_600)
        assertNull(m.wash(0, later))
        assertNotNull(m.wash(1, later))
        assertNull(m.wash(1, m.chars.toFloat()))
    }

    @Test
    fun theBandIsTheLinesCombinedBoxPadded() {
        val b = m.band()
        assertEquals(38f - 5f, b.x0, 0.01f)
        assertEquals(238f + 5f, b.x1, 0.01f)
        assertEquals(137f - 3f, b.y0, 0.01f)
        assertEquals(169f + 3f, b.y1, 0.01f)
    }

    @Test
    fun itZoomsOnlyWhenTheWordsAreSmallerThanTheText() {
        // shown 300 px wide: a 13-unit line is 13 px, the text 40 px → zoom, capped at 2.2×
        val small = m.target(10_100, displayW = 300f, textPx = 40f, zoomAllowed = true)
        assertEquals(PictureMomentStyle.ZOOM_MAX, small.scale, 0f)
        assertEquals("centred on line 1's height", 143.5f, small.cy, 0.01f)
        // shown 900 px wide: 39 px lines vs 1.15 × 30 px text → already big enough
        assertEquals(1f, m.target(10_100, 900f, 30f, true).scale, 0f)
        // not following / reduced motion / whole picture asked for: never
        assertEquals(1f, m.target(10_100, 300f, 40f, zoomAllowed = false).scale, 0f)
        // outside the moment: the whole picture
        assertEquals(1f, m.target(20_000, 300f, 40f, true).scale, 0f)
        // just enough smaller: zooms until the line matches
        val just = m.target(10_100, 300f, 13f, true)
        assertEquals(13f * 1.15f / 13f, just.scale, 0.001f)
    }

    @Test
    fun aWideLineIsTravelledAlongAShortOneIsCentred() {
        val start = m.target(10_000, 300f, 40f, true)
        val end = m.target(11_200, 300f, 40f, true)
        assertTrue("the view moves right along line 1", end.cx > start.cx)
        val vw = 300f / start.scale
        val margin = 8f
        assertTrue("never past the line's start", start.cx - vw / 2 >= l1.x0 - margin - 0.01f)
        assertTrue("never past the line's end", end.cx + vw / 2 <= l1.x1 + margin + 0.01f)
        // line 2 (110 wide) + margins fits in 136 units: centred
        val second = m.target(11_700, 300f, 40f, true)
        assertEquals(56f + 55f, second.cx, 0.01f)
    }

    @Test
    fun theCameraEasesAndStaysInsideThePicture() {
        val whole = m.whole()
        val to = m.target(10_100, 300f, 40f, true)
        val a = m.ease(whole, to, 0.2f) // only 50 ms counts per step
        assertTrue(a.scale > 1f && a.scale < to.scale)
        var c = whole
        repeat(200) { c = m.ease(c, to, 0.016f) }
        assertEquals(to.scale, c.scale, 0.01f)
        // about 63% of the way in 0.2 s
        var d = whole
        repeat(10) { d = m.ease(d, to, 0.02f) }
        assertEquals(0.632f, (d.scale - 1f) / (to.scale - 1f), 0.01f)
        // a target at the edge is kept inside: half the view each side
        val edge = m.ease(PictureMoment.Camera(2f, 0f, 0f), PictureMoment.Camera(2f, 0f, 0f), 0.016f)
        assertEquals(75f, edge.cx, 0.01f)
        assertEquals(52.5f, edge.cy, 0.01f)
    }

    @Test
    fun talkBackReadsTheCaptionAndTheWords() {
        assertEquals("Picture: A ledger. Words in the picture: Do not light the lamp of the moon.", m.describe("A ledger."))
        assertEquals("Picture.", PictureMoment.describe(null, emptyList()))
    }

    @Test
    fun theOcrFrameMatchesHowThePicturePassReadIt() {
        assertEquals(1200f to 800f, PictureMoment.frameFor(1200, 800))
        // 6000 × 3000: sampled by 4 → 1500 × 750, then scaled to 1280 on the long side
        assertEquals(1280f to 640f, PictureMoment.frameFor(6000, 3000))
    }

    @Test
    fun thePaperColourIsTheBrightHalf() {
        val paper = 0xFFECDFC2.toInt()
        val ink = 0xFF202020.toInt()
        val px = IntArray(10 * 4) { if (it % 3 == 0) ink else paper }
        assertEquals(0xECDFC2, PictureMoment.paperColor(px, 10, 4, 0, 0, 10, 4))
        assertNull(PictureMoment.paperColor(px, 10, 4, 5, 5, 5, 6))
        // light letters on a red poster: the paper is the red, which covers more of the line
        val red = 0xFFC3352E.toInt()
        val cream = 0xFFF3E0AA.toInt()
        val poster = IntArray(10 * 4) { if (it % 3 == 0) cream else red }
        assertEquals(0xC3352E, PictureMoment.paperColor(poster, 10, 4, 0, 0, 10, 4))
        // one flat colour
        assertEquals(0xC3352E, PictureMoment.paperColor(IntArray(4) { red }, 2, 2, 0, 0, 2, 2))
    }

    @Test
    fun linesWithoutWordsAreLeftOut() {
        val none = PictureMoment(0, 0, 100f, 100f, listOf(PictureMoment.Line(0f, 0f, 1f, 1f, "x", LongArray(0))))
        assertTrue(none.isEmpty)
        assertFalse(none.isActive(0))
    }
}
