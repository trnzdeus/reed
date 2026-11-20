package com.trnzdeus.reed.sync.landmarks

import com.trnzdeus.reed.sync.align.AlignerSettings
import com.trnzdeus.reed.sync.align.Anchor
import com.trnzdeus.reed.sync.align.NarratorHabits
import com.trnzdeus.reed.sync.align.PauseRhythmAligner
import com.trnzdeus.reed.sync.align.SentenceToAlign

/**
 * A chapter aligned again with its landmarks as anchors (Step 45), the same way in the app and in the Mac tests.
 *
 * The aligner's search keeps only its cheapest partial answers (the beam), so an anchor's limit can rule out every answer
 * it kept; it then spreads the sentences evenly instead (found on Dawnshard: a chapter fell from 22 to 4 of 23). So:
 * if that happens, the landmark it can't fit is found and left out (and the next, up to [MAX_LEFT_OUT]); failing that,
 * the chapter keeps its normal (pause-rhythm) timings: a landmark may only ever help.
 */
object LandmarkAlign {
    /** How the chapter ended up: with the landmarks as found, with some the aligner couldn't fit left out, or not used. */
    enum class How { LANDMARKS, SOME_LEFT_OUT, NOT_USED }

    class Outcome<K>(val learned: PauseRhythmAligner.Learned<K>?, val how: How, val leftOut: List<Anchor> = emptyList())

    /** At most this many landmarks are left out of one chapter before giving up on its landmarks altogether. */
    const val MAX_LEFT_OUT = 6

    fun <K> align(
        loudnessDb: FloatArray,
        sentences: List<SentenceToAlign<K>>,
        firstStartWindowMs: Long,
        settings: AlignerSettings,
        user: List<Anchor>,
        found: Landmarks.Result,
        prior: NarratorHabits?,
        landmarkSettings: Landmarks.Settings = Landmarks.Settings(),
    ): Outcome<K> {
        if (found.anchors.isEmpty()) return Outcome(null, How.NOT_USED)
        fun run(anchors: List<Anchor>) = PauseRhythmAligner.alignLearning(loudnessDb, sentences, firstStartWindowMs, settings,
            anchors = user + anchors, preferences = found.preferences.filter { p -> anchors.any { it.sentenceIndex == p.sentenceIndex } }, prior = prior)
        val all = run(found.anchors)
        if (!all.fellBack) return Outcome(all, How.LANDMARKS)
        // Leave out the landmark(s) the aligner can't fit: the shortest run of them (in reading order) that no longer fits
        // ends with the culprit, found by halving.
        var anchors = found.anchors.sortedBy { it.sentenceIndex }
        val leftOut = ArrayList<Anchor>()
        while (leftOut.size < MAX_LEFT_OUT) {
            var lo = 0 // the first lo anchors fit
            var hi = anchors.size // the first hi don't
            while (hi - lo > 1) {
                val mid = (lo + hi) / 2
                if (run(anchors.take(mid)).fellBack) hi = mid else lo = mid
            }
            leftOut += anchors[hi - 1]
            anchors = anchors.filterIndexed { i, _ -> i != hi - 1 }
            val r = run(anchors)
            if (!r.fellBack) return Outcome(r, How.SOME_LEFT_OUT, leftOut)
        }
        return Outcome(null, How.NOT_USED, found.anchors)
    }
}
