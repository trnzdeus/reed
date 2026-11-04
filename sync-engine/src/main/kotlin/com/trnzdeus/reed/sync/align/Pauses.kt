package com.trnzdeus.reed.sync.align

/** Loudness comes in frames of 10 ms: frame n covers n×10 ms … (n+1)×10 ms. */
const val FRAME_MS = 10L

/**
 * A place where a sentence may start: the end of a pause (or the very first sound).
 * @param frame the first loud frame after the pause
 * @param pauseFrames how long the quiet run just before it was, in frames
 */
data class Candidate(val frame: Int, val pauseFrames: Int) {
    val timeMs: Long get() = frame * FRAME_MS
    val pauseMs: Long get() = pauseFrames * FRAME_MS
}

/** A quiet run: frames [start] (inclusive) to [end] (exclusive). */
data class Pause(val start: Int, val end: Int) {
    val frames: Int get() = end - start
}

/** What [Pauses.detect] found in one chapter's loudness. */
class PauseMap(
    val pauses: List<Pause>,
    /** Possible sentence starts, in time order. */
    val candidates: List<Candidate>,
    /** The first and last loud frames (speech runs from [firstSpeech] to [lastSpeechEnd], exclusive). */
    val firstSpeech: Int,
    val lastSpeechEnd: Int,
)

object Pauses {
    /** A pause is at least this many quiet frames (50 ms). Shorter dips are gaps between words. */
    const val MIN_PAUSE_FRAMES = 5

    /**
     * Finds the pauses. A frame is quiet when it's below p10 + 0.25 × (p90 − p10) of this chapter's loudness
     * (p10 = the level 10% of frames are below, roughly the silence; p90 = roughly normal speech). Because the threshold
     * comes from the chapter itself, it works for quiet and loud recordings alike.
     */
    fun detect(loudnessDb: FloatArray): PauseMap {
        if (loudnessDb.isEmpty()) return PauseMap(emptyList(), emptyList(), 0, 0)
        val threshold = threshold(loudnessDb)
        val quiet = BooleanArray(loudnessDb.size) { loudnessDb[it] < threshold }

        val firstSpeech = quiet.indexOfFirst { !it }.let { if (it < 0) loudnessDb.size else it }
        val lastSpeechEnd = quiet.indexOfLast { !it } + 1
        val pauses = mutableListOf<Pause>()
        var runStart = -1
        for (f in firstSpeech until lastSpeechEnd) {
            if (quiet[f]) {
                if (runStart < 0) runStart = f
            } else if (runStart >= 0) {
                if (f - runStart >= MIN_PAUSE_FRAMES) pauses += Pause(runStart, f)
                runStart = -1
            }
        }
        // The very first sound is a candidate too (its "pause" is the silence before it); then every pause's end
        val candidates = buildList {
            if (firstSpeech < lastSpeechEnd) add(Candidate(firstSpeech, firstSpeech))
            pauses.forEach { add(Candidate(it.end, it.frames)) }
        }
        return PauseMap(pauses, candidates, firstSpeech, lastSpeechEnd)
    }

    /** The level below which a frame counts as quiet (dB), for this chapter. */
    fun threshold(loudnessDb: FloatArray): Float {
        val sorted = loudnessDb.copyOf().also { it.sort() }
        val p10 = sorted[(sorted.size * 0.10).toInt().coerceAtMost(sorted.lastIndex)]
        val p90 = sorted[(sorted.size * 0.90).toInt().coerceAtMost(sorted.lastIndex)]
        return p10 + 0.25f * (p90 - p10)
    }
}
