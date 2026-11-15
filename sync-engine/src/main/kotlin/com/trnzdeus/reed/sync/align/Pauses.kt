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
    /** Step 41c: the recording's background noise (dB); null = muted to digital silence between phrases */
    val noiseFloorDb: Float? = null,
    /** The level below which a frame counted as quiet (dB) */
    val thresholdDb: Float = 0f,
    /** The shortest quiet run that counted as a pause here (frames) */
    val minPauseFrames: Int = Pauses.MIN_PAUSE_FRAMES,
)

/**
 * How [Pauses.detect] decides what a pause is (Step 41c). The defaults are the app's.
 * @param noiseMarginDb in a recording with background noise, quiet = no more than this far above the noise floor; null =
 *   the noise isn't looked at (engine v8's rule only)
 * @param adaptiveMinimum the shortest pause follows from the recording (the split between short gaps inside speech and
 *   real pauses); false = always [Pauses.MIN_PAUSE_FRAMES]
 * @param maxMinimumFrames the adaptive minimum never goes above this
 */
data class PauseRules(
    val noiseMarginDb: Float? = 6f,
    val adaptiveMinimum: Boolean = true,
    val maxMinimumFrames: Int = 12,
) {
    companion object {
        /** Engine v8's rules (Step 41b's exam ran with these) */
        val V8 = PauseRules(noiseMarginDb = null, adaptiveMinimum = false)
    }
}

object Pauses {
    /** The shortest pause in any recording (50 ms); on recordings muted between phrases also the usual one. */
    const val MIN_PAUSE_FRAMES = 5

    /** A frame at or below this is digital silence (a recording muted between phrases), not background noise. */
    const val DIGITAL_SILENCE_DB = -90f

    /** Studies (Mac tests) may swap the rules for a run; the app never changes them. */
    @Volatile
    internal var rules: PauseRules = PauseRules()

    /**
     * Finds the pauses.
     *
     * Quiet: below p10 + 0.25 × (p90 − p10) of this chapter's loudness (p10 = the level 10% of frames are below, roughly
     * the silence; p90 = roughly normal speech). In a recording with background noise (Step 41c), ALSO no more than
     * [PauseRules.noiseMarginDb] above the measured noise floor ([noiseFloor]): with noise, 25% of the way to speech can
     * be high enough to catch soft sounds inside words.
     *
     * A pause: a quiet run at least as long as the split between the short gaps inside speech and real pauses, measured
     * from this chapter ([minimumPause]).
     */
    fun detect(loudnessDb: FloatArray, rules: PauseRules = this.rules): PauseMap {
        if (loudnessDb.isEmpty()) return PauseMap(emptyList(), emptyList(), 0, 0)
        val noise = noiseFloor(loudnessDb)
        val threshold = threshold(loudnessDb, rules, noise)
        val quiet = BooleanArray(loudnessDb.size) { loudnessDb[it] < threshold }

        val firstSpeech = quiet.indexOfFirst { !it }.let { if (it < 0) loudnessDb.size else it }
        val lastSpeechEnd = quiet.indexOfLast { !it } + 1
        val runs = mutableListOf<Pause>()
        var runStart = -1
        for (f in firstSpeech until lastSpeechEnd) {
            if (quiet[f]) {
                if (runStart < 0) runStart = f
            } else if (runStart >= 0) {
                runs += Pause(runStart, f)
                runStart = -1
            }
        }
        val minimum = if (rules.adaptiveMinimum) minimumPause(runs.map { it.frames }, rules.maxMinimumFrames) else MIN_PAUSE_FRAMES
        val pauses = runs.filter { it.frames >= minimum }
        // The very first sound is a candidate too (its "pause" is the silence before it); then every pause's end
        val candidates = buildList {
            if (firstSpeech < lastSpeechEnd) add(Candidate(firstSpeech, firstSpeech))
            pauses.forEach { add(Candidate(it.end, it.frames)) }
        }
        return PauseMap(pauses, candidates, firstSpeech, lastSpeechEnd, noise, threshold, minimum)
    }

    /** The level below which a frame counts as quiet (dB), for this chapter. */
    fun threshold(loudnessDb: FloatArray, rules: PauseRules = this.rules, noise: Float? = noiseFloor(loudnessDb)): Float {
        val sorted = loudnessDb.copyOf().also { it.sort() }
        val p10 = sorted[(sorted.size * 0.10).toInt().coerceAtMost(sorted.lastIndex)]
        val p90 = sorted[(sorted.size * 0.90).toInt().coerceAtMost(sorted.lastIndex)]
        val classic = p10 + 0.25f * (p90 - p10)
        val margin = rules.noiseMarginDb ?: return classic
        return if (noise == null) classic else minOf(classic, noise + margin)
    }

    /**
     * The recording's background noise (dB): the typical level of the quietest 10% of frames (their median, i.e. the
     * 5th percentile). Null when that is digital silence: the recording was muted between phrases, so there is no noise
     * to measure and the quiet parts are unmistakable.
     */
    fun noiseFloor(loudnessDb: FloatArray): Float? {
        if (loudnessDb.isEmpty()) return null
        val sorted = loudnessDb.copyOf().also { it.sort() }
        val p05 = sorted[(sorted.size * 0.05).toInt().coerceAtMost(sorted.lastIndex)]
        return p05.takeIf { it > DIGITAL_SILENCE_DB }
    }

    /**
     * The shortest quiet run that counts as a pause in this chapter (frames): the split between the many short gaps
     * inside and between words and the real pauses, found from the chapter's own runs.
     *
     * The runs' lengths (on a log scale: 20 ms vs 40 ms is as different as 200 ms vs 400 ms) fall into two groups. Otsu's
     * method picks the cut that separates them best (the largest difference between the two groups' typical lengths,
     * weighted by their sizes); it needs no setting. Runs of one frame (10 ms) are left out: at this resolution they're
     * not gaps at all. The cut is kept within [MIN_PAUSE_FRAMES]…[maxFrames].
     */
    fun minimumPause(runFrames: List<Int>, maxFrames: Int): Int {
        val logs = runFrames.filter { it >= 2 }.map { kotlin.math.ln(it.toDouble()) }.sorted()
        if (logs.size < 10) return MIN_PAUSE_FRAMES
        val total = logs.sum()
        var best = -1.0
        var cut = MIN_PAUSE_FRAMES
        var below = 0.0
        var i = 0
        for (t in 3..60) { // the cut: runs shorter than t frames vs t or longer
            val lt = kotlin.math.ln(t.toDouble())
            while (i < logs.size && logs[i] < lt) { below += logs[i]; i++ }
            if (i == 0 || i == logs.size) continue
            val w0 = i.toDouble() / logs.size
            val m0 = below / i
            val m1 = (total - below) / (logs.size - i)
            val between = w0 * (1 - w0) * (m1 - m0) * (m1 - m0)
            if (between > best) { best = between; cut = t }
        }
        return cut.coerceIn(MIN_PAUSE_FRAMES, maxOf(MIN_PAUSE_FRAMES, maxFrames))
    }
}
