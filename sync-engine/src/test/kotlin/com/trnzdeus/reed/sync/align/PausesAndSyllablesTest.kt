package com.trnzdeus.reed.sync.align

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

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

    // ---- Step 41c: recordings with room noise ----

    /** Speech at −20 dB; between phrases either digital silence (−100) or room noise (−48); [dip] = a soft sound inside a word. */
    private fun phrases(background: Float, dip: Float, dipFrames: Int): FloatArray = buildList {
        repeat(40) {
            addAll(List(30) { background }) // a real pause, 300 ms
            addAll(List(60) { -20f }); addAll(List(dipFrames) { dip }); addAll(List(60) { -20f })
        }
        addAll(List(30) { background })
    }.toFloatArray()

    @Test
    fun aMutedRecordingKeepsEngineV8sPauses() {
        val audio = phrases(background = -100f, dip = -85f, dipFrames = 6)
        val now = Pauses.detect(audio, PauseRules())
        val v8 = Pauses.detect(audio, PauseRules.V8)
        assertEquals(null, now.noiseFloorDb) // muted: no noise to measure
        assertEquals(v8.thresholdDb, now.thresholdDb)
        assertEquals(39, now.pauses.size) // the real pauses only (the 60 ms dips: the cut lies between them and 300 ms)
        assertEquals(79, v8.pauses.size) // v8 also took the 40 dips
    }

    @Test
    fun inANoisyRecordingSoftSoundsInsideWordsAreNotPauses() {
        // Room noise at −48 dB; soft sounds inside words dip to −43 dB for 60 ms. Engine v8 called them pauses.
        val audio = phrases(background = -48f, dip = -43f, dipFrames = 6)
        val v8 = Pauses.detect(audio, PauseRules.V8)
        assertEquals(79, v8.pauses.size)
        val now = Pauses.detect(audio)
        assertEquals(-48f, now.noiseFloorDb) // measured (and logged), but no longer used for quiet (Step 41f)
        assertEquals(-41f, now.thresholdDb) // 25% of the way from the quietest tenth to speech, as in v8
        // The dips are quiet, but the shortest pause is the split between the short dips and the real pauses
        assertEquals(39, now.pauses.size)
        assertTrue(now.pauses.all { it.frames == 30 })
        // Step 41c's fix (a), dropped in 41f, reached the same here by a 6 dB margin (on real recordings it chopped pauses)
        assertEquals(-42f, Pauses.detect(audio, PauseRules.V9).thresholdDb)
    }

    @Test
    fun theShortestPauseIsTheSplitBetweenShortGapsAndRealPauses() {
        val short = listOf(3, 4, 5, 6, 7).flatMap { f -> List(10) { f } }
        val long = listOf(15, 20, 30, 40).flatMap { f -> List(10) { f } }
        assertEquals(8, Pauses.minimumPause(short + long, maxFrames = 12))
        // Kept within 50…120 ms
        assertEquals(12, Pauses.minimumPause(listOf(10, 12, 14, 16).flatMap { f -> List(10) { f } } + List(20) { 60 }, maxFrames = 12))
        assertEquals(5, Pauses.minimumPause(List(20) { 2 } + List(20) { 3 } + List(20) { 50 }, maxFrames = 12))
        // Too few gaps to tell: today's 50 ms
        assertEquals(5, Pauses.minimumPause(listOf(3, 40, 50), maxFrames = 12))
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
