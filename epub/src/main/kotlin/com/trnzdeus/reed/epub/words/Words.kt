package com.trnzdeus.reed.epub.words

/** One word in a piece of text: where it starts and how long it is. */
data class WordSpan(val start: Int, val length: Int) {
    val end: Int get() = start + length
}

/** Splits text into words (for the word index): letters and digits, joined by apostrophes and hyphens inside a word. */
object Words {

    private fun isLetter(c: Char) = c.isLetterOrDigit()
    private fun isJoiner(c: Char) = c == '\'' || c == '’' || c == '-'

    fun of(text: String): List<WordSpan> {
        val words = ArrayList<WordSpan>()
        var i = 0
        while (i < text.length) {
            if (!isLetter(text[i])) { i++; continue }
            val start = i
            while (i < text.length && (isLetter(text[i]) || (isJoiner(text[i]) && i + 1 < text.length && isLetter(text[i + 1])))) i++
            // Numbers alone aren't words to look up
            if ((start until i).any { text[it].isLetter() }) words += WordSpan(start, i - start)
        }
        return words
    }
}
