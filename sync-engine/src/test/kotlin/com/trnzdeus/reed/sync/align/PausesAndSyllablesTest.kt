package com.trnzdeus.reed.sync.align

import kotlin.test.Test
import kotlin.test.assertEquals

class PausesAndSyllablesTest {

    private fun track(vararg parts: Pair<Boolean, Int>): FloatArray =
        parts.flatMap { (loud, frames) -> List(frames) { if (loud) -20f else -60f } }.toFloatArray()

    @Test
    fun pausesAreQuietRunsOfAtLeast50ms() {
        // silence, speech, 40 ms dip (not a pause), speech, 50 ms pause, speech, 300 ms pause, speech, silence
        val map = Pauses.detect(track(false to 30, true to 100, false to 4, true to 50, false to 5, true to 80, false to 30, true to 60, false to 40))
        assertEquals(listOf(Pause(184, 189), Pause(269, 299)), map.pauses)
        assertEquals(listOf(Candidate(30, 30), Candidate(189, 5), Candidate(299, 30)), map.candidates)
        assertEquals(30, map.firstSpeech)
        assertEquals(359, map.lastSpeechEnd)
    }

    @Test
    fun theQuietThresholdComesFromTheChapterItself() {
        // the same pauses are found in a much quieter recording
        val loud = track(true to 100, false to 20, true to 100)
        val soft = FloatArray(loud.size) { loud[it] - 25f }
        assertEquals(Pauses.detect(loud).pauses, Pauses.detect(soft).pauses)
    }

    @Test
    fun sentenceLengthInUnits() {
        assertEquals(2, Syllables.syllablesIn("reading")) // ea, i
        assertEquals(1, Syllables.syllablesIn("strength"))
        assertEquals(4, Syllables.syllablesIn("1990"))
        assertEquals(4.0, Syllables.units("The cat sat down.")) // the, cat, sat, down: one vowel group each
        assertEquals(3.0 + 2 * 0.6, Syllables.units("Yes, well — no."), 1e-9) // 3 syllables + a comma and a dash
    }
}
