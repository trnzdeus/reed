package com.trnzdeus.reed.sync.align

import kotlin.math.abs
import kotlin.math.ln

/**
 * One sentence to place in the audio.
 * @param id whatever identifies it for the caller (the app uses the EPUB's SentenceId)
 * @param endsParagraph narrators pause longer at the end of a paragraph
 * @param units how long it takes to say, if already known (else counted from [text]; tuning runs pass numbers only)
 */
data class SentenceToAlign<K>(val id: K, val text: String, val endsParagraph: Boolean, val units: Double? = null)

/** The aligner's weights. The defaults are the tuned ones (see [PauseRhythmAligner.ENGINE_VERSION]); tuning runs try others. */
data class AlignerSettings(
    // Tuned 2026-11-06 on 352 measured starts in 6 Dawnshard chapters (v3's were 4.0 / 0.6 / 0.6 / 1.5): 85.5% → 92%
    // within 0.5 s. Chosen from the middle of a broad group of equally good settings, not the single best, so it isn't
    // fitted to those exact sentences.
    /** How much a sentence's length may differ from its expected length */
    val lengthWeight: Double = 3.5,
    /** A pause LONGER than expected at a sentence's end (narrators often pause long: cheap) */
    val pauseWeight: Double = 0.3,
    /** A pause SHORTER than expected: a short gap is usually between two words or at a comma, a poor sentence end */
    val shortPauseWeight: Double = 2.0,
    /** Per extra sentence said in one breath */
    val mergeCost: Double = 2.5,
    /** The pause expected after a sentence / a paragraph (frames of 10 ms) */
    val sentencePauseFrames: Double = 35.0,
    val paragraphPauseFrames: Double = 90.0,
)

/** Where a sentence starts, in ms from the start of the chapter's audio (audio time, not clock time). */
data class AlignedSentence<K>(val id: K, val startMs: Long)

/**
 * Places every sentence of one chapter in its audio by the rhythm of the pauses (CLAUDE.md, "Step 3", proven in
 * Experiment 1). No speech recognition: it only uses where the narrator is quiet and how long each sentence should take.
 *
 * The idea: sentences usually start right after a pause, and a sentence with more syllables takes longer to say.
 * So we look for the way of handing out the pauses to the sentences that fits best, using dynamic programming:
 * for each sentence in turn, and for each pause it could start after, remember only the cheapest way to get there.
 * Every later decision builds on those remembered answers instead of trying all combinations again.
 */
object PauseRhythmAligner {

    /**
     * Raise this whenever the aligner changes in a way that changes its results. Saved with every synced chapter, so the app
     * knows which chapters were synced by an older version and redoes them automatically.
     */
    // 2: start window per chapter; bare-number headings read as "Chapter N"
    // 3: no "text-less audio" before the first sentence (that's the start window's job; skipping got around it)
    // 4: a pause shorter than expected weighs more than a longer one, tuned on Dawnshard's measured sentence starts
    //    (ear check: the wrong starts sat on 40–60 ms gaps inside sentences, next to a real pause)
    const val ENGINE_VERSION = 4

    // ---- fixed settings (the tuned weights are in [AlignerSettings]) ----
    private const val PARAGRAPH_PAUSE_FRAMES = 90.0 // 0.9 s: what the first sentence's pause is judged against
    private const val MAX_MERGED = 3
    private const val START_PAUSE_WEIGHT = 3.0 // after an intro there's a clear pause
    /** By default the first sentence may start anywhere in the first 60 s (a narrator's intro at the start of a book). */
    const val DEFAULT_FIRST_START_WINDOW_MS = 60_000L
    private const val BEAM = 25.0
    private const val LOOK_AHEAD = 12
    private const val MERGE_LOOK_AHEAD = 20
    /**
     * Audio with no text (music, an aside). Tuned on 20 made-up chapters: 1.0 beat 2, 3 and 5 (a dearer skip made the
     * aligner stretch sentences over a music break instead).
     */
    private const val GAP_COST = 1.0

    private const val START = 0
    private const val NORMAL = 1
    private const val MERGE = 2
    private const val SKIP = 3

    /** One remembered answer: the cheapest way found so far to have a sentence start at a candidate. */
    private class Node(val cost: Double, val kind: Int, val fromSentence: Int, val fromCandidate: Int)

    /**
     * @param firstStartWindowMs how far after the first sound the first sentence may start. 60 s allows for an intro; for a
     *   chapter found from exact markers the text starts at once, so the app passes a few seconds.
     */
    fun <K> align(
        loudnessDb: FloatArray,
        sentences: List<SentenceToAlign<K>>,
        firstStartWindowMs: Long = DEFAULT_FIRST_START_WINDOW_MS,
        settings: AlignerSettings = AlignerSettings(),
    ): List<AlignedSentence<K>> {
        val window = (firstStartWindowMs / FRAME_MS).toInt()
        if (sentences.isEmpty()) return emptyList()
        val map = Pauses.detect(loudnessDb)
        val units = DoubleArray(sentences.size) { sentences[it].units ?: Syllables.units(sentences[it].text) }
        val wanted = DoubleArray(sentences.size) {
            if (sentences[it].endsParagraph) settings.paragraphPauseFrames else settings.sentencePauseFrames
        }
        fun expectedAt(framesPerUnit: Double) = DoubleArray(units.size) { units[it] * framesPerUnit }

        // Pass 1 with the pace of the whole chapter; pass 2 with the pace measured from where the text really starts
        // (a narrator's intro or a music break would otherwise make every sentence seem a bit longer than it is)
        val first = search(settings, map, expectedAt(framesPerUnit(map, units, map.firstSpeech)), wanted, window)
        val starts = first?.let { search(settings, map, expectedAt(framesPerUnit(map, units, it.first())), wanted, window) ?: it }
            ?: expectedAt(framesPerUnit(map, units, map.firstSpeech)).let { spreadEvenly(map, it) }
        return sentences.mapIndexed { i, s -> AlignedSentence(s.id, starts[i] * FRAME_MS) }
    }

    /**
     * The narrator's pace: speaking time ÷ units. Speaking time = from [fromFrame] (the first sentence) to the last sound,
     * minus the (n − 1) longest pauses there (the gaps between sentences; shorter ones, at commas, count as speaking).
     */
    private fun framesPerUnit(map: PauseMap, units: DoubleArray, fromFrame: Int): Double {
        val span = (map.lastSpeechEnd - fromFrame).coerceAtLeast(1)
        val gaps = map.pauses.filter { it.start >= fromFrame }.map { it.frames }.sortedDescending().take(units.size - 1).sum()
        val speaking = (span - gaps).coerceAtLeast(span / 4)
        return speaking / units.sum()
    }

    // ---- costs ----

    private fun lengthCost(settings: AlignerSettings, actual: Double, expected: Double): Double {
        val r = ln(actual.coerceAtLeast(1.0) / expected.coerceAtLeast(1.0))
        return settings.lengthWeight * r * r
    }

    /** How well a pause fits a sentence's end. Shorter than expected and longer than expected weigh differently. */
    private fun pauseCost(settings: AlignerSettings, pauseFrames: Int, wantedFrames: Double): Double {
        val r = ln(pauseFrames.coerceAtLeast(1) / wantedFrames)
        return if (r < 0) settings.shortPauseWeight * -r else settings.pauseWeight * r
    }

    /** Audio with no text costs the same whatever its length (a long music break is no less likely than a short one). */
    private fun gapCost(@Suppress("UNUSED_PARAMETER") frames: Int): Double = GAP_COST

    // ---- the search ----

    /** The best start frame for every sentence, or null if no path fits at all. */
    private fun search(settings: AlignerSettings, map: PauseMap, expected: DoubleArray, wanted: DoubleArray, firstStartWindow: Int): IntArray? {
        val c = map.candidates
        val n = expected.size
        val m = c.size
        if (m == 0) return null
        val t = IntArray(m) { c[it].frame }
        val p = IntArray(m) { c[it].pauseFrames }
        /** Where the speaking before candidate j stops (= where its pause begins). */
        fun speechEnd(j: Int) = t[j] - p[j]

        val layers = arrayOfNulls<HashMap<Int, Node>>(n)
        fun offer(i: Int, j: Int, node: Node) {
            val layer = layers[i] ?: HashMap<Int, Node>().also { layers[i] = it }
            val old = layer[j]
            if (old == null || node.cost < old.cost) layer[j] = node
        }

        // The first sentence: any candidate in the start window (before it: a narrator's intro, credits…). Like every sentence,
        // it's judged by the pause in front of it, which after an intro is a long, paragraph-like one.
        for (j in 0 until m) {
            if (t[j] - t[0] > firstStartWindow) break
            // After an intro there's normally a clear pause: starting after a short one costs more
            val cost = if (j == 0) 0.0 else START_PAUSE_WEIGHT * maxOf(0.0, ln(PARAGRAPH_PAUSE_FRAMES / p[j].coerceAtLeast(1)))
            offer(0, j, Node(cost, START, -1, -1))
        }

        for (i in 0 until n) {
            val layer = layers[i] ?: return null
            // Audio with no text before sentence i: move its start later (cheapest first, so chains add up correctly).
            // Not before the first sentence: how much audio may come before it is the start window's decision.
            if (i > 0) for (k in layer.keys.sorted()) {
                val from = layer[k] ?: continue
                for (j in k + 1..minOf(m - 1, k + LOOK_AHEAD)) {
                    offer(i, j, Node(from.cost + gapCost(speechEnd(j) - t[k]), SKIP, i, k))
                }
            }
            // Keep only the promising answers (the "beam")
            val best = layer.values.minOf { it.cost }
            layer.entries.removeAll { it.value.cost > best + BEAM }
            if (i == n - 1) break

            for ((k, from) in layer) {
                // Normal: sentence i runs from candidate k until the pause before candidate j, where sentence i+1 starts
                for (j in k + 1..minOf(m - 1, k + LOOK_AHEAD)) {
                    val cost = lengthCost(settings, (speechEnd(j) - t[k]).toDouble(), expected[i]) + pauseCost(settings, p[j], wanted[i])
                    offer(i + 1, j, Node(from.cost + cost, NORMAL, i, k))
                }
                // Merge: sentences i … i+g−1 said in one breath (g = 2 or 3), then sentence i+g starts at j
                for (g in 2..MAX_MERGED) {
                    if (i + g >= n) break
                    val together = (i until i + g).sumOf { expected[it] }
                    for (j in k + 1..minOf(m - 1, k + MERGE_LOOK_AHEAD)) {
                        val cost = lengthCost(settings, (speechEnd(j) - t[k]).toDouble(), together) +
                            pauseCost(settings, p[j], wanted[i + g - 1]) + settings.mergeCost * (g - 1)
                        offer(i + g, j, Node(from.cost + cost, MERGE, i, k))
                    }
                }
            }
        }

        // The end: the last sentence (or the last 2–3, in one breath) runs until the final sound, or until an earlier pause
        // with text-less audio after it (an outro, music)
        var bestEnd: Triple<Double, Int, Int>? = null // cost, sentence, candidate
        var bestEndFrame = 0
        fun tryEnd(i: Int, k: Int, from: Node) {
            val exp = (i until n).sumOf { expected[it] }
            val merged = n - i > 1
            val ends = buildList {
                add(map.lastSpeechEnd)
                for (j in k + 1..minOf(m - 1, k + LOOK_AHEAD)) add(speechEnd(j))
            }
            for (end in ends) {
                if (end <= t[k]) continue
                var cost = from.cost + lengthCost(settings, (end - t[k]).toDouble(), exp) + settings.mergeCost * (n - i - 1)
                if (end != map.lastSpeechEnd) cost += gapCost(map.lastSpeechEnd - end)
                if (bestEnd == null || cost < bestEnd!!.first) {
                    bestEnd = Triple(cost, i, k); bestEndFrame = end
                }
            }
        }
        for (i in maxOf(0, n - MAX_MERGED) until n) layers[i]?.forEach { (k, node) -> tryEnd(i, k, node) }
        val (_, endSentence, endCandidate) = bestEnd ?: return null

        // Walk back along the remembered answers to read off every sentence's start
        val starts = IntArray(n) { -1 }
        spreadInside(starts, endSentence, n, t[endCandidate], bestEndFrame, expected)
        var i = endSentence
        var j = endCandidate
        while (i >= 0) {
            if (starts[i] < 0) starts[i] = t[j]
            val node = layers[i]?.get(j) ?: break
            when (node.kind) {
                START -> break
                SKIP -> j = node.fromCandidate // same sentence; its start stays the later one
                NORMAL -> { i = node.fromSentence; j = node.fromCandidate }
                MERGE -> {
                    val from = node.fromSentence
                    spreadInside(starts, from, i, t[node.fromCandidate], speechEnd(j), expected)
                    i = from
                    j = node.fromCandidate
                }
            }
        }
        return if (starts.all { it >= 0 }) starts else null
    }

    /**
     * Sentences [from] … [until]−1 said in one breath from [blockStart] to [blockEnd]: the block is divided by their
     * expected lengths to estimate where each one after the first starts.
     */
    private fun spreadInside(starts: IntArray, from: Int, until: Int, blockStart: Int, blockEnd: Int, expected: DoubleArray) {
        val total = (from until until).sumOf { expected[it] }
        var acc = 0.0
        for (s in from until until) {
            if (s > from) starts[s] = blockStart + ((blockEnd - blockStart) * acc / total).toInt()
            acc += expected[s]
        }
    }

    /** Fallback when no path fits (very unusual audio): spread the sentences by their expected lengths. */
    private fun spreadEvenly(map: PauseMap, expected: DoubleArray): IntArray {
        val span = (map.lastSpeechEnd - map.firstSpeech).coerceAtLeast(1)
        val total = expected.sum()
        var acc = 0.0
        return IntArray(expected.size) { i -> (map.firstSpeech + span * acc / total).toInt().also { acc += expected[i] } }
    }
}
