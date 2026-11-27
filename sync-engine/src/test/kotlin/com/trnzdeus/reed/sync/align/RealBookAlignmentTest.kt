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
 * As in the app: sentence lengths from phonemes (engine v6, Step 40; CMUdict read like the app's dictionary, [CmuDict]),
 * clauses at ; and : as pieces of their own and titles at a file's start handled (engine v7, Step 40c), narrator learning
 * (engine v8, Step 41), pauses that work with room noise (engine v9, Step 41c). The floors are the results when each was
 * last raised (engine v8, v9 or v10, 15–16 Nov 2026) minus 2 points: a change may not make any book worse. When a change makes a book clearly better, raise its floor.
 */
class RealBookAlignmentTest {
    companion object {
        /**
         * The aligner folders' format this engine reads (chapters.tsv + c<N>.f32 / c<N>.tsv + truth). Raise it when the
         * export changes; the test pack (tools/make-testpack.sh FORMAT) must then be made again on the Mac.
         */
        const val ALIGNER_FORMAT = 1
    }

    private val testdata = File(System.getProperty("user.dir")).parentFile.resolve("testdata")

    /**
     * Dawnshard (studio M4B, two narrators): the tuning set, truth from the ear check (Whisper + voice onset), 558
     * sentences (re-measured in Step 41 with the fixed tool).
     */
    @Test
    fun dawnshardStaysAsGoodAsItIs() = check("dawnshard-aligner", "truth.tsv", floorPercent = 95.2 - 2)

    /** Dawnshard's held-out set: 544 sentences from three fresh ear-check samples (re-measured in Step 41), never tuned on. */
    @Test
    fun dawnshardHeldOutStaysAsGoodAsItIs() = check("dawnshard-aligner", "truth-heldout.tsv", floorPercent = 95.6 - 2)

    /**
     * Jekyll & Hyde (LibriVox, read by Kristin Hughes): truth re-measured in Step 40c for every sentence it could find
     * (1,074 of 1,123) with the ear check's method (Whisper DTW − 110 ms, snapped to the voice onset;
     * tools/earcheck/transcript_truth.py). This reader pauses at semicolons almost like at full stops: engine v6 79.1%,
     * v7 (clause pieces) 91.5%, v8 (narrator learning) 93.4%, v9 (room-noise pauses) 94.5%. Never used for tuning.
     */
    @Test
    fun jekyllStaysAsGoodAsItIs() = check("jekyll-aligner", "truth.tsv", floorPercent = 94.5 - 2)

    /**
     * The Call of the Wild (LibriVox, read by Tom Crawford, an UN-muted home recording with room noise): the final exam of
     * Step 41b (68.6%, never seen before then), fixed in Step 41c (engine v9: 91.9%; v10, fix (a) dropped: 93.1%). Its numbers have been seen, so it is
     * a check now, not an exam. Truth: the same method as Jekyll's, built before the engine ever ran on it (1,534
     * sentences).
     */
    @Test
    fun theCallOfTheWildStaysAsGoodAsItIs() = check("cotw-aligner", "truth.tsv", floorPercent = 93.1 - 2)

    /**
     * A Christmas Carol (LibriVox, read by Jeff Robinson, room noise): the second final exam (Step 41d, 0%: four staves in
     * one EPUB file); Step 41e synced by contents sections (48.0%); Step 41f dropped fix (a) (engine v10: 96.3%). Truth: the
     * same method, built before the engine ran on it (1,672 sentences in their own staves).
     */
    @Test
    fun aChristmasCarolStaysAsGoodAsItIs() = check("carol-aligner", "truth.tsv", floorPercent = 96.3 - 2)

    /**
     * Pride and Prejudice (LibriVox, read by Karen Savage, room noise; 61 chapters in 7 EPUB files): the third final exam
     * (Step 41g, engine v10 untouched: 93.0%, 5,228 of 5,623 sentences in all 61 chapters). Truth: the same method, built
     * and fingerprinted before the engine ran on it.
     */
    @Test
    fun prideAndPrejudiceStaysAsGoodAsItIs() = check("pp-aligner", "truth.tsv", floorPercent = 93.0 - 2)

    private fun check(folder: String, truth: String, floorPercent: Double) {
        val dir = testdata.resolve(folder)
        // The test pack (tools/fetch-testpack.sh) carries the four public-domain books' folders; Dawnshard's never leave the Mac
        val inPack = folder != "dawnshard-aligner"
        val require = inPack && System.getenv("REED_REQUIRE_FLOORS") == "1"
        testdata.resolve("testpack-version.txt").takeIf { inPack && it.exists() }?.let { v ->
            val format = v.readLines().firstOrNull { it.startsWith("format=") }?.substringAfter('=')?.toIntOrNull()
            assertTrue(format == ALIGNER_FORMAT, "test pack out of date: its aligner folders are format $format, this engine " +
                "expects $ALIGNER_FORMAT. Add a [night] item \"regenerate the test pack\" to docs/todo.md (tools/make-testpack.sh).")
        }
        if (!dir.resolve(truth).exists()) {
            assertTrue(!require, "$folder/$truth: missing, and REED_REQUIRE_FLOORS=1 (run tools/fetch-testpack.sh)")
            return println("FLOOR SKIPPED: $folder/$truth (not there)")
        }
        val cmu = CmuDict.pronunciations
        if (cmu == null) {
            assertTrue(!require, "$folder: no CMUdict, and REED_REQUIRE_FLOORS=1 (python3 tools/build-dictionary.py --fetch-only)")
            return println("FLOOR SKIPPED: $folder (no CMUdict: tools/build-dictionary.py --fetch-only)")
        }
        println("FLOOR RAN: $folder/$truth")
        val s = RealChapters.load(dir, truth, length = SpokenLength(cmu), clauses = true).let { it.score(aligned = it.align(learning = true)) }
        println("%s/%s: %d/%d (%.1f%%) within 0.5 s, %d within 0.1 s, median gap %d ms; per chapter%s".format(folder, truth, s.within, s.total, s.percent, s.tenth, s.medianGapMs, s.perChapter))
        assertTrue(s.percent >= floorPercent, "$folder/$truth: %.1f%% within 0.5 s, below the floor of %.1f%%".format(s.percent, floorPercent))
    }
}
