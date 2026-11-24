package com.trnzdeus.reed.book

import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.player.PillText
import com.trnzdeus.reed.player.SheetMath
import com.trnzdeus.reed.ui.BookTitles
import com.trnzdeus.reed.ui.SplitTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pure rules of the Book screen, the player sheet and the pill. */
class StepTwentyFourMathTest {

    @Test
    fun longTitlesSplitAtTheFirstColon() {
        assertEquals(SplitTitle("Dawnshard", "From the Stormlight Archive"), BookTitles.split("Dawnshard: From the Stormlight Archive"))
        assertEquals(SplitTitle("A: B", null).copy(title = "A", subtitle = "B: C"), BookTitles.split("A: B: C"))
        assertEquals(SplitTitle("Plain Title", null), BookTitles.split("Plain Title"))
        assertEquals(SplitTitle("Ends with:", null), BookTitles.split("Ends with:"))
        assertEquals(SplitTitle(":Starts", null), BookTitles.split(":Starts"))
    }

    @Test
    fun sheetOpennessInsetCornersAndFades() {
        assertEquals(0f, SheetMath.openness(SheetMath.MINI_OFFSET), 0.001f)
        assertEquals(1f, SheetMath.openness(0f), 0.001f)
        assertEquals(0.5f, SheetMath.openness(SheetMath.MINI_OFFSET / 2), 0.001f)
        assertEquals(12f, SheetMath.inset(0f), 0.001f)
        assertEquals(0f, SheetMath.inset(1f), 0.001f)
        assertEquals(28f, SheetMath.bottomCorner(0f), 0.001f)
        assertEquals(0f, SheetMath.bottomCorner(1f), 0.001f)
        assertEquals(0f, SheetMath.miniAlpha(0.5f), 0.001f) // the pill's row is gone before halfway
        assertEquals(0f, SheetMath.fullAlpha(0.25f), 0.001f) // the full controls start at a quarter
        assertEquals(1f, SheetMath.fullAlpha(1f), 0.001f)
    }

    @Test
    fun sheetLetsGoTapFlickOrNearerEnd() {
        val closed = SheetMath.MINI_OFFSET
        assertTrue("a tap opens a closed sheet", SheetMath.settleOpen(closed, 0f, moved = 2f, wasOpen = false))
        assertFalse("a tap closes an open sheet", SheetMath.settleOpen(0f, 0f, moved = 2f, wasOpen = true))
        assertTrue("a quick flick up opens it, even from low down", SheetMath.settleOpen(closed - 30, -900f, 30f, false))
        assertFalse("a quick flick down closes it", SheetMath.settleOpen(20f, 900f, 30f, true))
        assertTrue("slow, past the middle: open", SheetMath.settleOpen(closed * 0.4f, -100f, 100f, false))
        assertFalse("slow, not past the middle: closed", SheetMath.settleOpen(closed * 0.6f, -100f, 100f, false))
        assertEquals(-10f, SheetMath.rubberBand(-40f), 0.001f)
        assertEquals(closed + 10f, SheetMath.rubberBand(closed + 40f), 0.001f)
        assertEquals(100f, SheetMath.rubberBand(100f), 0.001f)
    }

    @Test
    fun followingGlidesTheSameAtAnyFrameRate() {
        // Line 1,000 px down; visible area 0–1,500 px → it should sit at 600 px: 400 px to go
        assertEquals(400f, FollowMath.distance(1_000f, 0f, 1_500f), 0.001f)
        // One 60-fps frame moves 8.5% of it; two 120-fps frames end up in the same place as one 60-fps frame
        val at60 = FollowMath.step(400f, 16_666_667)
        assertEquals(34f, at60, 0.1f)
        val first = FollowMath.step(400f, 8_333_333)
        val second = FollowMath.step(400f - first, 8_333_333)
        assertEquals(at60, first + second, 0.1f)
        assertEquals(0f, FollowMath.step(0.2f, 16_666_667), 0f) // close enough: stop
        assertTrue(FollowMath.isFar(3_000f, 1_500f))
        assertFalse(FollowMath.isFar(600f, 1_500f))
    }

    private val hour = 3_600_000L
    private val chapters = listOf(
        BookChapter("Opening Credits", 0, 60_000),
        BookChapter("1", 60_000, 3 * hour, epubChapter = 3, epubTitle = "Chapter 1"),
        BookChapter("18", 3 * hour, 4 * hour, epubChapter = 25),
    )

    @Test
    fun pillWordsAndNumbers() {
        assertEquals("Ch 18", PillText.chapterShort(chapters, 3 * hour + 5))
        assertEquals("Ch 1", PillText.chapterShort(chapters, 2 * hour))
        assertNull(PillText.chapterShort(emptyList(), 0))
        assertEquals("CHAPTER 18 OF 2", PillText.eyebrow(chapters, 2)) // Step 48: the opening credits aren't counted
        assertNull(PillText.eyebrow(chapters, 0))
        assertEquals("Opening Credits", PillText.chapterShort(chapters, 10_000))
        // 30 min of the chapter left: at 1× "30:00", at 1.75× 17:08 (1,028.57 s, rounded down)
        val position = 4 * hour - 30 * 60_000
        assertEquals("30:00", PillText.chapterLeft(chapters, position, 1f))
        assertEquals("17:08", PillText.chapterLeft(chapters, position, 1.75f))
        assertEquals("80%", PillText.percent(8_070, 10_000))
        assertEquals("0%", PillText.percent(5, null))
        // Scrubber: halfway through chapter "18" (3 h … 4 h)
        assertEquals(0.5f, PillText.chapterFraction(chapters, 3 * hour + hour / 2, 4 * hour), 0.001f)
        assertEquals(3 * hour + hour / 4, PillText.positionInChapter(chapters, 3 * hour + 10, 4 * hour, 0.25f))
    }

    /** Step 39c: empty opening credits (an intro read straight into chapter 1) aren't counted or listed. */
    @Test
    fun emptyCreditsAreNotCountedOrListed() {
        val chapters = listOf(
            BookChapter("Opening Credits", 0, 0),
            BookChapter("STORY OF THE DOOR", 0, 855_000, epubChapter = 2, epubTitle = "STORY OF THE DOOR"),
            BookChapter("SEARCH FOR MR. HYDE", 855_000, 2_013_000, epubChapter = 3, epubTitle = "SEARCH FOR MR. HYDE"),
            BookChapter("End Credits", 2_013_000, 2_013_000),
        )
        assertEquals("Ch 1", PillText.chapterShort(chapters, 10_000))
        assertEquals("CHAPTER 2 OF 2", PillText.eyebrow(chapters, 2))
        val lines = chapterLines(chapters, 10_000) { chapters[it].epubTitle ?: "" }
        assertEquals(listOf("01", "02"), lines.map { it.number })
    }
}
