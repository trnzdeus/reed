package com.trnzdeus.reed.sync.timing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SweepTimingTest {

    private val text = "She wiped it, and read the first line twice."
    private val timing = SweepTiming.of(text)

    /** How long the voice is still speaking (the span minus the pause after the sentence). */
    private fun speechMs(span: Long) = (span * timing.total / (timing.total + SweepTiming.END_PAUSE)).toLong()

    @Test
    fun startsAtTheFirstLetterAndEndsBeforeTheNextSentence() {
        assertEquals(0f, timing.position(0, 3_000), 0.001f)
        // All said by the end of the speech, which is a little before the next sentence starts
        assertEquals(text.length.toFloat(), timing.position(speechMs(3_000) + 1, 3_000), 0.001f)
        assertTrue(speechMs(3_000) < 3_000)
    }

    @Test
    fun neverMovesBackwards() {
        var last = -1f
        for (ms in 0L..3_000L step 7) {
            val p = timing.position(ms, 3_000)
            assertTrue(p >= last, "went back at $ms ms")
            last = p
        }
    }

    @Test
    fun holdsAtACommaForABreath() {
        // Time spent on the comma vs on a single space (both measured as the time the sweep stays inside them)
        val comma = text.indexOf(',')
        val space = text.indexOf(' ')
        fun msInside(k: Int): Int = (0L..3_000L).count { ms -> timing.position(ms, 3_000).toInt() == k }
        assertTrue(msInside(comma) > 5 * msInside(space), "the comma takes longer than a space")
    }

    @Test
    fun aLongWordTakesLongerThanAShortOne() {
        val t = SweepTiming.of("it extraordinarily")
        // "it" = 1 syllable, "extraordinarily" = several: the sweep reaches the second word's middle much later
        val firstWordEnd = (0L..2_000L).first { t.position(it, 2_000) >= 2f }
        val secondWordEnd = (0L..2_000L).first { t.position(it, 2_000) >= t.length.toFloat() }
        assertTrue(secondWordEnd - firstWordEnd > 4 * firstWordEnd)
    }

    @Test
    fun staysInsideTheSentence() {
        assertEquals(0f, timing.position(-500, 3_000), 0.001f)
        assertEquals(text.length.toFloat(), timing.position(10_000, 3_000), 0.001f)
    }

    @Test
    fun emptyOrZeroLengthIsSafe() {
        assertEquals(text.length.toFloat(), timing.position(100, 0), 0.001f)
        assertEquals(0f, SweepTiming.of("").position(100, 1_000), 0.001f)
    }

    @Test
    fun aWordsTimesAreTheSweepsOwnTheOtherWayRound() {
        val t = SweepTiming.of("The storm laughed at them.")
        val span = 4_000L
        val start = t.startMsOf(4, span) // "storm"
        val end = t.endMsOf(9, span)
        assertTrue(start in 1..end)
        // Where the sweep is at those times: the start and the end of "storm"
        assertEquals(4f, t.position(start, span), 0.01f)
        assertEquals(9f, t.position(end, span), 0.01f)
        assertEquals(0L, t.startMsOf(0, span))
    }
}
