package com.trnzdeus.reed.sync.pictures

import com.trnzdeus.reed.sync.words.Scores
import com.trnzdeus.reed.sync.words.Tokens
import kotlin.math.ln
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Step 52c: the rule for moving the start of the sentence after a read picture, on a tiny made-up model. */
class PictureStartRuleTest {
    private val tokens = Tokens.parse(
        listOf("<blk>", "▁a", "▁b", "▁c", "▁x", "▁y", "▁cat", "▁dog", "s").withIndex()
            .joinToString("\n") { "${it.value} ${it.index}" },
    )

    /** One frame per symbol name ("_" = blank): that symbol is likely (0.9), everything else unlikely. */
    private fun scores(vararg frames: String): Scores {
        val v = tokens.size
        val lp = FloatArray(frames.size * v) { ln(0.01f) }
        for ((f, name) in frames.withIndex()) {
            val sym = if (name == "_") 0 else (0 until v).first { tokens.symbol(it) == "▁$name" || tokens.symbol(it) == name }
            lp[f * v + sym] = ln(0.9f)
        }
        return Scores(frames.size, v, lp)
    }

    // frames: a picture line "x y" at 1–3, then the sentence "cat dog cats" at 10, 12, 14
    private val s = scores("_", "x", "_", "y", "_", "_", "_", "_", "_", "_", "cat", "_", "dog", "_", "cat", "s", "_", "_")
    private val words = listOf("cat", "dog", "cats")
    private val frames = mapOf(0 to 10, 1 to 12, 2 to 14)

    private fun check(
        wordFrames: Map<Int, Int> = frames,
        lastLine: Int = 3,
        old: Long = 1_000,
        next: Long? = 60_000,
        fixed: Boolean = false,
        sentence: List<String> = words,
        sc: Scores = s,
    ) = PictureStartRule.check(sc, tokens, sentence, wordFrames, lastLine, windowStartMs = 10_000, oldStartMs = old,
        nextStartMs = next, fixed = fixed)

    @Test
    fun movesToTheFirstWordWhenEverythingAgrees() {
        val r = check()
        assertEquals(PictureStartRule.Why.MOVED, r.why)
        assertEquals(10_000L + 10 * Scores.FRAME_MS, r.toMs) // window start + frame 10
        assertEquals(1.0, r.sim)
        assertEquals("cat dog cats", r.heard)
    }

    @Test
    fun aCorrectedSentenceNeverMoves() {
        val r = check(fixed = true)
        assertEquals(PictureStartRule.Why.FIXED, r.why)
        assertNull(r.toMs)
    }

    @Test
    fun theFirstWordsMustBeTimedInOrder() {
        assertEquals(PictureStartRule.Why.NO_WORDS, check(wordFrames = mapOf(0 to 10, 1 to 12)).why) // the 3rd missing
        assertEquals(PictureStartRule.Why.NO_WORDS, check(wordFrames = mapOf(0 to 12, 1 to 10, 2 to 14)).why)
        assertEquals(PictureStartRule.Why.NO_WORDS, check(wordFrames = emptyMap()).why) // the path skipped the text
        assertEquals(PictureStartRule.Why.NO_WORDS, check(sentence = emptyList()).why)
    }

    @Test
    fun aShortSentenceNeedsAllItsWords() {
        val r = check(sentence = listOf("cat", "dog"), wordFrames = mapOf(0 to 10, 1 to 12))
        assertEquals(PictureStartRule.Why.MOVED, r.why)
    }

    @Test
    fun theEarsMustHearTheSentence() {
        // the same frames, but the model hears "x y" there
        val other = scores("_", "x", "_", "y", "_", "_", "_", "_", "_", "_", "x", "_", "y", "_", "x", "_", "_", "_")
        val r = check(sc = other)
        assertEquals(PictureStartRule.Why.EARS, r.why)
        assertNull(r.toMs)
        assertEquals("x y x", r.heard)
    }

    @Test
    fun tooFewLettersAreNeverTrusted() {
        val tiny = scores("_", "x", "_", "y", "_", "_", "_", "_", "_", "_", "a", "_", "b", "_", "_")
        val r = check(sc = tiny, sentence = listOf("a", "b"), wordFrames = mapOf(0 to 10, 1 to 12))
        assertEquals(PictureStartRule.Why.EARS, r.why) // 2 letters < 3
    }

    @Test
    fun neverBeforeTheLinesNorEarlierNorPastTheNext() {
        assertEquals(PictureStartRule.Why.BEFORE_LINES, check(lastLine = 10).why)
        assertEquals(PictureStartRule.Why.NOT_LATER, check(old = 10_400).why) // already there or later
        assertEquals(PictureStartRule.Why.NOT_LATER, check(old = 12_000).why)
        assertEquals(PictureStartRule.Why.PAST_NEXT, check(next = 10_400).why)
        assertEquals(PictureStartRule.Why.MOVED, check(next = null).why) // the chapter's last sentence
    }

    @Test
    fun smallMovesAreLeftToTheWordStarts() {
        assertEquals(PictureStartRule.Why.TOO_CLOSE, check(old = 10_100).why) // 300 ms: not more than the minimum
        assertEquals(PictureStartRule.Why.MOVED, check(old = 10_099).why)
    }
}
