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

    /**
     * The other way round from [position]: when (ms after the sentence's start) the voice reaches the START of character
     * [index], with the same weights and the same pause at the end. Used to play one word (the word card's Narrator).
     */
    fun startMsOf(index: Int, spanMs: Long): Long = msAt(if (index <= 0 || cumulative.isEmpty()) 0f else cumulative[(index - 1).coerceAtMost(cumulative.size - 1)], spanMs)

    /** When the voice has finished the characters before [endExclusive] (ms after the sentence's start). */
    fun endMsOf(endExclusive: Int, spanMs: Long): Long = msAt(if (endExclusive <= 0 || cumulative.isEmpty()) 0f else cumulative[(endExclusive - 1).coerceAtMost(cumulative.size - 1)], spanMs)

    private fun msAt(said: Float, spanMs: Long): Long = if (spanMs <= 0) 0 else (said / (total + END_PAUSE) * spanMs).toLong()

    companion object {
        const val SPACE = 0.15f
        const val BREATH = 1.1f
        const val OTHER = 0.2f

        /** The pause after a sentence, in the same units (the prototype's 0.38 s sentence gap at its 4.4 units/s). */
        const val END_PAUSE = 1.6f

        private const val BREATHS = ",;:—–"

        /** @param length how long each word takes to say; null = its syllables (as before Step 40) */
        fun of(text: String, length: SpokenLength? = null): SweepTiming {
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
            return SweepTiming(cumulative)
        }
    }
}
