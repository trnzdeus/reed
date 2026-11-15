package com.trnzdeus.reed.sync.align

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The regression check on real narrators (Step 39c): every change to the aligner is judged on BOTH books, so it can't
 * be tuned to one. Each `testdata/<book>-aligner/` folder holds the app's exported aligner input (loudness, sentence
 * texts) and the measured true sentence starts (see docs/test-material.md). Skipped when a folder or CMUdict isn't
 * there (CI: testdata/ and tools/dictionary-src/ are git-ignored).
 *
 * Since engine v6 (Step 40) sentence lengths come from phonemes, as in the app: CMUdict read like the app's dictionary
 * ([CmuDict]). The floors are today's results (engine v6, 15 Nov 2026) minus 2 points: a change may not make either
 * book worse. When a change makes a book clearly better, raise its floor.
 */
class RealBookAlignmentTest {
    private val testdata = File(System.getProperty("user.dir")).parentFile.resolve("testdata")

    /** Dawnshard (studio M4B, one narrator): the tuning set, truth from the ear check (Whisper + voice onset), 486 sentences. */
    @Test
    fun dawnshardStaysAsGoodAsItIs() = check("dawnshard-aligner", "truth.tsv", floorPercent = 93.2 - 2)

    /** Dawnshard's held-out set (Step 40): 462 sentences from three fresh ear-check samples, never used for tuning. */
    @Test
    fun dawnshardHeldOutStaysAsGoodAsItIs() = check("dawnshard-aligner", "truth-heldout.tsv", floorPercent = 94.2 - 2)

    /**
     * Jekyll & Hyde (LibriVox, read by Kristin Hughes): truth from Whisper transcripts of the whole files moved to the
     * voice onset, 661 sentences. This reader runs sentences together and pauses at commas: with syllables the aligner
     * fell behind in long stretches (64%); phoneme lengths (Step 40) got it to 73%. Never used for tuning.
     */
    @Test
    fun jekyllStaysAsGoodAsItIs() = check("jekyll-aligner", "truth.tsv", floorPercent = 72.6 - 2)

    private fun check(folder: String, truth: String, floorPercent: Double) {
        val dir = testdata.resolve(folder)
        if (!dir.resolve(truth).exists()) return println("$folder/$truth: not there, skipped")
        val cmu = CmuDict.pronunciations ?: return println("$folder: no CMUdict (tools/build-dictionary.py --fetch-only), skipped")
        val s = RealChapters.load(dir, truth, length = SpokenLength(cmu)).score()
        println("%s/%s: %d/%d (%.1f%%) within 0.5 s, %d within 0.1 s, median gap %d ms; per chapter%s".format(folder, truth, s.within, s.total, s.percent, s.tenth, s.medianGapMs, s.perChapter))
        assertTrue(s.percent >= floorPercent, "$folder/$truth: %.1f%% within 0.5 s, below the floor of %.1f%%".format(s.percent, floorPercent))
    }
}
