package com.trnzdeus.reed.reader

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Runs on the Mac. A "paragraph" here is described by where each sentence starts and where each line starts
 * (in characters), like the real text layout reports them.
 */
class TopSentenceTest {

    // Sentences start at 0, 30, 45, 90, 160. Lines start every 40 characters.
    private val sentenceStarts = intArrayOf(0, 30, 45, 90, 160)
    private val lineStarts = intArrayOf(0, 40, 80, 120, 160, 200)

    private fun lineOf(offset: Int) = lineStarts.indexOfLast { it <= offset }

    @Test
    fun `top of the paragraph is its first sentence`() {
        assertEquals(0, TopSentence.pick(sentenceStarts, lineStart = 0))
    }

    @Test
    fun `the first sentence starting on the top line is chosen, not the one cut off above`() {
        // Top line is 40..79: sentence 1 (from 30) is cut off; sentence 2 starts at 45 on this line
        assertEquals(2, TopSentence.pick(sentenceStarts, lineStart = 40))
    }

    @Test
    fun `a long sentence filling the screen is chosen when no sentence starts below`() {
        // Top line starts at 200: nothing starts at or after 200, so the sentence it belongs to (from 160)
        assertEquals(4, TopSentence.pick(sentenceStarts, lineStart = 200))
    }

    @Test
    fun `restoring and measuring again gives the same sentence for every sentence`() {
        sentenceStarts.indices.forEach { k ->
            // Restore: put the line where sentence k starts at the top of the screen…
            val topLine = lineStarts[lineOf(sentenceStarts[k])]
            // …then measure: the chosen sentence must be k again
            val measured = TopSentence.pick(sentenceStarts, topLine)
            // (two sentences starting on the same line: the earlier one wins, and that one restores to itself)
            val firstOnSameLine = sentenceStarts.indexOfFirst { lineOf(it) == lineOf(sentenceStarts[k]) }
            assertEquals("sentence $k", firstOnSameLine, measured)
            assertEquals(firstOnSameLine, TopSentence.pick(sentenceStarts, lineStarts[lineOf(sentenceStarts[firstOnSameLine])]))
        }
    }
}
