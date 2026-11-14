package com.trnzdeus.reed.sync.align

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The regression check on real narrators (Step 39c): every change to the aligner is judged on BOTH books, so it can't
 * be tuned to one. Each `testdata/<book>-aligner/` folder holds the app's exported aligner input (numbers only) and the
 * measured true sentence starts (see docs/test-material.md). Skipped when a folder isn't there (CI: testdata/ is
 * git-ignored).
 *
 * The floors are today's results (engine v4, 15 Nov 2026) minus 2 points: a change may not make either book worse.
 * When a change makes a book clearly better, raise its floor.
 */
class RealBookAlignmentTest {
    private val testdata = File(System.getProperty("user.dir")).parentFile.resolve("testdata")

    /** Dawnshard (studio M4B, one narrator): truth from the ear check (Whisper + voice onset), 486 sentences. */
    @Test
    fun dawnshardStaysAsGoodAsItIs() = check("dawnshard-aligner", floorPercent = 93.4 - 2)

    /**
     * Jekyll & Hyde (LibriVox, read by Kristin Hughes): truth from Whisper transcripts of the whole files moved to the
     * voice onset, 661 sentences. This reader runs sentences together and pauses at commas: the aligner, tuned on
     * Dawnshard, falls behind in long stretches (the last chapter worst). Room to improve, so the floor is low.
     */
    @Test
    fun jekyllStaysAsGoodAsItIs() = check("jekyll-aligner", floorPercent = 64.1 - 2)

    private fun check(folder: String, floorPercent: Double) {
        val dir = testdata.resolve(folder)
        if (!dir.resolve("truth.tsv").exists()) return println("$folder: not there, skipped")
        val s = RealChapters.load(dir).score()
        println("%s: %d/%d (%.1f%%) within 0.5 s, %d within 0.1 s; per chapter%s".format(folder, s.within, s.total, s.percent, s.tenth, s.perChapter))
        assertTrue(s.percent >= floorPercent, "$folder: %.1f%% within 0.5 s, below the floor of %.1f%%".format(s.percent, floorPercent))
    }
}
