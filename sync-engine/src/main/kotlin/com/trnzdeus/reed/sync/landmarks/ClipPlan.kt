package com.trnzdeus.reed.sync.landmarks

/**
 * Which parts of a chapter the recogniser listens to (Step 45), all in 15 s pieces:
 * - the chapter's first 30 s (two pieces: catches an unread preface, a title inside a LibriVox notice), and where
 *   today's timing puts the text's first sentence when that is later;
 * - then one piece about every 3 minutes;
 * - plus extra pieces where the aligner is least sure: around sentences whose time in the audio is far from what their
 *   length predicts (more than twice or under half; e.g. a sentence given a whole minute), at most one per 3 minutes.
 * Times are ms of the chapter's own audio.
 */
object ClipPlan {
    const val PIECE_MS = 15_000L
    const val EVERY_MS = 180_000L
    const val OPENING_MS = 30_000L
    /** An extra piece starts this long before the doubtful sentence. */
    const val EXTRA_LEAD_MS = 5_000L
    const val TOO_LONG = 2.0
    const val TOO_SHORT = 0.5

    data class Piece(val startMs: Long, val endMs: Long, val why: String)

    /**
     * @param starts today's sentence starts (chapter ms), in order
     * @param units each sentence's expected length (the aligner's units)
     */
    fun plan(chapterMs: Long, starts: List<Long>, units: List<Double>): List<Piece> {
        val pieces = ArrayList<Piece>()
        fun add(at: Long, why: String) {
            val s = at.coerceIn(0, maxOf(0, chapterMs - PIECE_MS))
            if (s >= chapterMs) return
            pieces += Piece(s, minOf(chapterMs, s + PIECE_MS), why)
        }
        var t = 0L
        while (t < OPENING_MS && t < chapterMs) { add(t, "opening"); t += PIECE_MS }
        t = EVERY_MS
        while (t + PIECE_MS <= chapterMs) { add(t, "every 3 min"); t += EVERY_MS }
        // where the text starts, when today's timing puts it after the opening (a notice, credits or a preface came first:
        // A Christmas Carol's Stave One begins after a preface that isn't part of its text)
        // (the piece starts where the text is expected: the opening pieces already hear what comes before it, and a piece that
        // is mostly preface has too few of the chapter's words to match)
        starts.firstOrNull()?.let { first ->
            if (first > OPENING_MS && pieces.none { kotlin.math.abs(it.startMs - first) < PIECE_MS }) add(first, "text starts")
        }
        // the least sure stretches: a sentence's share of time far from its share of the words
        val n = starts.size
        if (n >= 2 && units.size == n) {
            val spanEnd = { k: Int -> if (k + 1 < n) starts[k + 1] else chapterMs }
            val totalUnits = units.sum()
            val spoken = chapterMs - starts[0]
            if (totalUnits > 0 && spoken > 0) {
                val msPerUnit = spoken / totalUnits
                val doubt = (0 until n).mapNotNull { k ->
                    val expected = units[k] * msPerUnit
                    if (expected < 2_000) return@mapNotNull null // too short to judge (titles, "Yes.")
                    val ratio = (spanEnd(k) - starts[k]) / expected
                    if (ratio > TOO_LONG || ratio < TOO_SHORT) k to maxOf(ratio, 1 / ratio) else null
                }.sortedByDescending { it.second }
                val budget = maxOf(1L, chapterMs / EVERY_MS).toInt()
                var used = 0
                for ((k, _) in doubt) {
                    if (used >= budget) break
                    val at = starts[k] - EXTRA_LEAD_MS
                    if (pieces.any { kotlin.math.abs(it.startMs - at) < PIECE_MS * 2 }) continue
                    add(at, "least sure")
                    used++
                }
            }
        }
        return pieces.sortedBy { it.startMs }.distinctBy { it.startMs }
    }
}
