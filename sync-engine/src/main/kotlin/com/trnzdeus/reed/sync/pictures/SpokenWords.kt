package com.trnzdeus.reed.sync.pictures

/**
 * Step 52: words as the speech model can spell them (Experiment 3's `optalign.spoken_words`, ported exactly): lower
 * case, letters and apostrophes only; digits and symbols can't be heard as written, so a word of only those is dropped.
 * "’" counts as "'", and apostrophes at a word's ends are dropped ("'tis" → "tis").
 *
 * Python's rules are kept on purpose: words are split on everything Python's `str.split()` calls white space (that
 * includes the no-break space, which Kotlin's own `isWhitespace` doesn't), and a letter is anything Python's
 * `isalpha()` calls one (the same Unicode letter categories as `Character.isLetter`), counted per code point.
 */
object SpokenWords {
    fun of(text: String): List<String> {
        val out = ArrayList<String>()
        for (raw in pythonSplit(text.lowercase().replace('’', '\''))) {
            val sb = StringBuilder()
            var i = 0
            while (i < raw.length) {
                val cp = raw.codePointAt(i)
                if (Character.isLetter(cp) || cp == '\''.code) sb.appendCodePoint(cp)
                i += Character.charCount(cp)
            }
            val w = sb.toString().trim('\'')
            if (w.isNotEmpty()) out += w
        }
        return out
    }

    /** Letters only (Python's `isalpha`, per code point), joined: what [PictureLineRule.similarity] compares. */
    internal fun letters(words: List<String>): IntArray {
        val out = ArrayList<Int>()
        for (w in words) {
            var i = 0
            while (i < w.length) {
                val cp = w.codePointAt(i)
                if (Character.isLetter(cp)) out += cp
                i += Character.charCount(cp)
            }
        }
        return out.toIntArray()
    }

    /** The number of letters in a text (Python: `sum(c.isalpha() for c in text)`). */
    internal fun letterCount(text: String): Int {
        var n = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (Character.isLetter(cp)) n++
            i += Character.charCount(cp)
        }
        return n
    }

    /** Python's `str.isspace()`: Java's white space, plus every space separator (no-break ones too) and U+0085. */
    private fun isPySpace(c: Char) = Character.isWhitespace(c) || Character.isSpaceChar(c) || c == '\u0085'

    private fun pythonSplit(s: String): List<String> {
        val out = ArrayList<String>()
        var start = -1
        for (i in s.indices) {
            if (isPySpace(s[i])) {
                if (start >= 0) { out += s.substring(start, i); start = -1 }
            } else if (start < 0) start = i
        }
        if (start >= 0) out += s.substring(start)
        return out
    }
}
