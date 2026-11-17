package com.trnzdeus.reed.sync.chapters

import kotlin.math.ln

/**
 * Step 41i: where a one-file book's chapters are, from the PATTERN of their lengths, without assuming where the reading
 * starts.
 *
 * The book gives each section's word count; the silence map (the MP3's quiet stretches, Step 39b) gives where the long
 * pauses are. A narrator reads at a fairly steady pace, so the gaps between chapter breaks are in about the same
 * proportions as the chapters' word counts: 10 min, 4 min, 9 min, 6 min… That sequence of gaps is found among the pauses
 * (dynamic programming, like the sentence aligner, at chapter level). The pace itself is measured from the audio: every
 * pace on a grid is tried and the one whose pattern fits best wins. Nothing is decoded, so it takes a fraction of a
 * second.
 *
 * Front and back matter (a preface, a dedication, notes…: [Section.optional]) may or may not be read; the fit decides.
 * A skipped section takes no time (its start and end are the same moment). The first chapter may start anywhere in the
 * first [MAX_EDGE_MS] (a spoken intro, or front matter read but not in the text), and the last may end anywhere in the
 * final [MAX_EDGE_MS] (credits).
 */
object ChapterPattern {

    /** One section of the book in reading order: its words, and whether it may be left unread (front or back matter). */
    data class Section(val words: Int, val optional: Boolean)

    /**
     * The best fit. [read]: per section, whether it's read aloud. [starts]: per section, where it starts (ms; a skipped
     * section's start = the next one's), and one more entry: where the last read section ends.
     */
    class Fit(
        val read: BooleanArray,
        val starts: LongArray,
        /** Per boundary: on a pause of the silence map (a firm guess), or placed by word share between two (a rough one). */
        val onPause: BooleanArray,
        val msPerWord: Double,
        val cost: Double,
        val tookMs: Long,
    )

    /** Null if there's nothing to fit (no sections, or no silence map). */
    fun match(sections: List<Section>, quiet: List<LongRange>, totalMs: Long): Fit? {
        if (sections.isEmpty() || quiet.isEmpty() || totalMs <= 0) return null
        val began = System.nanoTime()
        // The places a chapter can start: the file's start and end, and just before the voice resumes after each pause
        val points = buildList {
            add(Point(0, 0))
            quiet.forEach { r -> add(Point(maxOf(r.first, r.last - SingleFileChapters.LEAD_IN_MS), r.last - r.first)) }
            add(Point(totalMs, 0))
        }.sortedBy { it.ms }.distinctBy { it.ms }
        // A coarse pass over the paces, then a fine one round the best
        var best: Run? = null
        fun tryPace(p: Double) {
            val r = run(sections, points, totalMs, p, keepPath = false) ?: return
            if (best == null || r.cost < best!!.cost) best = r
        }
        var p = MIN_MS_PER_WORD
        while (p <= MAX_MS_PER_WORD) { tryPace(p); p *= 1 + COARSE_STEP }
        val coarse = best?.msPerWord ?: return null
        var q = coarse / (1 + COARSE_STEP)
        while (q <= coarse * (1 + COARSE_STEP)) { tryPace(q); q *= 1 + FINE_STEP }
        val winner = run(sections, points, totalMs, best!!.msPerWord, keepPath = true) ?: return null
        return Fit(winner.read!!, winner.starts!!, winner.onPause!!, winner.msPerWord, winner.cost, (System.nanoTime() - began) / 1_000_000)
    }

    private class Point(val ms: Long, val pauseMs: Long)
    private class Run(val cost: Double, val msPerWord: Double, val read: BooleanArray?, val starts: LongArray?, val onPause: BooleanArray?)

    /**
     * The cheapest pattern at one pace (dynamic programming over boundaries). Boundary k (where section k starts) sits on
     * a point, or (when the silence map missed that break) between two points: then a run of up to [MAX_UNSEEN] + 1
     * sections shares one stretch, split by their words, and the unseen boundaries are only guesses ([Fit.onPause]).
     */
    private fun run(sections: List<Section>, points: List<Point>, totalMs: Long, msPerWord: Double, keepPath: Boolean): Run? {
        val n = sections.size
        val m = points.size
        val times = LongArray(m) { points[it].ms }
        val bonus = DoubleArray(m) { j -> points[j].pauseMs.takeIf { it > 0 }?.let { PAUSE_WEIGHT * ln(it.toDouble() / BASE_PAUSE_MS).coerceAtLeast(0.0) } ?: 0.0 }
        val words = DoubleArray(n) { sections[it].words.coerceAtLeast(1).toDouble() }
        // A clear chapter break, or the file's own start or end: where a section that may be unread must begin and end
        val clear = BooleanArray(m) { j -> j == 0 || j == m - 1 || points[j].pauseMs >= SingleFileChapters.CLEAR_BREAK_MS }
        // cost[k][j]: boundary k on point j; from[k][j] = (earlier boundary, its point); -1 = none
        val cost = Array(n + 1) { DoubleArray(m) { Double.POSITIVE_INFINITY } }
        val fromK = if (keepPath) Array(n + 1) { IntArray(m) { -1 } } else null
        val fromJ = if (keepPath) Array(n + 1) { IntArray(m) { -1 } } else null
        // Boundary 0 (where the first section starts): within the first minutes
        for (j in 0 until m) if (times[j] <= MAX_EDGE_MS) cost[0][j] = EDGE_WEIGHT * times[j] / MAX_EDGE_MS - bonus[j]
        for (k in 1..n) {
            val row = cost[k]
            // An optional section left unread: boundary k on the same point as boundary k - 1
            if (sections[k - 1].optional) for (j in 0 until m) {
                val c = cost[k - 1][j] + SKIP_COST
                if (c < row[j]) { row[j] = c; fromK?.get(k)?.set(j, k - 1); fromJ?.get(k)?.set(j, j) }
            }
            // Read: from boundary k - r (r sections in one stretch; r > 1 = breaks the silence map didn't show)
            var sum = 0.0
            for (r in 1..minOf(MAX_UNSEEN + 1, k)) {
                sum += words[k - r]
                val expected = msPerWord * sum
                val lo = (expected * MIN_RATIO).toLong()
                val hi = (expected * MAX_RATIO).toLong()
                val prev = cost[k - r]
                val penalty = UNSEEN_COST * (r - 1)
                // Front or back matter read aloud stands apart: it begins and ends at clear breaks (else an ordinary
                // pause a few minutes before the end could pass for a short appendix)
                val alone = r == 1 && sections[k - 1].optional
                var first = 0
                for (j in 0 until m) {
                    val tj = times[j]
                    while (first < j && tj - times[first] > hi) first++
                    if (alone && !clear[j]) continue
                    var i = first
                    var bestC = row[j]
                    var bestI = -1
                    while (i < j && tj - times[i] >= lo) {
                        val c = prev[i]
                        if (c < Double.POSITIVE_INFINITY && (!alone || clear[i])) {
                            val q = ln((tj - times[i]) / expected) / SPREAD
                            val total = c + q * q - bonus[j] + penalty
                            if (total < bestC) { bestC = total; bestI = i }
                        }
                        i++
                    }
                    if (bestI >= 0) { row[j] = bestC; fromK?.get(k)?.set(j, k - r); fromJ?.get(k)?.set(j, bestI) }
                }
            }
        }
        // The last boundary (where the reading ends, before the credits): within the final minutes; a real break there
        // counts like any other (the file's own end has none)
        var endJ = -1
        var endC = Double.POSITIVE_INFINITY
        for (j in 0 until m) {
            if (cost[n][j] == Double.POSITIVE_INFINITY || totalMs - times[j] > MAX_EDGE_MS) continue
            val c = cost[n][j] + EDGE_WEIGHT * (totalMs - times[j]) / MAX_EDGE_MS
            if (c < endC) { endC = c; endJ = j }
        }
        if (endJ < 0) return null
        if (fromK == null || fromJ == null) return Run(endC, msPerWord, null, null, null)
        // Walk back, filling in the boundaries the silence map didn't show by word share
        val starts = LongArray(n + 1)
        val onPause = BooleanArray(n + 1)
        val read = BooleanArray(n)
        var k = n
        var j = endJ
        starts[n] = times[j]; onPause[n] = true
        while (k > 0) {
            val pk = fromK[k][j]
            val pj = fromJ[k][j]
            if (pk < 0 || pj < 0) return null
            if (pj == j && pk == k - 1 && sections[k - 1].optional) {
                read[k - 1] = false
            } else {
                for (t in pk until k) read[t] = true
                val total = (pk until k).sumOf { words[it] }
                var acc = 0.0
                for (t in pk + 1 until k) {
                    acc += words[t - 1]
                    starts[t] = times[pj] + ((times[j] - times[pj]) * acc / total).toLong()
                    onPause[t] = false
                }
            }
            k = pk; j = pj
            starts[k] = times[j]; onPause[k] = true
        }
        // Firm only on a clear chapter break: an ordinary long pause, or the file's own start or end, is a rough guess
        for (b in 0..n) if (onPause[b]) {
            val pause = points.firstOrNull { it.ms == starts[b] }?.pauseMs ?: 0
            if (pause < SingleFileChapters.CLEAR_BREAK_MS) onPause[b] = false
        }
        return Run(endC, msPerWord, read, starts, onPause)
    }

    /** How many times off a chapter's length may be at most from words × pace (narrators vary ~20% per chapter). */
    private const val MIN_RATIO = 0.6
    private const val MAX_RATIO = 1.6
    /** A chapter 18% longer or shorter than expected costs as much as one ordinary pause instead of a long one. */
    private const val SPREAD = 0.18
    /** A long pause is worth this much per e-fold of length above [BASE_PAUSE_MS] (chapter breaks are the long ones). */
    private const val PAUSE_WEIGHT = 1.5
    private const val BASE_PAUSE_MS = 1_200.0
    /** Up to this many breaks in a row may be missing from the silence map (a quiet that wasn't quiet enough to show). */
    private const val MAX_UNSEEN = 3
    /** Each break the silence map didn't show costs this (so a stretch is split at real pauses when there are some). */
    private const val UNSEEN_COST = 3.0
    /** Leaving a section unread costs this (so a section that fits is read rather than skipped). */
    private const val SKIP_COST = 0.5
    /** Before the first chapter / after the last: at most this much (an intro, a preface read aloud, credits). */
    const val MAX_EDGE_MS = 10 * 60_000L
    private const val EDGE_WEIGHT = 1.0
    /** The paces tried: 0.25–0.60 s per word (narrators read ~100–240 words a minute). */
    private const val MIN_MS_PER_WORD = 250.0
    private const val MAX_MS_PER_WORD = 600.0
    private const val COARSE_STEP = 0.04
    private const val FINE_STEP = 0.01

}
