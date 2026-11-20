package com.trnzdeus.reed.sync.landmarks

import java.text.Normalizer

/**
 * Words as the landmark matcher compares them (Step 45; the same rules as Experiment 2's harness,
 * tools/experiment-2/books.py): lower case, no accents or punctuation, apostrophes dropped, hyphenated words split, and
 * numbers (including chapter numerals) spelled out, because a narrator says "twenty-one" where the text has "21".
 */
object SpokenWords {
    /** One word of the text: where it starts in its sentence ([char]) and how it is compared ([word]). */
    data class TextWord(val char: Int, val word: String)

    private val token = Regex("[\\p{L}\\p{N}'’]+(?:[-‐‑][\\p{L}\\p{N}'’]+)*")
    private val part = Regex("[^-‐‑]+")
    private val marks = Regex("\\p{M}+")
    private val notWord = Regex("[^a-z0-9]")

    /** A word as compared: "Kaladin’s" → "kaladins", "Café" → "cafe". Empty if nothing is left. */
    fun norm(word: String): String {
        val plain = marks.replace(Normalizer.normalize(word, Normalizer.Form.NFKD), "").lowercase()
        return notWord.replace(plain.replace("’", "").replace("'", ""), "")
    }

    /** A sentence's spoken words, each at the character where it starts (a number's words all at the number). */
    fun of(text: String): List<TextWord> {
        val out = ArrayList<TextWord>()
        for (m in token.findAll(text)) {
            for (p in part.findAll(m.value)) {
                val n = norm(p.value)
                if (n.isEmpty()) continue
                val at = m.range.first + p.range.first
                if (n.all(Char::isDigit) && n.length <= 4) numberWords(n.toInt()).forEach { out += TextWord(at, it) }
                else out += TextWord(at, n)
            }
        }
        return out
    }

    /** Recognised text → its words as compared. */
    fun heard(text: String): List<String> = of(text).map { it.word }

    private val ones = ("zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen " +
        "sixteen seventeen eighteen nineteen").split(" ")
    private val tens = "_ _ twenty thirty forty fifty sixty seventy eighty ninety".split(" ")

    fun numberWords(n: Int): List<String> = when {
        n < 20 -> listOf(ones[n])
        n < 100 -> listOf(tens[n / 10]) + if (n % 10 != 0) listOf(ones[n % 10]) else emptyList()
        n < 1000 -> listOf(ones[n / 100], "hundred") + if (n % 100 != 0) numberWords(n % 100) else emptyList()
        else -> numberWords(n / 1000) + "thousand" + if (n % 1000 != 0) numberWords(n % 1000) else emptyList()
    }
}
