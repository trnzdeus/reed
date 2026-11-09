package com.trnzdeus.reed.sync.timing

import com.trnzdeus.reed.sync.align.Syllables

/**
 * Where the voice is INSIDE one sentence, estimated: each character gets a share of the sentence's time, weighted by
 * how long it takes to say (the prototype's weights). Used by the "eye flow" highlight until true word timings
 * (Milestone 8) replace it; the look doesn't change when they do.
 *
 * Weights: a letter = its word's syllables ÷ the word's letters (so a word costs its syllables), a space 0.15,
 * , ; : — – 1.1 (a short breath), anything else 0.2.
 *
 * @param cumulative weight said by the END of each character (never decreasing)
 */
class SweepTiming private constructor(private val cumulative: FloatArray) {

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
        if (spanMs <= 0) return length.toFloat()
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

    companion object {
        const val SPACE = 0.15f
        const val BREATH = 1.1f
        const val OTHER = 0.2f

        /** The pause after a sentence, in the same units (the prototype's 0.38 s sentence gap at its 4.4 units/s). */
        const val END_PAUSE = 1.6f

        private const val BREATHS = ",;:—–"

        fun of(text: String): SweepTiming {
            val cumulative = FloatArray(text.length)
            var acc = 0f
            var i = 0
            while (i < text.length) {
                if (text[i].isLetterOrDigit() || text[i] == '\'' || text[i] == '’') {
                    // One word: its syllables spread over its letters
                    var end = i
                    while (end < text.length && (text[end].isLetterOrDigit() || text[end] == '\'' || text[end] == '’')) end++
                    val word = text.substring(i, end)
                    val perLetter = Syllables.syllablesIn(word.lowercase()).toFloat() / word.length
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
            return SweepTiming(cumulative)
        }
    }
}
