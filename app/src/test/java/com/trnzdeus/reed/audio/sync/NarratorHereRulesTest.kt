package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.data.LandmarkText
import com.trnzdeus.reed.data.Landmark
import com.trnzdeus.reed.data.SentenceStart
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.audio.sync.NarratorHereRules.Action as a
import org.junit.Assert.assertEquals
import org.junit.Test

/** "Narrator is here": too far, which stretch is re-aligned, and what's kept for an exact Undo. */
class NarratorHereRulesTest {
    // A sentence every 5 s for 20 minutes
    private val starts = (0 until 240).map { it * 5_000L }

    @Test
    fun aMomentInsideTheSentenceIsZeroAwayAndFarOnesAreRefused() {
        assertEquals(0L, NarratorHereRules.distance(starts, 10, 52_000, 1_200_000))
        assertEquals(2_000L, NarratorHereRules.distance(starts, 10, 48_000, 1_200_000))
        assertEquals(4 * 60_000L - 55_000, NarratorHereRules.distance(starts, 10, 4 * 60_000L, 1_200_000))
        assert(NarratorHereRules.distance(starts, 10, 5 * 60_000L, 1_200_000) > NarratorHereRules.MAX_AWAY_MS)
    }

    @Test
    fun theStretchIsAtMostThreeMinutesEachWayAndStopsAtOtherCorrections() {
        val k = 100 // starts at 500 s
        val w = NarratorHereRules.window(starts, k, 502_000, trusted = emptyList())
        assertEquals(65, w.first) // the first start ≥ 502 − 180 s (325 s)
        assertEquals(136, w.last) // the last start ≤ 502 + 180 s (680 s)
        // Another correction at 90 and one at 110: the stretch is between them
        assertEquals(90..109, NarratorHereRules.window(starts, k, 502_000, trusted = listOf(90, 110, 20)))
        // Near the chapter's start and end: the edges
        assertEquals(0, NarratorHereRules.window(starts, 2, 11_000, emptyList()).first)
        assertEquals(239, NarratorHereRules.window(starts, 238, 1_191_000, emptyList()).last)
    }

    @Test
    fun version2DecidesCorrectAnchorOrAskByChapterStateAndDistance() {
        // Near, in a confident sync: the Step 38 correction (the ~3 min rule: up to and including MAX_AWAY_MS)
        assertEquals(a.CORRECT, NarratorHereRules.decide(4, 4, confident = true, awayMs = 0))
        assertEquals(a.CORRECT, NarratorHereRules.decide(4, 4, confident = true, awayMs = NarratorHereRules.MAX_AWAY_MS))
        // Far in the same, synced chapter: ask first
        assertEquals(a.MOVE, NarratorHereRules.decide(4, 4, confident = true, awayMs = NarratorHereRules.MAX_AWAY_MS + 1))
        // Preparing, unsure or a guess (not confident), the audio in this chapter: an anchor, whatever the distance
        assertEquals(a.ANCHOR, NarratorHereRules.decide(4, 4, confident = false, awayMs = null))
        assertEquals(a.ANCHOR, NarratorHereRules.decide(4, 4, confident = false, awayMs = 10 * 60_000L))
        // Confident but the sentence has no start: an anchor too
        assertEquals(a.ANCHOR, NarratorHereRules.decide(4, 4, confident = true, awayMs = null))
        // The audio is in another chapter, or no audio chapter has this text: ask first
        assertEquals(a.MOVE, NarratorHereRules.decide(3, 4, confident = true, awayMs = 0))
        assertEquals(a.MOVE, NarratorHereRules.decide(null, 4, confident = false, awayMs = null))
        // The player is outside every chapter: nothing
        assertEquals(null, NarratorHereRules.decide(4, null, confident = true, awayMs = 0))
    }

    @Test
    fun theOldTimingsAndReplacedCorrectionsSurviveTheirTextForm() {
        val old = listOf(SentenceStart(SentenceId(10, 226), 4_535_007), SentenceStart(SentenceId(11, 0), 4_600_000))
        assertEquals(old, LandmarkText.parseStarts(LandmarkText.starts(old)))
        assertEquals(emptyList<SentenceStart>(), LandmarkText.parseStarts(null))
        val replaced = listOf(Landmark(7, SentenceId(10, 230), 4_700_000, Landmark.USER, 123, 456), Landmark(8, SentenceId(10, 231), 4_710_000, "user", 124, null))
        assertEquals(replaced, LandmarkText.parseLandmarks(LandmarkText.landmarks(replaced)))
    }

    @Test
    fun onlyTheRepairIsKeptNotChangesBeyondWhereOldAndNewAgreeAgain() {
        val old = listOf(0L, 5_000, 10_000, 15_000, 20_000, 25_000, 30_000)
        // Re-aligning fixed sentences 2–3, agreed at 4, then wandered off again at 5–6
        val new = listOf(0L, 5_000, 11_400, 16_300, 20_010, 23_000, 28_000)
        assertEquals(listOf(0L, 5_000, 11_400, 16_300, 20_000, 25_000, 30_000), NarratorHereRules.keepRepair(old, new, k = 2))
        // Nothing agrees: the whole stretch is the repair
        val all = listOf(0L, 6_000, 11_000, 16_000, 21_000, 26_000, 31_000)
        assertEquals(listOf(0L) + all.drop(1), NarratorHereRules.keepRepair(old, all, k = 3).let { listOf(it[0]) + it.drop(1) })
    }
}
