package com.trnzdeus.reed.sync.chapters

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SectionCheckTest {
    private val minute = 60_000L

    @Test
    fun aUsualPaceIsFine() {
        assertFalse(SectionCheck.check(words = 6_000, audioMs = 40 * minute).unsure) // 150 wpm
        assertFalse(SectionCheck.check(words = 3_200, audioMs = 40 * minute).unsure) // 80 wpm: slow, still a narrator
        assertFalse(SectionCheck.check(words = 12_000, audioMs = 40 * minute).unsure) // 300 wpm: very fast, still possible
    }

    @Test
    fun fourChaptersOfTextInOneChaptersAudioIsUnsure() {
        // A Christmas Carol in Step 41d: staves 1–4 (26,146 words) given to stave 1's 36.9 minutes
        val r = SectionCheck.check(words = 26_146, audioMs = 2_215_419)
        assertTrue(r.unsure)
        assertEquals(708.0, r.wpm, 1.0)
        assertEquals("26,146 words in 36.9 min = 708 wpm (narrators: 75–320)", r.describe())
        // ...and the other way round: a short text for a long stretch of audio
        assertTrue(SectionCheck.check(words = 1_000, audioMs = 30 * minute).unsure) // 33 wpm
    }

    @Test
    fun shortChaptersAreNeverJudged() {
        assertFalse(SectionCheck.check(words = 24, audioMs = 14_000).unsure) // a dedication
        assertFalse(SectionCheck.check(words = 150, audioMs = 10 * minute).unsure) // too few words to tell
        assertFalse(SectionCheck.check(words = 200, audioMs = 90_000).unsure) // 133 wpm in short audio: fine
    }

    @Test
    fun shortAudioIsJudgedOnlyForBeingTooFast() {
        // R2: Razorblade Tears' 28 s credits track paired with a 493-word chapter (1,056 wpm) is a wrong pairing
        assertTrue(SectionCheck.check(words = 493, audioMs = 28_000).unsure)
        assertTrue(SectionCheck.check(words = 2_000, audioMs = 90_000).unsure) // 1,333 wpm
        // ...a usual pace in short audio is fine
        assertFalse(SectionCheck.check(words = 210, audioMs = 110_000).unsure) // 115 wpm
        assertFalse(SectionCheck.check(words = 250, audioMs = 50_000).unsure) // 300 wpm: fast, still possible
        // no audio at all: nothing to judge
        assertFalse(SectionCheck.check(words = 5_000, audioMs = 0).unsure)
    }
}
