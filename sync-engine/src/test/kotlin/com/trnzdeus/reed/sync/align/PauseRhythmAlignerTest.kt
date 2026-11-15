package com.trnzdeus.reed.sync.align

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.measureTimedValue

/**
 * The aligner on made-up chapters with known answers. This is Reed's regression test for sync accuracy (CLAUDE.md):
 * if a change makes these numbers worse, the test fails.
 */
class PauseRhythmAlignerTest {

    private data class Score(val within1s: Double, val within3s: Double)

    private fun score(chapter: SyntheticChapter, label: String): Score {
        val (aligned, time) = measureTimedValue { PauseRhythmAligner.align(chapter.loudnessDb, chapter.sentences) }
        assertEquals(chapter.sentences.map { it.id }, aligned.map { it.id })
        val errors = aligned.indices.map { abs(aligned[it].startMs - chapter.trueStartsMs[it]) }
        val score = Score(errors.count { it <= 1_000 } / errors.size.toDouble(), errors.count { it <= 3_000 } / errors.size.toDouble())
        println(
            "%-34s %4d sentences  %5.1f%% within 1 s  %5.1f%% within 3 s  median error %4d ms  aligned in %s"
                .format(label, errors.size, 100 * score.within1s, 100 * score.within3s, errors.sorted()[errors.size / 2], time),
        )
        return score
    }

    /** Must reach Experiment 1's targets (80% within 1 s, 95% within 3 s) AND what it reached when this test was written. */
    private fun assertGood(score: Score, floor1s: Double = 0.80, floor3s: Double = 0.95) {
        val need1 = maxOf(0.80, floor1s)
        val need3 = maxOf(0.95, floor3s)
        assertTrue(score.within1s >= need1, "within 1 s: ${score.within1s} < $need1 (accuracy got worse)")
        assertTrue(score.within3s >= need3, "within 3 s: ${score.within3s} < $need3 (accuracy got worse)")
    }

    @Test
    fun chaptersOfDifferentKinds() {
        // label, chapter, regression floors (what it measured when written, minus 1 point)
        val chapters = listOf(
            Triple("plain, 8 min", SyntheticChapter(seed = 1, minutes = 8), 0.912 to 0.99), // measured 92.2 / 100
            Triple("plain, 12 min", SyntheticChapter(seed = 2, minutes = 12), 0.955 to 0.978), // 96.5 / 98.8
            // 100 / 100 with v3. Engine v4 (tuned on real narration: 85.5% → 92%) slips on 2 of its 75 sentences near the end
            // (one local mistake, not the intro); every other made-up chapter stays the same or gets better
            Triple("narrator intro, 10 min", SyntheticChapter(seed = 3, minutes = 10, withIntro = true), 0.963 to 0.977), // 97.3 / 98.7
            Triple("music break, 15 min", SyntheticChapter(seed = 4, minutes = 15, withMusicBreak = true), 0.90 to 0.954), // 91.0 / 96.4
            Triple("intro + music, 9 min", SyntheticChapter(seed = 5, minutes = 9, withIntro = true, withMusicBreak = true), 0.975 to 0.975), // 98.5 / 98.5
        )
        chapters.forEach { (label, chapter, floors) -> assertGood(score(chapter, label), floors.first, floors.second) }
    }

    @Test
    fun aFortyFiveMinuteChapterIsAccurateAndFast() {
        val chapter = SyntheticChapter(seed = 46, minutes = 45, withIntro = true, withMusicBreak = true)
        val (_, time) = measureTimedValue { PauseRhythmAligner.align(chapter.loudnessDb, chapter.sentences) }
        assertGood(score(chapter, "45 min, intro + music"), floor1s = 0.953, floor3s = 0.976) // measured 96.3 / 98.6
        assertTrue(time.inWholeMilliseconds < 5_000, "took $time")
    }

    /**
     * Step 40: the app now passes sentence lengths from phonemes. The made-up chapters' words are invented (so every one
     * is sounded out from its letters) and their audio was made by syllables, the worst case for the new estimate: it
     * must still reach Experiment 1's targets.
     */
    @Test
    fun phonemeLengthsStillMeetTheTargetsOnMadeUpChapters() {
        val length = SpokenLength(MapPronunciations(emptyMap()))
        for ((label, chapter) in listOf(
            "45 min, phoneme lengths" to SyntheticChapter(seed = 46, minutes = 45, withIntro = true, withMusicBreak = true),
            "music break, phoneme lengths" to SyntheticChapter(seed = 4, minutes = 15, withMusicBreak = true),
        )) {
            val withPhonemes = chapter.sentences.map { it.copy(units = length.units(it.text)) }
            val aligned = PauseRhythmAligner.align(chapter.loudnessDb, withPhonemes)
            val errors = aligned.indices.map { abs(aligned[it].startMs - chapter.trueStartsMs[it]) }
            val score = Score(errors.count { it <= 1_000 } / errors.size.toDouble(), errors.count { it <= 3_000 } / errors.size.toDouble())
            println("%-34s %5.1f%% within 1 s  %5.1f%% within 3 s".format(label, 100 * score.within1s, 100 * score.within3s))
            assertGood(score)
        }
    }

    @Test
    fun cleanPausesGiveExactStarts() {
        // three sentences, each followed by a clear pause: starts must be exact
        fun block(loud: Int, quiet: Int) = List(loud) { -20f } + List(quiet) { -60f }
        val loudness = (List(20) { -60f } + block(150, 40) + block(300, 80) + block(200, 50)).toFloatArray()
        val sentences = listOf(
            SentenceToAlign(0, "Kato ripe sun.", false),
            SentenceToAlign(1, "Mena lo vadi keta rumo sa linta.", true),
            SentenceToAlign(2, "Pora nevi tal sura.", false),
        )
        assertEquals(listOf(200L, 2_100L, 5_900L), PauseRhythmAligner.align(loudness, sentences).map { it.startMs })
    }

    @Test
    fun twoSentencesSaidInOneBreathAreStillPlaced() {
        // sentences 1 and 2 have no pause between them: sentence 2's start is estimated inside the block
        fun block(loud: Int, quiet: Int) = List(loud) { -20f } + List(quiet) { -60f }
        val loudness = (List(20) { -60f } + block(200, 40) + block(400, 40) + block(200, 40)).toFloatArray()
        val sentences = listOf(
            SentenceToAlign(0, "Kato ripe sun leta.", false),
            SentenceToAlign(1, "Mena lo vadi keta.", false),
            SentenceToAlign(2, "Pora nevi tal sura.", false),
            SentenceToAlign(3, "Lime kato veri sa.", false),
        )
        val starts = PauseRhythmAligner.align(loudness, sentences).map { it.startMs }
        assertEquals(200L, starts[0])
        assertEquals(2_600L, starts[1])
        assertTrue(abs(starts[2] - 4_600L) < 500, "run-together sentence at ${starts[2]}")
        assertEquals(7_000L, starts[3]) // after the 400-frame block and its pause
    }

    /**
     * 20 more chapters (6–15 min, some with an intro and/or a music break), scored together.
     * Known limit (see docs/decisions.md): a text-less intro made of short spoken phrases right at the start of the audio has the
     * same rhythm as text, so the first minute or two of such a chapter can be off. Two of these 20 have that.
     */
    @Test
    fun twentyMoreChaptersTogether() {
        var within1 = 0
        var within3 = 0
        var total = 0
        for (seed in 100 until 120) {
            val chapter = SyntheticChapter(seed, minutes = 6 + seed % 10, withIntro = seed % 2 == 0, withMusicBreak = seed % 3 == 0)
            val aligned = PauseRhythmAligner.align(chapter.loudnessDb, chapter.sentences)
            val errors = aligned.indices.map { abs(aligned[it].startMs - chapter.trueStartsMs[it]) }
            within1 += errors.count { it <= 1_000 }
            within3 += errors.count { it <= 3_000 }
            total += errors.size
        }
        val score = Score(within1 / total.toDouble(), within3 / total.toDouble())
        println("20 more chapters, %d sentences:  %.1f%% within 1 s  %.1f%% within 3 s".format(total, 100 * score.within1s, 100 * score.within3s))
        assertGood(score, floor1s = 0.94, floor3s = 0.97) // measured 95.2% / 98.2%
    }

    @Test
    fun aShortStartWindowKeepsTheFirstSentenceAtTheStart() {
        // A chapter that starts talking at once: a short heading, a pause, then short bits of speech that could pass for an
        // intro. With the 60 s window the aligner may skip the start; with a 3 s window the heading starts at the first sound.
        fun block(loud: Int, quiet: Int) = List(loud) { -20f } + List(quiet) { -60f }
        val loudness = (List(50) { -60f } + block(140, 260) + block(70, 40) + block(90, 60) + block(110, 40) + block(350, 110) +
            block(300, 60) + block(250, 80)).toFloatArray()
        val sentences = listOf(
            SentenceToAlign(0, "Chapter twelve", true),
            SentenceToAlign(1, "Kato rima,", false),
            SentenceToAlign(2, "veta lo sun", false),
            SentenceToAlign(3, "pora nevi tal.", false),
            SentenceToAlign(4, "Lime kato veri sa mena lo vadi keta rumo sa linta pora.", false),
            SentenceToAlign(5, "Nevi tal sura kato ripe sun leta mena lo vadi.", false),
            SentenceToAlign(6, "Keta rumo sa linta pora nevi tal sura.", true),
        )
        val starts = PauseRhythmAligner.align(loudness, sentences, firstStartWindowMs = 3_000).map { it.startMs }
        assertEquals(500L, starts[0]) // the first sound
        assertEquals(4_500L, starts[1])
    }

    @Test
    fun noSentencesOrNoSound() {
        assertEquals(emptyList(), PauseRhythmAligner.align(FloatArray(100) { -20f }, emptyList<SentenceToAlign<Int>>()))
        val silent = PauseRhythmAligner.align(FloatArray(100) { -60f }, listOf(SentenceToAlign(0, "Hello there.", false)))
        assertEquals(1, silent.size) // still one start for every sentence
    }

}
