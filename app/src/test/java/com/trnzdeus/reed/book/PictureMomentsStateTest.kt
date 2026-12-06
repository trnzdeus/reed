package com.trnzdeus.reed.book

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** W8: which picture moment is on, the whole-picture tap resetting, and the sentence before a read picture. Made-up times. */
class PictureMomentsStateTest {

    private fun moment(first: Long) = PictureMoment(0, 0, 300f, 200f,
        listOf(PictureMoment.Line(10f, 10f, 200f, 20f, "one two", longArrayOf(first, first + 500))))

    @Test
    fun theMomentOnNowIsFoundAndTheWholeTapResets() {
        val s = PictureMoments()
        s.byRow = mapOf(4 to moment(10_000), 9 to moment(30_000))
        s.update(5_000)
        assertNull(s.activeRow)
        s.update(9_500)
        assertEquals(4, s.activeRow)
        s.whole = true
        s.update(10_200)
        assertTrue("the tap holds during the moment", s.whole)
        s.update(20_000)
        assertNull(s.activeRow)
        assertFalse("and resets when it ends", s.whole)
        s.update(30_100)
        assertEquals(9, s.activeRow)
        assertEquals(30_100L, s.clock.longValue)
    }

    @Test
    fun theSentenceBeforeAReadPictureIsSaidInFull() {
        val s = PictureMoments()
        s.byRow = mapOf(4 to moment(10_000))
        s.update(9_500)
        assertFalse("the picture's words haven't started", s.readingPictureAfter(8_000, 9_500))
        s.update(10_100)
        assertTrue(s.readingPictureAfter(8_000, 10_100))
        assertFalse("a sentence that starts after the picture's words isn't touched", s.readingPictureAfter(10_050, 10_100))
        s.update(11_000) // past the last word (10 500 + 400 ms) but still inside the moment's 0.9 s tail
        assertFalse(s.readingPictureAfter(8_000, 11_000))
    }

    /** W8b: sentence 0 starts before the picture, 1 is an unread caption laid over its words, 2 starts after them. */
    private val starts = longArrayOf(6_000, 10_050, 11_200)
    private fun startAt(i: Int): Long? = starts.getOrNull(i)

    @Test
    fun anUnreadCaptionOverThePicturesWordsIsNotTinted() {
        val s = PictureMoments()
        s.byRow = mapOf(4 to moment(10_000)) // words at 10 000 and 10 500, done at 10 900
        s.update(9_500)
        assertEquals("before the words: the timeline's answer", 1, s.shownSentence(1, 9_500, ::startAt))
        s.update(10_200)
        assertEquals("while the words are read: the sentence before the picture", 0, s.shownSentence(1, 10_200, ::startAt))
        assertTrue("…which is said in full", s.readingPictureAfter(starts[0], 10_200))
        s.update(10_800)
        assertEquals(0, s.shownSentence(1, 10_800, ::startAt))
        s.update(11_000)
        assertEquals("after the last word: the timeline's answer again", 1, s.shownSentence(1, 11_000, ::startAt))
        s.update(11_300)
        assertEquals("a sentence after the words is never touched", 2, s.shownSentence(2, 11_300, ::startAt))
    }

    @Test
    fun captionsAtTheChaptersStartLeaveNoTint() {
        val s = PictureMoments()
        s.byRow = mapOf(4 to moment(10_000))
        s.update(10_200)
        val onlyCaptions = longArrayOf(10_000, 10_300)
        assertEquals(-1, s.shownSentence(1, 10_200) { onlyCaptions.getOrNull(it) })
        assertEquals("an unknown start is kept", 1, s.shownSentence(1, 10_200) { null })
    }

    @Test
    fun startsAmongWordsRunsFromTheBandToTheLastWord() {
        val m = moment(10_000)
        assertFalse(m.startsAmongWords(9_849))
        assertTrue(m.startsAmongWords(9_850)) // the band shows 150 ms early
        assertTrue(m.startsAmongWords(10_500)) // the last word's start
        assertFalse(m.startsAmongWords(10_501))
        assertEquals(10_500L, m.lastWordMs)
    }

    @Test
    fun noMomentsNothingOn() {
        val s = PictureMoments()
        s.byRow = mapOf(4 to moment(10_000))
        s.update(10_100)
        s.byRow = emptyMap()
        s.update(10_200)
        assertNull(s.activeRow)
    }
}
