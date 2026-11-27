package com.trnzdeus.reed.sync.pictures

import com.trnzdeus.reed.sync.words.Scores
import com.trnzdeus.reed.sync.words.Tokens
import kotlin.math.ln
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Step 52: small made-up checks of the rule's parts. The expected numbers were computed with Python (see each test). */
class PictureRuleUnitTest {
    // a tiny model: blank and one piece per word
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

    private fun seg(optional: Boolean, vararg words: String) = OptionalCtcAligner.Segment(optional, words.toList())

    @Test
    fun spokenWordsMatchPython() {
        // tools/experiment-2/.venv/bin/python -I: optalign.spoken_words(...)
        assertEquals(listOf("stave", "one", "marley's", "ghost"), SpokenWords.of("Stave One: Marley’s Ghost"))
        assertEquals(listOf("tis", "the", "end"), SpokenWords.of("'Tis 1843 -- the END!"))
        assertEquals(listOf("rock", "and", "roll"), SpokenWords.of("rock and roll")) // Python splits on no-break space
        assertEquals(listOf("ünïcode", "café"), SpokenWords.of("Ünïcode café 42"))
        assertEquals(emptyList(), SpokenWords.of("''' ... 7"))
        assertEquals(listOf("don't", "stop", "now"), SpokenWords.of("don't   STOP\tnow"))
    }

    @Test
    fun difflibRatioMatchesPython() {
        // python3: difflib.SequenceMatcher(None, a, b, autojunk=False).ratio()
        val cases = listOf(
            Triple("abcd", "bcde", 0.75),
            Triple("chapterone", "chaptrwon", 0.8421052631578947),
            Triple("thequickbrownfox", "thequikbrownfax", 0.9032258064516129),
            Triple("abab", "baba", 0.75),
            Triple("aaaaab", "abaaaa", 0.6666666666666666),
            Triple("marleysghost", "marleyghost", 0.9565217391304348),
            Triple("xyz", "abc", 0.0),
            Triple("balkis", "balkiss", 0.9230769230769231),
            Triple("abxcdxef", "abcdef", 0.8571428571428571),
            // long enough for Python's autojunk to matter (it would give 0.0086…): it is off
            Triple("ab".repeat(120) + "xyz", "ba".repeat(110) + "xz", 0.9548387096774194),
        )
        for ((a, b, want) in cases) assertEquals(want, SequenceRatio.ratio(a, b), "$a / $b")
        assertEquals(0.0, PictureLineRule.similarity(listOf("42"), listOf("forty")), "no letters on one side")
        assertEquals(1.0, PictureLineRule.similarity(listOf("marley's", "ghost"), listOf("marleys", "ghost")))
    }

    @Test
    fun anOptionalLineNotSpokenIsSkipped() {
        val r = OptionalCtcAligner.align(scores("a", "a", "_", "c", "c", "_"), tokens,
            listOf(seg(false, "a"), seg(true, "x", "y"), seg(false, "c")))
        assertFalse(r[1].used)
        assertTrue(r[1].wordFrames.isEmpty())
        assertNull(r[1].lastFrame)
        assertNull(r[1].confidence)
        assertEquals(mapOf(0 to 0), r[0].wordFrames)
        assertEquals(mapOf(0 to 3), r[2].wordFrames)
    }

    @Test
    fun anOptionalLineSpokenIsUsedAndTimed() {
        val r = OptionalCtcAligner.align(scores("a", "_", "x", "_", "y", "y", "_", "c"), tokens,
            listOf(seg(false, "a"), seg(true, "x", "y"), seg(false, "c")))
        assertTrue(r[1].used)
        assertEquals(mapOf(0 to 2, 1 to 4), r[1].wordFrames)
        assertEquals(5, r[1].lastFrame)
        assertEquals(ln(0.9f), r[1].confidence!!, 1e-5f)
        assertEquals(mapOf(0 to 7), r[2].wordFrames)
    }

    @Test
    fun inARunOfOptionalLinesAnyMayBeSkipped() {
        val r = OptionalCtcAligner.align(scores("a", "_", "y", "_", "c"), tokens,
            listOf(seg(false, "a"), seg(true, "x"), seg(true, "y"), seg(false, "c")))
        assertFalse(r[1].used)
        assertTrue(r[2].used)
        assertEquals(mapOf(0 to 2), r[2].wordFrames)
        // and a run at the very start may be skipped too (as in Python, the path then starts on the blank before the
        // text, so the first frame is a blank)
        val s = OptionalCtcAligner.align(scores("_", "a", "_", "c"), tokens, listOf(seg(true, "x"), seg(false, "a"), seg(false, "c")))
        assertFalse(s[0].used)
        assertEquals(mapOf(0 to 1), s[1].wordFrames)
        assertEquals(mapOf(0 to 3), s[2].wordFrames)
    }

    @Test
    fun requiredTextIsNeverSkipped() {
        val r = OptionalCtcAligner.align(scores("a", "_", "_", "c"), tokens,
            listOf(seg(false, "a"), seg(false, "b"), seg(false, "c")))
        assertTrue(r[1].used)
    }

    @Test
    fun unspellableWordsAreSkippedButKeepTheirIndex() {
        // "zz" has no pieces in this model: skipped, as Experiment 2's ctc.tokenize does; "c" keeps word index 1
        val r = OptionalCtcAligner.align(scores("a", "_", "c"), tokens, listOf(seg(false, "a", "zz", "c")))
        assertEquals(mapOf(0 to 0, 2 to 2), r[0].wordFrames)
    }

    @Test
    fun aLineIsReadWhenThePathAndTheEarsAgree() {
        // skipping the second line costs one more blank frame (as in Python, a jump lands on a blank): "_", "_"
        val s = scores("a", "_", "cat", "_", "dog", "s", "_", "_", "c")
        val items = listOf(
            PictureLineRule.Item.Text(listOf("a")),
            PictureLineRule.Item.Picture(7, listOf("CAT DOGS!", "x y")),
            PictureLineRule.Item.Text(listOf("c")),
        )
        val d = PictureLineRule.decide(s, tokens, items, textOptional = false)
        val lines = d.pictures.getValue(7)
        assertEquals(2, lines.size)
        assertTrue(lines[0].read)
        assertEquals("cat dogs", lines[0].heard)
        assertEquals(1.0, lines[0].sim)
        assertEquals(mapOf(0 to 2, 1 to 4), lines[0].wordFrames)
        assertFalse(lines[1].used)
        assertFalse(lines[1].read)
        assertEquals(mapOf(0 to 0), d.text[0])
        assertEquals(mapOf(0 to 8), d.text[2])
    }

    @Test
    fun aShortLineIsNeverRead() {
        // "x y": used by the path and heard exactly, but only 2 letters
        val d = PictureLineRule.decide(scores("a", "_", "x", "_", "y", "_", "c"), tokens, listOf(
            PictureLineRule.Item.Text(listOf("a")), PictureLineRule.Item.Picture(1, listOf("x y")), PictureLineRule.Item.Text(listOf("c"))),
            textOptional = false)
        val o = d.pictures.getValue(1).single()
        assertTrue(o.used)
        assertEquals(1.0, o.sim)
        assertFalse(o.read)
        assertTrue(o.wordFrames.isEmpty())
    }

    @Test
    fun theEarsRejectALineWhoseSoundIsSomethingElse() {
        // the path has to put "cat" somewhere if it uses it; here the sound is "dog dog", so "cat cat" isn't read
        val d = PictureLineRule.decide(scores("a", "_", "dog", "_", "dog", "_", "c"), tokens, listOf(
            PictureLineRule.Item.Text(listOf("a")), PictureLineRule.Item.Picture(1, listOf("cat cat")), PictureLineRule.Item.Text(listOf("c"))),
            textOptional = false)
        assertFalse(d.pictures.getValue(1).single().read)
    }

    @Test
    fun heardWordsAreWholeWordsStartingInsideTheSpan() {
        val s = scores("_", "cat", "s", "_", "dog", "_")
        // a word starting in the span is decoded to its end ("cats"); "dog" starts after frame 2, so it isn't heard
        assertEquals(listOf("cats"), PictureLineRule.heardWords(s, tokens, 1, 2))
        assertEquals(listOf("cats", "dog"), PictureLineRule.heardWords(s, tokens, 1, 4))
    }

    @Test
    fun worthTryingSkipsShortLinesAndLinesRepeatingNearbyText() {
        val near = listOf("The Elephant's Child had a 'satiable curtiosity.", "It meant he asked ever so many questions.")
        assertFalse(PictureLineRule.worthTrying("a.b", near), "fewer than 3 letters")
        assertFalse(PictureLineRule.worthTrying("12 / 7", near))
        assertFalse(PictureLineRule.worthTrying("the elephant’s CHILD", near), "a run of the text, case and punctuation ignored")
        assertFalse(PictureLineRule.worthTrying("curtiosity. It meant", near), "a run across two sentences")
        assertFalse(PictureLineRule.worthTrying("Questions", near), "one word equal to a whole word there")
        assertTrue(PictureLineRule.worthTrying("Quest", near), "a part of a word isn't a whole word")
        assertTrue(PictureLineRule.worthTrying("child elephant", near), "not in that order")
        assertTrue(PictureLineRule.worthTrying("THE ELEPHANT'S CHILD", emptyList()))
        assertTrue(PictureLineRule.worthTrying("Mr. Utterson's map", near))
    }
}
