package com.trnzdeus.reed.sync.landmarks

import com.trnzdeus.reed.sync.align.Pause
import com.trnzdeus.reed.sync.align.PauseMap
import com.trnzdeus.reed.sync.landmarks.LandmarkMatcher.Heard
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class LandmarksTest {
    // A made-up chapter: 40 sentences of 8 invented words (seeded, so the text doesn't repeat itself), read at 150 words
    // a minute (400 ms a word, 3.2 s a sentence).
    private val texts = java.util.Random(45).let { rnd ->
        val c = "bdfgklmnprstvz"; val v = "aeiou"
        fun syllable() = "${c[rnd.nextInt(c.length)]}${v[rnd.nextInt(v.length)]}"
        (0 until 40).map { (0 until 8).joinToString(" ") { syllable() + syllable() + syllable() } + "." }
    }
    private val words = LandmarkMatcher.chapterWords(texts)
    private val msPerWord = 400L
    private val starts = texts.indices.map { it * 8 * msPerWord }

    /** What the recogniser hears in [fromMs, toMs) of this chapter (word times exact). */
    private fun heard(fromMs: Long, toMs: Long, shiftMs: Long = 0) = words.indices
        .map { it * msPerWord }.zip(words).filter { (t, _) -> t in fromMs until toMs }
        .map { (t, w) -> Heard(w.word, t + shiftMs) }

    private val noPauses = PauseMap(emptyList(), emptyList(), 0, 0)

    /** Real speech has a breath before each sentence: a 200 ms pause ending where each sentence starts. */
    private val breaths = PauseMap(starts.drop(1).map { Pause(((it - 200) / 10).toInt(), (it / 10).toInt()) }, emptyList(), 0, starts.size * 320)

    @Test
    fun wordsAreComparedTheWayTheyAreSpoken() {
        assertEquals(listOf("kaladins", "cafe", "twenty", "one", "well", "known"), SpokenWords.heard("Kaladin’s café, 21 well-known"))
        assertEquals(listOf("one", "hundred", "and", "five"), SpokenWords.heard("105").let { it.take(2) + listOf("and") + it.drop(2) })
        assertEquals(SpokenWords.of("“Yes,” said Lift.").map { it.char }, listOf(1, 7, 12))
    }

    @Test
    fun aClipIsFoundWhereItWasRead() {
        val r = LandmarkMatcher.match(heard(32_000, 47_000), words)
        assertIs<LandmarkMatcher.Found>(r)
        assertTrue(r.starts.map { it.sentenceIndex }.containsAll(listOf(10, 11, 12, 13, 14)), "starts ${r.starts}")
    }

    @Test
    fun aPhraseThatRepeatsElsewhereIsRefused() {
        // sentences 5 and 6 appear again, word for word, as sentences 30 and 31
        val repeated = texts.toMutableList().also { it[30] = it[5]; it[31] = it[6] }
        val w = LandmarkMatcher.chapterWords(repeated)
        val clip = w.filter { it.sentenceIndex == 5 || it.sentenceIndex == 6 }.mapIndexed { i, x -> Heard(x.word, 16_000 + i * msPerWord) }
        val r = LandmarkMatcher.match(clip, w)
        assertIs<LandmarkMatcher.Refused>(r)
        assertEquals("not unique", r.reason)
    }

    @Test
    fun aClipFromAnotherChapterIsRefused() {
        val other = "the old ship sailed slowly out of the harbor while the gulls cried over the grey water and the bells rang"
        val clip = SpokenWords.heard(other).mapIndexed { i, x -> Heard(x, i * msPerWord) }
        assertIs<LandmarkMatcher.Refused>(LandmarkMatcher.match(clip, words))
    }

    @Test
    fun aMatchFarFromWhereTodaysTimingExpectsItIsRefused() {
        val r = LandmarkMatcher.match(heard(32_000, 47_000), words, expected = 200..300)
        assertIs<LandmarkMatcher.Refused>(r)
    }

    @Test
    fun landmarksBecomeAnchorsAtTheirSentences() {
        val clips = listOf(Landmarks.Clip(32_000, 47_000, heard(32_000, 47_000)))
        val r = Landmarks.find(texts, starts, breaths, 40 * 8 * msPerWord, clips)
        assertTrue(r.kept.isNotEmpty())
        for (l in r.kept.filter { !it.inside }) assertEquals(starts[l.sentenceIndex], l.atMs) // snapped onto the breath's end
        assertEquals(r.kept.map { it.sentenceIndex }, r.anchors.map { it.sentenceIndex })
    }

    @Test
    fun theLastWordHeardInsideASentenceSaysItWasStillBeingRead() {
        // the clip ends in the middle of sentence 14 (its 4th word, at 47,200 + 3 × 400 = 46,800 ms… heard until 47,000)
        val r = LandmarkMatcher.match(heard(32_000, 47_000), words)
        assertIs<LandmarkMatcher.Found>(r)
        val inside = r.starts.single { it.inside }
        assertEquals(14, inside.sentenceIndex)
        assertEquals(46_800, inside.heardMs)
    }

    @Test
    fun aLandmarkShiftedBy20SecondsIsRejected() {
        for (shift in listOf(20_000L, -20_000L)) {
            val good = heard(32_000, 47_000)
            // one sentence start in the clip heard 20 s off (its clip-mates are right)
            val k = 12
            val wrongWord = words.indexOfFirst { it.sentenceIndex == k }
            val clip = good.map { h -> if (h.startMs == wrongWord * msPerWord) h.copy(startMs = h.startMs + shift) else h }
            val r = Landmarks.find(texts, starts, breaths, 40 * 8 * msPerWord, listOf(Landmarks.Clip(32_000, 47_000, clip)))
            assertTrue(r.kept.none { it.sentenceIndex == k }, "shift $shift: kept ${r.kept}")
            assertTrue(r.rejected.any { it.sentenceIndex == k && it.reason != null }, "shift $shift: rejected ${r.rejected}")
        }
    }

    @Test
    fun withoutTheFiltersTheShiftedLandmarkWouldBeUsed() {
        val k = 12
        val wrongWord = words.indexOfFirst { it.sentenceIndex == k }
        val clip = heard(32_000, 47_000).map { h -> if (h.startMs == wrongWord * msPerWord) h.copy(startMs = h.startMs + 20_000) else h }
        val r = Landmarks.find(texts, starts, noPauses, 40 * 8 * msPerWord, listOf(Landmarks.Clip(32_000, 47_000, clip)), filters = false)
        assertTrue(r.kept.any { it.sentenceIndex == k })
    }

    @Test
    fun theUsersOwnCorrectionWins() {
        val clips = listOf(Landmarks.Clip(32_000, 47_000, heard(32_000, 47_000)))
        val user = listOf(Landmarks.UserPoint(11, 36_000))
        val r = Landmarks.find(texts, starts, breaths, 40 * 8 * msPerWord, clips, user)
        assertTrue(r.kept.none { abs(it.atMs - 36_000) < Landmarks.Settings().nearUserMs }, "kept ${r.kept}")
        assertTrue(r.rejected.any { it.reason == "near your own correction" })
    }

    @Test
    fun outOfOrderLandmarksLoseTheWeakerOne() {
        val a = Landmarks.Landmark(10, 80, 32_000, 32_000, score = 30, clipStartMs = 32_000)
        val b = Landmarks.Landmark(20, 160, 20_000, 20_000, score = 10, clipStartMs = 20_000) // later sentence, earlier time
        val (kept, rejected) = Landmarks.filter(listOf(a, b), words.size, 40 * 8 * msPerWord, emptyList(), false)
        assertEquals(listOf(a), kept)
        assertEquals("out of order", rejected.single().reason)
    }

    @Test
    fun aLandmarkSnapsToTheVoiceOnsetNearby() {
        val pauses = PauseMap(listOf(Pause(300, 412)), emptyList(), 0, 1000) // voice comes back at 4,120 ms
        assertEquals(4_120, Landmarks.snap(4_050, pauses))
        assertEquals(9_068, Landmarks.snap(9_000, pauses)) // no onset near: the constant shift
    }

    @Test
    fun theClipPlanCoversTheOpeningEveryThreeMinutesAndTheLeastSurePlace() {
        val starts = (0 until 100).map { it * 6_000L }.toMutableList()
        starts.replaceAll { if (it >= 300_000) it + 60_000 else it } // sentence 49 given a whole extra minute
        val pieces = ClipPlan.plan(660_000, starts, List(100) { 10.0 })
        assertEquals(listOf(0L, 15_000L), pieces.filter { it.why == "opening" }.map { it.startMs })
        assertEquals(listOf(180_000L, 360_000L, 540_000L), pieces.filter { it.why == "every 3 min" }.map { it.startMs })
        assertTrue(pieces.any { it.why == "least sure" && it.startMs == starts[49] - ClipPlan.EXTRA_LEAD_MS }, "$pieces")
        assertTrue(pieces.all { it.endMs - it.startMs == ClipPlan.PIECE_MS })
    }

    @Test
    fun theResamplerKeepsAToneAndItsLoudness() {
        val rate = 44_100
        val tone = FloatArray(rate) { (0.5 * sin(2 * PI * 1000 * it / rate)).toFloat() }
        val stereo = FloatArray(tone.size * 2) { tone[it / 2] }
        val out = Resampler.toSpeech(stereo, 2, rate)
        assertEquals(16_000, out.size)
        // the tone's frequency: zero crossings per second ≈ 2 × 1000
        val crossings = (1 until out.size).count { (out[it - 1] < 0) != (out[it] < 0) }
        assertTrue(crossings in 1990..2010, "crossings $crossings")
        val rms = kotlin.math.sqrt(out.drop(1000).dropLast(1000).map { it * it.toDouble() }.average())
        assertTrue(abs(rms - 0.5 / kotlin.math.sqrt(2.0)) < 0.01, "rms $rms")
    }

    @Test
    fun aClipWhoseTimeIsWrongDoesNotLineUpWithThePausesAndIsNotUsed() {
        for (shift in listOf(20_000L, -20_000L)) {
            val shifted = heard(32_000, 47_000, shiftMs = shift)
            val r = Landmarks.find(texts, starts, breaths, 40 * 8 * msPerWord, listOf(Landmarks.Clip(32_000 + shift, 47_000 + shift, shifted)))
            assertTrue(r.kept.isEmpty(), "shift $shift: kept ${r.kept}")
            assertTrue(r.rejected.all { it.reason!!.startsWith("doesn") }, "${r.rejected}")
        }
        // the same clip at its right time is used
        val right = Landmarks.find(texts, starts, breaths, 40 * 8 * msPerWord, listOf(Landmarks.Clip(32_000, 47_000, heard(32_000, 47_000))))
        assertTrue(right.kept.isNotEmpty())
    }

    /**
     * W9b, filter 5 (off in the app, docs/results-w9b.md): two minutes of speech with pauses at uneven places (seeded), a
     * word every 250 ms in speech; a clip of 15 s heard where it was said fits best there, and the same clip with its time
     * moved by 20 s fits clearly better 20 s back.
     */
    private val unevenPauses = java.util.Random(9).let { rnd ->
        val list = ArrayList<Pause>()
        var f = 50
        while (f < 12_000) { val len = 25 + rnd.nextInt(40); list += Pause(f, f + len); f += len + 80 + rnd.nextInt(300) }
        PauseMap(list, emptyList(), 0, 12_000)
    }
    private fun spokenWords(fromMs: Long, toMs: Long, shiftMs: Long = 0): List<Heard> {
        val out = ArrayList<Heard>()
        var t = fromMs
        while (t < toMs) {
            val f = (t / 10).toInt()
            val p = unevenPauses.pauses.firstOrNull { f >= it.start - 25 && f < it.end }
            if (p != null) t = p.end * 10L + 20 else { out += Heard("w", t + shiftMs); t += 250 }
        }
        return out
    }

    @Test
    fun aClipFitsTheSoundBestWhereItWasHeard() {
        val frames = Landmarks.PauseFrames(unevenPauses)
        val clip = Landmarks.Clip(40_000, 55_000, spokenWords(40_000, 55_000))
        val fit = Landmarks.shiftFit(clip, frames, 120_000)
        assertTrue(fit.checks >= Landmarks.MIN_WORD_CHECKS)
        assertEquals(1.0, fit.atZero, 0.001)
        assertTrue(fit.atZero > fit.bestElsewhere, "here ${fit.atZero}, best elsewhere ${fit.bestElsewhere} at ${fit.bestShiftMs}")
        assertTrue(fit.standOut < 0, "stand-out ${fit.standOut}")
    }

    @Test
    fun aClipWithAWrongTimeFitsBetterAtItsTruePlace() {
        val frames = Landmarks.PauseFrames(unevenPauses)
        val moved = Landmarks.Clip(60_000, 75_000, spokenWords(40_000, 55_000, shiftMs = 20_000))
        val fit = Landmarks.shiftFit(moved, frames, 120_000)
        // several shifts close to −20 s fit perfectly; the first one found counts
        assertTrue(abs(fit.bestShiftMs + 20_000) <= 200, "best place ${fit.bestShiftMs}")
        assertTrue(fit.bestElsewhere - fit.atZero > 0.05, "here ${fit.atZero}, there ${fit.bestElsewhere}")
        assertTrue(fit.standOut > 2.5, "stand-out ${fit.standOut}")
    }

    @Test
    fun pauseLookupsMatchThePauseList() {
        val frames = Landmarks.PauseFrames(PauseMap(listOf(Pause(100, 130), Pause(300, 302)), emptyList(), 0, 400, minPauseFrames = 5))
        assertTrue(frames.paused(1_000) && frames.paused(1_290) && !frames.paused(1_300) && !frames.paused(990))
        assertTrue(!frames.paused(3_000), "a dip shorter than the recording's shortest pause isn't a pause")
        assertTrue(frames.pauseBetween(900, 1_400) && !frames.pauseBetween(1_100, 1_400) && !frames.pauseBetween(2_900, 3_100))
        assertTrue(!frames.paused(-50) && !frames.paused(100_000))
    }

    @Test
    fun filter5IsOffInTheApp() {
        assertEquals(null, Landmarks.Settings().minShiftLead)
        assertEquals(null, Landmarks.Settings().maxShiftStandOut)
    }
}
