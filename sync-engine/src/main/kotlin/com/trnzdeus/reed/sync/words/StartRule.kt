package com.trnzdeus.reed.sync.words

import kotlin.math.abs

/**
 * Step 47 (docs/results-starts.md): moves a sentence's start to its first word's time when the word pass is sure of it,
 * otherwise keeps the sync map's start. Pure maths; chapter ms throughout.
 *
 * A start is moved only when ALL of these hold:
 * 1. good score: the first word's confidence is at least [Settings.minConfidence];
 * 2. words in order: the sentence's first words (up to 3) all have times, going forward, each gap under 1.5 s;
 * 3. neighbours agree: the new start comes after the previous sentence's last timed word and its (new) start, and before
 *    this sentence's second word, its first clause start and the next sentence's first timed word;
 * 4. the shift is at most [Settings.maxShiftMs] (and at least [Settings.minShiftMs]).
 * Never moved: a sentence the listener corrected ("Narrator is here") or next to one, and a sentence a kept landmark
 * anchors ([Input.fixed]): the user's corrections win and landmarks stay anchors.
 */
object StartRule {
    /** Raise when the rule changes results: chapters corrected with an older one are redone. */
    const val VERSION = 1

    data class Settings(
        // chosen on Dawnshard's tuning set only (docs/results-starts.md): no confidence threshold (every threshold tried
        // cost more good moves than it saved), a 5 s maximum shift, snapped to the voice onset
        val minConfidence: Float = Float.NEGATIVE_INFINITY,
        val maxShiftMs: Long = 5_000,
        val minShiftMs: Long = 0,
        /** Use the voice onset after a pause (the landmark snap) instead of the model's raw time, when there is one. */
        val snap: Boolean = true,
        val wordsInOrder: Int = 3,
        val maxGapMs: Long = 1_500,
    )

    class Input(
        /** The sync map's starts, in reading order (chapter ms). */
        val starts: List<Long>,
        /** Each sentence's spoken words' characters in order (to find its first words). */
        val wordChars: List<List<Int>>,
        /** The word pass's times (any order; chapter ms). */
        val words: List<WordTime>,
        /** Each sentence's first clause start inside it (chapter ms), or null. */
        val firstClauseMs: List<Long?> = List(starts.size) { null },
        /** Sentences that must keep their start (user corrections and their neighbours, landmark anchors). */
        val fixed: Set<Int> = emptySet(),
    )

    enum class Why { MOVED, NO_WORD, LOW_SCORE, OUT_OF_ORDER, NEIGHBOURS, TOO_FAR, TOO_CLOSE, FIXED }

    class Result(val starts: List<Long>, val why: List<Why>) {
        val moved: Int get() = why.count { it == Why.MOVED }
    }

    fun apply(input: Input, settings: Settings = Settings()): Result {
        val n = input.starts.size
        val bySentence = input.words.groupBy { it.sentenceIndex }.mapValues { (_, ws) -> ws.associateBy { it.char } }
        val firstTimed = LongArray(n) { -1 }
        val lastTimed = LongArray(n) { -1 }
        for ((k, ws) in bySentence) if (k in 0 until n) {
            val times = input.wordChars[k].mapNotNull { ws[it]?.startMs }
            if (times.isNotEmpty()) { firstTimed[k] = times.first(); lastTimed[k] = times.last() }
        }
        val out = input.starts.toMutableList()
        val why = MutableList(n) { Why.NO_WORD }
        for (k in 0 until n) {
            val start = input.starts[k]
            if (k in input.fixed) { why[k] = Why.FIXED; continue }
            val ws = bySentence[k] ?: run { why[k] = Why.NO_WORD; null } ?: continue
            val chars = input.wordChars[k]
            val first = chars.firstOrNull()?.let { ws[it] }
            if (first == null) { why[k] = Why.NO_WORD; continue }
            if ((first.confidence ?: Float.NEGATIVE_INFINITY) < settings.minConfidence) { why[k] = Why.LOW_SCORE; continue }
            // the first words, in order with plausible gaps
            val lead = chars.take(settings.wordsInOrder).map { ws[it]?.startMs }
            if (lead.any { it == null } || lead.zipWithNext().any { (a, b) -> b!! <= a!! || b - a > settings.maxGapMs }) {
                why[k] = Why.OUT_OF_ORDER; continue
            }
            val at = if (settings.snap) first.onsetMs ?: first.startMs else first.startMs
            val shift = abs(at - start)
            if (shift > settings.maxShiftMs) { why[k] = Why.TOO_FAR; continue }
            if (shift < settings.minShiftMs) { why[k] = Why.TOO_CLOSE; continue }
            // neighbours: never past the words around it, its own second word or clause, or the sentence before's start
            val second = chars.getOrNull(1)?.let { ws[it]?.startMs }
            val after = listOfNotNull(
                (k - 1 downTo 0).firstOrNull { lastTimed[it] >= 0 }?.let { lastTimed[it] },
                out.getOrNull(k - 1),
            ).maxOrNull()
            val before = listOfNotNull(
                second,
                input.firstClauseMs[k],
                (k + 1 until n).firstOrNull { firstTimed[it] >= 0 }?.let { firstTimed[it] },
                // the next sentence's own start when it can't move (fixed, or no time for its first word)
                input.starts.getOrNull(k + 1)?.takeIf { k + 1 in input.fixed || firstTimed[k + 1] < 0 },
            ).minOrNull()
            if ((after != null && at <= after) || (before != null && at >= before)) { why[k] = Why.NEIGHBOURS; continue }
            out[k] = at
            why[k] = Why.MOVED
        }
        return Result(out, why)
    }
}
