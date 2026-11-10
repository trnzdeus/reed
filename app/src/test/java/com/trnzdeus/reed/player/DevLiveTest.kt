package com.trnzdeus.reed.player

import com.trnzdeus.reed.epub.SentenceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The developer readout's line: the highlighted sentence (with the lead) and the gap to its start. */
class DevLiveTest {
    private val sentences = listOf(
        DevSentence(SentenceId(9, 0), "One.", 10_000),
        DevSentence(SentenceId(9, 1), "Two.", 12_000),
        DevSentence(SentenceId(9, 2), "Not synced.", null),
    )

    @Test
    fun theGapIsHowFarTheAudioIsPastTheSentenceStart() {
        val line = liveLine(positionMs = 10_450, leadMs = 120, sentences = sentences)
        assertEquals(SentenceId(9, 0), line.sentence!!.id)
        assertEquals(450L, line.gapMs)
    }

    @Test
    fun theLeadShowsTheNextSentenceJustBeforeItIsSpoken() {
        val line = liveLine(positionMs = 11_900, leadMs = 120, sentences = sentences)
        assertEquals(SentenceId(9, 1), line.sentence!!.id)
        assertEquals(-100L, line.gapMs)
    }

    @Test
    fun beforeTheFirstSentenceThereIsNone() {
        assertNull(liveLine(5_000, 120, sentences).sentence)
        assertNull(liveLine(5_000, 120, emptyList()).gapMs)
    }
}
