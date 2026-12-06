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
