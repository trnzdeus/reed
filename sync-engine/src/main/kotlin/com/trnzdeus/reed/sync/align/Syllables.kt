package com.trnzdeus.reed.sync.align

/**
 * How long a sentence should take to say, in "units": its syllables, plus a little for each comma, semicolon, colon or
 * dash (narrators pause briefly there). The aligner turns units into seconds with the chapter's own pace.
 */
object Syllables {
    /** Extra units per , ; : — – (a short breath). */
    const val PUNCTUATION_UNITS = 0.6

    private val WORD = Regex("[\\p{L}\\p{N}']+")
    private val VOWEL_GROUP = Regex("[aeiouyàáâäæèéêëìíîïòóôöœùúûüÿ]+")

    fun units(text: String): Double {
        val syllables = WORD.findAll(text.lowercase()).sumOf { match -> syllablesIn(match.value) }
        val punctuation = text.count { it in ",;:—–" }
        return (syllables + PUNCTUATION_UNITS * punctuation).coerceAtLeast(1.0)
    }

    /** Vowel groups ("reading" = ea, i → 2); at least 1 per word; numbers about 1 per digit ("1990" is long to say). */
    internal fun syllablesIn(word: String): Int {
        val digits = word.count(Char::isDigit)
        if (digits > 0) return digits.coerceAtLeast(1)
        return VOWEL_GROUP.findAll(word).count().coerceAtLeast(1)
    }
}
