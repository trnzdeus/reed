package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.data.SentenceStart
import com.trnzdeus.reed.epub.SentenceId
import org.junit.Test
import org.junit.Assert.assertEquals

/** Step 47: a timeline with corrected starts arriving mid-sentence never sends the highlight back. */
class SentenceHoldTest {
    private val a = SentenceId(1, 0)
    private val b = SentenceId(1, 1)
    private val c = SentenceId(1, 2)
    // the new timeline: sentence b's start moved later (4,000 → 4,600)
    private val corrected = SyncTimeline(listOf(SentenceStart(a, 1_000), SentenceStart(b, 4_600), SentenceStart(c, 8_000)))

    @Test
    fun keepsTheSentenceBeingSpoken() {
        // b was being spoken (it started at 4,000 in the old timeline); at 4,300 the new timeline says a
        val hold = SentenceHold(b, 4_000)
        assertEquals(1, hold.index(corrected, corrected.indexAt(4_300), 4_300))
        assertEquals(1, hold.index(corrected, corrected.indexAt(4_700), 4_700))
        // then on as usual
        assertEquals(2, hold.index(corrected, corrected.indexAt(8_100), 8_100))
    }

    @Test
    fun aJumpBackEndsTheHold() {
        val hold = SentenceHold(b, 4_000)
        assertEquals(0, hold.index(corrected, corrected.indexAt(2_000), 2_000))
        // and it doesn't come back
        assertEquals(0, hold.index(corrected, corrected.indexAt(4_300), 4_300))
    }

    @Test
    fun nothingHeldIsTheTimelinesOwnAnswer() {
        val hold = SentenceHold(null, 0)
        assertEquals(0, hold.index(corrected, corrected.indexAt(4_300), 4_300))
    }
}
