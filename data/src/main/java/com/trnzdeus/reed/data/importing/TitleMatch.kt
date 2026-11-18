package com.trnzdeus.reed.data.importing

import java.text.Normalizer

/**
 * Step 43: do two titles clearly name different books? Used by the "join the other half" confirm panel, which then
 * says what the files' tags call themselves. It only ever adds a note: joining is never blocked.
 */
object TitleMatch {

    /** Words that don't tell books apart. */
    private val IGNORED = setOf("the", "a", "an", "unabridged")

    /**
     * True when [a] and [b] share no meaningful word (ignoring case, accents, punctuation, "the / a / an" and
     * "unabridged"; single letters don't count, numbers do). False when either has no meaningful word (can't tell).
     */
    fun clearlyDifferent(a: String, b: String): Boolean {
        val wordsA = words(a)
        val wordsB = words(b)
        if (wordsA.isEmpty() || wordsB.isEmpty()) return false
        return wordsA.none { it in wordsB }
    }

    /** The meaningful words of [title], lower-cased and without accents. */
    fun words(title: String): Set<String> =
        Normalizer.normalize(title, Normalizer.Form.NFD).replace(MARKS, "").lowercase()
            .split(NOT_A_WORD)
            .filter { it.isNotEmpty() && it !in IGNORED && (it.length >= 2 || it.all(Char::isDigit)) }
            .toSet()

    private val MARKS = Regex("\\p{M}+")
    private val NOT_A_WORD = Regex("[^\\p{L}\\p{N}]+")
}
