package com.trnzdeus.reed.sync.timing

import com.trnzdeus.reed.sync.align.SpokenLength
import com.trnzdeus.reed.sync.align.Syllables

/**
 * Where the voice is INSIDE one sentence, estimated: each character gets a share of the sentence's time, weighted by
 * how long it takes to say (the prototype's weights). Used by the "eye flow" highlight until true word timings
 * (Milestone 8) replace it; the look doesn't change when they do.
 *
 * Weights: a letter = its word's length ÷ the word's letters (so a word costs its length: its syllables, or since
 * Step 40 its sounds when [SpokenLength] knows its phonemes), a space 0.15, , ; : — – 1.1 (a short breath), anything
 * else 0.2.
 *
 * @param cumulative weight said by the END of each character (never decreasing)
 */
class SweepTiming private constructor(
    private val cumulative: FloatArray,
    /**
     * Step 40c: measured times inside the sentence, (character, ms after the sentence's start), e.g. where each clause
     * after a semicolon starts. Between two of them the sweep is spread by the weights as usual (each stretch keeping its
     * own [END_PAUSE] share before the pause that ends it); without any, the whole sentence is one stretch (as before).
     */
    private val anchorChars: IntArray = IntArray(0),
    private val anchorMs: LongArray = LongArray(0),
    /**
     * Step 46: the sentence's word times ([Word]s, from forced alignment) turned into exact points (character, ms after the
     * sentence's start). When there are any, they replace the estimate: the sweep crosses a word's letters from its
     * start to its end, waits there through a pause, and words without a time are spread by the weights between their
     * timed neighbours. Empty = the estimate above, exactly as before.
     */
    private val wordKnots: List<Pair<Int, Long>> = emptyList(),
) {

    /**
     * Step 46: one word's measured time inside its sentence: it starts at character [char], at [startMs] after the
     * sentence's start; its voice ends at [endMs] when a pause follows (null: the speech runs on).
     */
    data class Word(val char: Int, val startMs: Long, val endMs: Long? = null)

    /** Number of characters in the sentence. */
    val length: Int get() = cumulative.size

    /** The whole sentence's weight (without the pause after it). */
    val total: Float get() = if (cumulative.isEmpty()) 0f else cumulative.last()

    /**
     * How far through the sentence the voice is, as a character position (2.5 = halfway through the third character):
     * 0 at the start, [length] once it's all said.
     *
     * @param elapsedMs time since this sentence started (audio time)
     * @param spanMs time from this sentence's start to the next one's; the pause at the end ([END_PAUSE] units) is
     *   kept out of it, so the sweep finishes a little before the next sentence starts
     */
    fun position(elapsedMs: Long, spanMs: Long): Float {
        if (cumulative.isEmpty()) return 0f
        if (wordKnots.isNotEmpty()) return wordPosition(elapsedMs)
        if (spanMs <= 0) return length.toFloat()
        if (anchorChars.isNotEmpty()) {
            // Which stretch the moment falls in, then the usual spread inside it
            val (from, to) = stretchAtTime(elapsedMs, spanMs)
            return positionIn(elapsedMs - from.second, to.second - from.second, from.first, to.first)
        }
        val total = total
        val said = elapsedMs.toFloat() / spanMs * (total + END_PAUSE)
        if (said <= 0f) return 0f
        if (said >= total) return length.toFloat()
        // The first character whose end is past [said] (binary search), then how far into it
        var lo = 0
        var hi = cumulative.size - 1
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (cumulative[mid] < said) lo = mid + 1 else hi = mid
        }
        val before = if (lo == 0) 0f else cumulative[lo - 1]
        val width = cumulative[lo] - before
        val into = if (width > 0f) (said - before) / width else 1f
        return lo + into
    }

    /**
     * The other way round from [position]: when (ms after the sentence's start) the voice reaches the START of character
     * [index], with the same weights and the same pause at the end. Used to play one word (the word card's Narrator).
     */
    fun startMsOf(index: Int, spanMs: Long): Long =
        if (wordKnots.isNotEmpty()) wordMsAt(index, startOfNext = true)
        else msAt(if (index <= 0 || cumulative.isEmpty()) 0f else cumulative[(index - 1).coerceAtMost(cumulative.size - 1)], spanMs, startOfNext = true)

    /** When the voice has finished the characters before [endExclusive] (ms after the sentence's start). */
    fun endMsOf(endExclusive: Int, spanMs: Long): Long =
        if (wordKnots.isNotEmpty()) wordMsAt(endExclusive, startOfNext = false)
        else msAt(if (endExclusive <= 0 || cumulative.isEmpty()) 0f else cumulative[(endExclusive - 1).coerceAtMost(cumulative.size - 1)], spanMs)

    /** True when this sentence has word times (Step 46). */
    val hasWords: Boolean get() = wordKnots.isNotEmpty()

    /** Step 46: the position at [elapsedMs] from the word points; before the first point at 0, after the last at its place. */
    private fun wordPosition(elapsedMs: Long): Float {
        val k = wordKnots
        if (elapsedMs <= k.first().second) return k.first().first.toFloat()
        for (j in 0 until k.size - 1) {
            val (c0, t0) = k[j]
            val (c1, t1) = k[j + 1]
            if (elapsedMs >= t1) continue
            if (t1 <= t0 || c1 <= c0) return c0.toFloat()
            return charAtWeight(weightBefore(c0) + (elapsedMs - t0).toFloat() / (t1 - t0) * (weightBefore(c1) - weightBefore(c0)), c0, c1)
        }
        return k.last().first.toFloat()
    }

    /** Step 46: when the sweep reaches character [index] (the first moment, or with [startOfNext] the last of a wait there). */
    private fun wordMsAt(index: Int, startOfNext: Boolean): Long {
        val k = wordKnots
        val target = index.coerceIn(0, length)
        if (target <= k.first().first) return k.first().second
        for (j in 0 until k.size - 1) {
            val (c0, t0) = k[j]
            val (c1, t1) = k[j + 1]
            if (target > c1 || (target == c1 && startOfNext && j + 1 < k.size - 1 && k[j + 2].first == c1)) continue
            if (c1 <= c0) return t1
            val w0 = weightBefore(c0)
            val w1 = weightBefore(c1)
            val w = weightBefore(target)
            return t0 + if (w1 > w0) ((w - w0) / (w1 - w0) * (t1 - t0)).toLong() else 0L
        }
        return k.last().second
    }

    /** The character position whose weight said is [said], between characters [c0] and [c1]. */
    private fun charAtWeight(said: Float, c0: Int, c1: Int): Float {
        if (said <= weightBefore(c0)) return c0.toFloat()
        if (said >= weightBefore(c1)) return c1.toFloat()
        var lo = c0
        var hi = (c1 - 1).coerceAtLeast(c0)
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (cumulative[mid] < said) lo = mid + 1 else hi = mid
        }
        val before = if (lo == 0) 0f else cumulative[lo - 1]
        val width = cumulative[lo] - before
        return lo + if (width > 0f) (said - before) / width else 1f
    }

    /** @param startOfNext at a stretch's exact end, answer the next stretch's start (where a clause begins), not the end */
    private fun msAt(said: Float, spanMs: Long, startOfNext: Boolean = false): Long {
        if (spanMs <= 0) return 0
        if (anchorChars.isNotEmpty()) {
            // The stretch whose weights contain [said], then the usual spread inside it
            val knots = knots(spanMs)
            for (j in 0 until knots.size - 1) {
                val (c0, t0) = knots[j]
                val (c1, t1) = knots[j + 1]
                val w0 = weightBefore(c0); val w1 = weightBefore(c1)
                if (said < w1 || (said == w1 && !startOfNext) || j == knots.size - 2) {
                    val into = (said - w0).coerceAtLeast(0f)
                    return t0 + (into / ((w1 - w0) + END_PAUSE) * (t1 - t0)).toLong()
                }
            }
        }
        return (said / (total + END_PAUSE) * spanMs).toLong()
    }

    /** The weight said before character [index]. */
    private fun weightBefore(index: Int): Float = if (index <= 0) 0f else cumulative[(index - 1).coerceAtMost(cumulative.size - 1)]

    /** The stretches' ends: (character, ms), from (0, 0) through the anchors to (length, span). */
    private fun knots(spanMs: Long): List<Pair<Int, Long>> = buildList {
        add(0 to 0L)
        for (k in anchorChars.indices) {
            if (anchorMs[k] > last().second && anchorMs[k] < spanMs && anchorChars[k] > last().first && anchorChars[k] < length) add(anchorChars[k] to anchorMs[k])
        }
        add(length to spanMs)
    }

    private fun stretchAtTime(elapsedMs: Long, spanMs: Long): Pair<Pair<Int, Long>, Pair<Int, Long>> {
        val knots = knots(spanMs)
        for (j in 0 until knots.size - 1) if (elapsedMs < knots[j + 1].second || j == knots.size - 2) return knots[j] to knots[j + 1]
        return knots[0] to knots[1]
    }

    /** The character position [elapsedMs] into a stretch from character [c0] to [c1] lasting [stretchMs]. */
    private fun positionIn(elapsedMs: Long, stretchMs: Long, c0: Int, c1: Int): Float {
        if (elapsedMs <= 0) return c0.toFloat()
        if (stretchMs <= 0) return c1.toFloat()
        val w0 = weightBefore(c0); val w1 = weightBefore(c1)
        val said = w0 + elapsedMs.toFloat() / stretchMs * ((w1 - w0) + END_PAUSE)
        if (said >= w1) return c1.toFloat()
        var lo = c0
        var hi = (c1 - 1).coerceAtLeast(c0)
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (cumulative[mid] < said) lo = mid + 1 else hi = mid
        }
        val before = if (lo == 0) 0f else cumulative[lo - 1]
        val width = cumulative[lo] - before
        val into = if (width > 0f) (said - before) / width else 1f
        return lo + into
    }

    companion object {
        const val SPACE = 0.15f
        const val BREATH = 1.1f
        const val OTHER = 0.2f

        /** The pause after a sentence, in the same units (the prototype's 0.38 s sentence gap at its 4.4 units/s). */
        const val END_PAUSE = 1.6f

        private const val BREATHS = ",;:—–"

        /**
         * @param length how long each word takes to say; null = its syllables (as before Step 40)
         * @param anchors measured times inside the sentence: (character, ms after the sentence's start), e.g. clause
         *   starts (Step 40c)
         */
        /** A word's letters (and apostrophes), as [of] counts them. */
        private fun isWordChar(c: Char) = c.isLetterOrDigit() || c == '\'' || c == '’'

        /**
         * @param words Step 46: the sentence's word times; empty = the estimate (as before)
         * @param spanMs with [words]: the time from this sentence's start to the next one's (where the sweep must be done)
         */
        fun of(text: String, length: SpokenLength? = null, anchors: List<Pair<Int, Long>> = emptyList(), words: List<Word> = emptyList(), spanMs: Long = 0): SweepTiming {
            val base = of(text, length, anchors)
            if (words.isEmpty() || text.isEmpty()) return base
            return SweepTiming(base.cumulative, base.anchorChars, base.anchorMs, wordKnots(text, base, words, spanMs))
        }

        /**
         * The word times as exact points: (char, start) for each word; (the end of its letters, its end, or the next timed
         * word's start when that is the very next word) so spaces and punctuation are crossed at once and a pause is waited
         * out at the word's end; after the last timed word its letters take as long as the sentence's timed words suggest.
         */
        private fun wordKnots(text: String, base: SweepTiming, words: List<Word>, spanMs: Long): List<Pair<Int, Long>> {
            val starts = ArrayList<Int>()
            var i = 0
            while (i < text.length) {
                if (isWordChar(text[i])) { starts += i; while (i < text.length && isWordChar(text[i])) i++ } else i++
            }
            fun endOfWord(c: Int): Int { var e = c; while (e < text.length && isWordChar(text[e])) e++; return maxOf(e, c + 1) }
            // usable times: on a word's first letter, in order, inside the sentence's time
            val byChar = words.filter { it.char in starts }.distinctBy { it.char }.sortedBy { it.char }
            val ok = ArrayList<Word>()
            for (w in byChar) if ((ok.isEmpty() || w.startMs > ok.last().startMs) && (spanMs <= 0 || w.startMs < spanMs)) ok += w
            if (ok.isEmpty()) return emptyList()
            val knots = ArrayList<Pair<Int, Long>>()
            fun add(c: Int, t: Long) {
                val tt = if (knots.isEmpty()) t else maxOf(t, knots.last().second)
                val cc = if (knots.isEmpty()) c else maxOf(c, knots.last().first)
                knots += cc to tt
            }
            add(0, minOf(0L, ok.first().startMs).coerceAtLeast(0L))
            // ms per unit of weight, from the timed words (for the last word's length)
            val rates = ok.zipWithNext().mapNotNull { (a, b) ->
                val w = base.weightBefore(b.char) - base.weightBefore(a.char)
                if (w > 0f && b.startMs > a.startMs) (b.startMs - a.startMs) / w else null
            }.sorted()
            val msPerUnit = rates.getOrNull(rates.size / 2) ?: if (spanMs > 0) spanMs / (base.total + END_PAUSE) else 250f
            for ((k, w) in ok.withIndex()) {
                add(w.char, w.startMs)
                val next = ok.getOrNull(k + 1)
                val end = endOfWord(w.char)
                val nextWordStart = starts.firstOrNull { it > w.char }
                when {
                    next != null && next.char == nextWordStart -> {
                        add(end, w.endMs?.coerceIn(w.startMs, next.startMs) ?: next.startMs)
                        add(end, next.startMs) // a pause: wait at the word's end until the next word starts
                    }
                    next != null -> {} // untimed words follow: spread by the weights up to the next timed word
                    else -> {
                        // the last timed word (and any untimed ones after it): their letters at the narrator's pace
                        val rest = (base.weightBefore(base.length) - base.weightBefore(w.char)) * msPerUnit
                        val guess = w.startMs + rest.toLong()
                        val until = w.endMs?.takeIf { nextWordStart == null } ?: guess
                        add(base.length, if (spanMs > 0) minOf(until, spanMs) else until)
                    }
                }
            }
            return knots
        }

        fun of(text: String, length: SpokenLength? = null, anchors: List<Pair<Int, Long>> = emptyList()): SweepTiming {
            val cumulative = FloatArray(text.length)
            var acc = 0f
            var i = 0
            while (i < text.length) {
                if (text[i].isLetterOrDigit() || text[i] == '\'' || text[i] == '’') {
                    // One word: its length spread over its letters
                    var end = i
                    while (end < text.length && (text[end].isLetterOrDigit() || text[end] == '\'' || text[end] == '’')) end++
                    val word = text.substring(i, end)
                    val units = length?.wordUnits(word) ?: Syllables.syllablesIn(word.lowercase()).toDouble()
                    val perLetter = units.toFloat() / word.length
                    for (k in i until end) {
                        acc += perLetter
                        cumulative[k] = acc
                    }
                    i = end
                } else {
                    acc += when {
                        text[i].isWhitespace() -> SPACE
                        text[i] in BREATHS -> BREATH
                        else -> OTHER
                    }
                    cumulative[i] = acc
                    i++
                }
            }
            val sorted = anchors.sortedBy { it.first }
            return SweepTiming(cumulative, IntArray(sorted.size) { sorted[it].first }, LongArray(sorted.size) { sorted[it].second })
        }
    }
}
