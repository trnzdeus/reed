package com.trnzdeus.reed.sync.words

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class StartRuleTest {
    // three sentences of three words each (characters 0, 5, 10); the sync map puts sentence 1 at 5,000 ms, the words at 5,800
    private val chars = List(3) { listOf(0, 5, 10) }
    private val starts = listOf(1_000L, 5_000L, 9_000L)

    private fun words(s1First: Long = 5_800, confidence: Float = -0.2f, onset: Long? = null) = listOf(
        WordTime(0, 0, 1_000, null, -0.1f), WordTime(0, 5, 1_300, null, -0.1f), WordTime(0, 10, 1_600, 1_900, -0.1f),
        WordTime(1, 0, s1First, null, confidence, onset), WordTime(1, 5, 6_100, null, -0.1f), WordTime(1, 10, 6_400, null, -0.1f),
        WordTime(2, 0, 9_000, null, -0.1f), WordTime(2, 5, 9_300, null, -0.1f), WordTime(2, 10, 9_600, null, -0.1f),
    )

    private fun run(words: List<WordTime>, settings: StartRule.Settings = StartRule.Settings(), fixed: Set<Int> = emptySet(), clause: Long? = null) =
        StartRule.apply(StartRule.Input(starts, chars, words, listOf(null, clause, null), fixed), settings)

    @Test
    fun movesASureFirstWord() {
        val r = run(words())
        assertEquals(listOf(1_000L, 5_800L, 9_000L), r.starts)
        assertEquals(StartRule.Why.MOVED, r.why[1])
    }

    @Test
    fun usesTheVoiceOnsetWhenSnapping() {
        assertEquals(5_860L, run(words(onset = 5_860)).starts[1])
        assertEquals(5_800L, run(words(onset = 5_860), StartRule.Settings(snap = false)).starts[1])
    }

    @Test
    fun keepsTheMapWhenUnsure() {
        val r = run(words(confidence = -2.5f), StartRule.Settings(minConfidence = -1f))
        assertEquals(5_000L, r.starts[1])
        assertEquals(StartRule.Why.LOW_SCORE, r.why[1])
    }

    @Test
    fun refusesTooFar() {
        val r = run(words(), StartRule.Settings(maxShiftMs = 500))
        assertEquals(5_000L, r.starts[1])
        assertEquals(StartRule.Why.TOO_FAR, r.why[1])
    }

    @Test
    fun refusesWordsOutOfOrder() {
        // the first word after the second one (merged from another piece): not trusted
        val r = run(words(s1First = 6_200))
        assertEquals(StartRule.Why.OUT_OF_ORDER, r.why[1])
        assertEquals(5_000L, r.starts[1])
    }

    @Test
    fun neverCrossesItsNeighbours() {
        // the previous sentence's last word is at 1,600: a first word at 1,500 can't be this sentence's start
        val w = words().map { if (it.sentenceIndex == 1) it.copy(startMs = it.startMs - 4_300) else it }
        assertEquals(StartRule.Why.NEIGHBOURS, run(w, StartRule.Settings(maxShiftMs = 5_000)).why[1])
        // nor past its own first clause start
        assertEquals(StartRule.Why.NEIGHBOURS, run(words(), clause = 5_700).why[1])
    }

    @Test
    fun correctionsAndLandmarksWin() {
        val r = run(words(), fixed = setOf(1))
        assertEquals(5_000L, r.starts[1])
        assertEquals(StartRule.Why.FIXED, r.why[1])
    }

    @Test
    fun noWordsNoChange() {
        val r = run(words().filter { it.sentenceIndex != 1 })
        assertEquals(starts, r.starts)
        assertEquals(StartRule.Why.NO_WORD, r.why[1])
    }
}
