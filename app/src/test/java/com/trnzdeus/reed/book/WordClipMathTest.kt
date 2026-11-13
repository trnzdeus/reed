package com.trnzdeus.reed.book

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Narrator chip's stretch of audio: the word's estimated time, a little before and after (no latency added). */
class WordClipMathTest {

    private val text = "The storm laughed at them."

    @Test
    fun itCoversTheWordWithAQuarterSecondEachSide() {
        val clip = WordClipMath.clip(text, 4, 9, sentenceStartMs = 10_000, nextSentenceStartMs = 14_000, speed = 1f)
        // "storm" is spoken a little after the start, well before the end
        assertTrue(clip.fromMs in 10_000..10_600)
        assertTrue(clip.toMs in 11_000..12_500)
        val word = WordClipMath.clip(text, 4, 9, 10_000, 14_000, 1f).let { it.toMs - it.fromMs }
        assertTrue("the clip is the word + 0.5 s", word in 700..2_000)
    }

    @Test
    fun theSpeedLengthensTheMarginsButNoLatencyIsAdded() {
        // Media3's position already allows for the output latency, so the clip never adds it (Step 35)
        val plain = WordClipMath.clip(text, 4, 9, 10_000, 14_000, speed = 1f)
        val fast = WordClipMath.clip(text, 4, 9, 10_000, 14_000, speed = 2f)
        assertEquals("at 2× the 0.25 s tail is 0.5 s of audio", plain.toMs + 250, fast.toMs)
    }

    @Test
    fun theFirstWordNeverStartsBeforeTheBook() {
        assertEquals(0L, WordClipMath.clip(text, 0, 3, 0, 4_000, 1f).fromMs)
    }
}
