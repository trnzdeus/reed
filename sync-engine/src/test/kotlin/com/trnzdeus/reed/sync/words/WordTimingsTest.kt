package com.trnzdeus.reed.sync.words

import com.trnzdeus.reed.sync.timing.SweepTiming
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Step 46: the word-timing pieces with made-up data (the real books: RealBookWordsTest). */
class WordTimingsTest {

    // ---- the sweep with word times ----

    private val text = "The cat sat, then left."
    // words start at chars 0 (The), 4 (cat), 8 (sat), 13 (then), 18 (left)

    @Test
    fun withoutWordsTheSweepIsExactlyAsBefore() {
        val a = SweepTiming.of(text)
        val b = SweepTiming.of(text, words = emptyList(), spanMs = 2000)
        for (t in 0..2000L step 37) assertEquals(a.position(t, 2000), b.position(t, 2000))
        assertEquals(a.startMsOf(8, 2000), b.startMsOf(8, 2000))
    }

    @Test
    fun aTimedWordStartsExactlyAtItsTime() {
        val words = listOf(SweepTiming.Word(0, 0), SweepTiming.Word(4, 300), SweepTiming.Word(8, 600), SweepTiming.Word(13, 1400), SweepTiming.Word(18, 1700))
        val s = SweepTiming.of(text, words = words, spanMs = 2500)
        assertEquals(300, s.startMsOf(4, 2500))
        assertEquals(1400, s.startMsOf(13, 2500))
        assertEquals(4f, s.position(300, 2500), 0.01f)
        assertEquals(13f, s.position(1400, 2500), 0.01f)
    }

    @Test
    fun duringAPauseTheSweepWaitsAtTheEndOfTheWord() {
        // "sat," ends at 900 ms (a pause follows), "then" at 1400
        val words = listOf(SweepTiming.Word(0, 0), SweepTiming.Word(4, 300), SweepTiming.Word(8, 600, endMs = 900), SweepTiming.Word(13, 1400), SweepTiming.Word(18, 1700))
        val s = SweepTiming.of(text, words = words, spanMs = 2500)
        assertEquals(11f, s.position(900, 2500), 0.01f) // the end of "sat"
        assertEquals(11f, s.position(1100, 2500), 0.01f) // still waiting, not creeping through ", "
        assertEquals(11f, s.position(1399, 2500), 0.01f)
        assertEquals(13f, s.position(1400, 2500), 0.01f) // "then" starts
    }

    @Test
    fun untimedWordsAreSpreadBetweenTheirTimedNeighbours() {
        val words = listOf(SweepTiming.Word(0, 0), SweepTiming.Word(13, 1400)) // cat, sat untimed
        val s = SweepTiming.of(text, words = words, spanMs = 2500)
        val cat = s.startMsOf(4, 2500)
        val sat = s.startMsOf(8, 2500)
        assertTrue(cat in 1..sat && sat < 1400, "cat $cat, sat $sat")
    }

    @Test
    fun theSweepNeverGoesBackwards() {
        val words = listOf(SweepTiming.Word(0, 0), SweepTiming.Word(4, 300), SweepTiming.Word(8, 600, 900), SweepTiming.Word(18, 1700))
        val s = SweepTiming.of(text, words = words, spanMs = 2500)
        var last = -1f
        for (t in 0..2500L step 10) { val p = s.position(t, 2500); assertTrue(p >= last, "at $t: $p < $last"); last = p }
        assertEquals(text.length.toFloat(), s.position(2499, 2500), 0.01f)
    }

    @Test
    fun outOfOrderTimesAreLeftToTheEstimate() {
        val words = listOf(SweepTiming.Word(0, 0), SweepTiming.Word(4, 900), SweepTiming.Word(8, 600), SweepTiming.Word(13, 1400))
        val s = SweepTiming.of(text, words = words, spanMs = 2500)
        assertEquals(900, s.startMsOf(4, 2500))
        assertTrue(s.startMsOf(8, 2500) in 900..1400) // "sat" (600, before "cat") was dropped and estimated instead
    }

    // ---- the pieces ----

    @Test
    fun piecesOverlapAndEachWordIsKeptOnce() {
        val starts = (0 until 20).map { it * 4_000L }
        val p = WordPlan.pieces(80_000, starts)
        assertEquals(0, p.first().startMs)
        assertEquals(80_000, p.last().endMs)
        for ((a, b) in p.zipWithNext()) {
            assertTrue(b.startMs < a.endMs, "pieces overlap")
            assertEquals(a.keepToMs, b.keepFromMs, "no gap and no double between kept stretches")
        }
        assertEquals(0, p.first().keepFromMs)
        assertEquals(80_000, p.last().keepToMs)
    }

    @Test
    fun aPiecesTextIsItsSentencesPlusOneEachSide() {
        val starts = (0 until 20).map { it * 4_000L }
        val p = WordPlan.pieces(80_000, starts)[1] // 13 s .. 28 s: sentences 3 (12 s) .. 6 (24 s)
        assertEquals(2, p.firstSentence)
        assertEquals(7, p.lastSentence)
    }

    @Test
    fun aBurstCoversOnlyItsStretch() {
        val starts = (0 until 50).map { it * 4_000L }
        val p = WordPlan.pieces(200_000, starts, fromMs = 60_000, toMs = 120_000)
        assertEquals(60_000, p.first().startMs)
        assertEquals(60_000, p.first().keepFromMs)
        assertTrue(p.last().keepToMs >= 120_000)
    }

    // ---- merging pieces ----

    @Test
    fun mergingKeepsOneTimePerWordInOrder() {
        val w = listOf(WordTime(0, 0, 100, null), WordTime(0, 4, 400, 600), WordTime(0, 4, 420, null), WordTime(1, 0, 300, null), WordTime(1, 5, 900, null))
        val m = WordAligner.merge(w)
        assertEquals(listOf(0 to 0, 0 to 4, 1 to 5), m.map { it.sentenceIndex to it.char }) // (1,0) at 300 < 400: dropped
        assertEquals(400, m[1].startMs)
    }

    // ---- the model's pieces of a word ----

    @Test
    fun wordsAreSpelledWithTheLongestPieces() {
        val t = Tokens.parse("<blk> 0\n▁the 1\n▁ca 2\nt 3\n▁c 4\na 5\n")
        assertEquals(listOf(1), t.spell("the")!!.toList())
        assertEquals(listOf(2, 3), t.spell("cat")!!.toList())
        assertEquals(null, t.spell("dog"))
        assertEquals(0, t.blank)
    }

    // ---- the features ----

    @Test
    fun featuresHaveOneFramePer10ms() {
        val x = FloatArray(16_000) { 0.3f * sin(2 * PI * 440 * it / 16_000).toFloat() }
        val f = Fbank.of(x)
        assertEquals(100, f.frames)
        // a 440 Hz tone: the loudest mel band is the same in every middle frame
        val loudest = (10 until 90).map { t -> (0 until Fbank.BINS).maxBy { f.data[t * Fbank.BINS + it] } }.distinct()
        assertEquals(1, loudest.size)
        val n = Fbank.normalise(f)
        val mean = (0 until n.frames).sumOf { n.data[it * Fbank.BINS + 5].toDouble() } / n.frames
        assertTrue(abs(mean) < 1e-4)
    }
}
