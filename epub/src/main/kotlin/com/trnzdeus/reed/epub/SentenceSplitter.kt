package com.trnzdeus.reed.epub

/**
 * Splits a paragraph into sentences.
 *
 * Rule of thumb: a sentence ends at . ! ? or … (also "?!", "...") plus any closing quotes/brackets, but ONLY if
 * the next word looks like the start of a new sentence (a capital letter, a digit, or an opening quote followed by one).
 *
 *   “Stop!” she said.        → 1 sentence  ("she" is lowercase, so the quote didn't end the sentence)
 *   “Run.” He ran.           → 2 sentences
 *   Mr. Smith met Dr. Jones. → 1 sentence  (known abbreviations)
 *   J. R. R. Tolkien wrote.  → 1 sentence  (initials)
 *   It cost 3.5 marks.       → 1 sentence  (no space after the dot)
 *
 * Expects tidy text (single spaces, no line breaks), which is what the chapter reader produces.
 * Returns each sentence as a range [start, end) of character positions in [text].
 */
object SentenceSplitter {

    data class Range(val start: Int, val end: Int)

    private const val TERMINATORS = ".!?…"
    private const val CLOSERS = "”’\"')]»›"
    private const val OPENERS = "“‘\"'([«‹"
    private const val DASHES = "—–"

    /** Words that are followed by a dot but almost never end a sentence (compared in lower case). */
    private val ABBREVIATIONS = setOf(
        "mr", "mrs", "ms", "mx", "dr", "prof", "st", "mt", "ft", "rev", "hon", "fr", "sr", "jr",
        "gen", "col", "capt", "cpt", "lt", "sgt", "cpl", "maj", "adm", "gov", "sen", "pres", "messrs", "mme", "mlle",
        "e.g", "i.e", "cf", "vs", "viz", "al", "approx", "ca",
    )

    /** Abbreviations that only count as such when a number follows: "No. 5", "p. 12", "Vol. 2". */
    private val NUMBER_ABBREVIATIONS = setOf("no", "nos", "vol", "vols", "ch", "chap", "fig", "figs", "p", "pp", "pt", "sec", "art", "eq")

    fun split(text: String): List<Range> {
        if (text.isBlank()) return emptyList()
        val ranges = mutableListOf<Range>()
        var sentenceStart = skipSpaces(text, 0)
        var i = sentenceStart

        while (i < text.length) {
            val c = text[i]
            val isDashBeforeQuote = c in DASHES && i + 1 < text.length && text[i + 1] in CLOSERS // “I was—” “Stop!”
            if (c !in TERMINATORS && !isDashBeforeQuote) {
                i++
                continue
            }
            // Take the whole run of end marks ("?!", "...") and any closing quotes/brackets after it
            var end = i + 1
            while (end < text.length && text[end] in TERMINATORS) end++
            val hasCloser = end < text.length && text[end] in CLOSERS
            while (end < text.length && text[end] in CLOSERS) end++

            if (end >= text.length) break                    // end of paragraph: the last sentence ends here anyway
            if (!text[end].isWhitespace()) { i = end; continue } // "3.5", "x.com", "Mr.Smith": not a break

            val next = skipSpaces(text, end)
            if (next >= text.length) break

            val singleDot = c == '.' && end - i == 1 // exactly one "." with no quote after it
            val isBreak = startsSentence(text, next) &&
                !(singleDot && !hasCloser && isAbbreviation(text, i, next))

            if (isBreak) {
                ranges += Range(sentenceStart, end)
                sentenceStart = next
            }
            i = next
        }
        if (sentenceStart < text.length) ranges += Range(sentenceStart, trimEnd(text))
        return ranges
    }

    /** A capital letter or digit (or a letter from a script without capitals), possibly after opening quotes. */
    private fun startsSentence(text: String, at: Int): Boolean {
        var k = at
        while (k < text.length && text[k] in OPENERS) k++
        if (k >= text.length) return false
        val ch = text[k]
        return ch.isDigit() || (ch.isLetter() && !ch.isLowerCase())
    }

    /** Is the word just before the dot at [dot] an abbreviation like "Mr" or an initial like "J"? */
    private fun isAbbreviation(text: String, dot: Int, next: Int): Boolean {
        var start = dot
        while (start > 0 && (text[start - 1].isLetter() || text[start - 1] == '.')) start--
        val word = text.substring(start, dot).trimStart('.')
        if (word.isEmpty()) return false
        val lower = word.lowercase()
        if (lower in ABBREVIATIONS) return true
        if (lower in NUMBER_ABBREVIATIONS && text[next].isDigit()) return true
        // A single capital letter is an initial ("J. R. R. Tolkien"), except "I", which is often a whole sentence end.
        return word.length == 1 && word[0].isUpperCase() && word != "I"
    }

    private fun skipSpaces(text: String, from: Int): Int {
        var k = from
        while (k < text.length && text[k].isWhitespace()) k++
        return k
    }

    private fun trimEnd(text: String): Int {
        var k = text.length
        while (k > 0 && text[k - 1].isWhitespace()) k--
        return k
    }
}
