package com.trnzdeus.reed.ui

import com.trnzdeus.reed.audio.BookSections

/**
 * How a chapter's name is shown, the same on every screen (top bar, Chapters panel, player, Library).
 *
 * W9a: names are tidied HERE, when shown, never where they're found or saved: the saved chapters, their finder version,
 * the matcher and sync never see the difference, and books added long ago get the tidy names too.
 */
object ChapterTitles {

    /** "10" → [numbered]("10") ("Chapter 10"); anything else [tidy]. */
    fun display(raw: String, numbered: (String) -> String): String {
        val title = tidy(raw)
        return if (title.isNotEmpty() && title.all(Char::isDigit)) numbered(title) else title
    }

    /**
     * A chapter's name as shown:
     * - one line, no stray spaces, no full stop at the end, ALL CAPITALS in title case ([BookSections.tidyName]);
     * - capitals with small words left in lower case are capitals too ("PRIDE. and PREJUDICE" → "Pride and Prejudice"; the
     *   full stop before "and" was a line break in the printed title);
     * - a chapter label and its number followed by a title get a colon, as the staves have ("Chapter I. Into the
     *   Primitive" → "Chapter I: Into the Primitive", like "Stave One: Marley’s Ghost");
     * - a name that is really a paragraph (a contents entry made of a whole notice) is cut to its first sentence, and to
     *   [LONGEST] characters at most, at a word, with "…".
     */
    fun tidy(raw: String): String {
        var t = raw.replace(SPACES, " ").trim()
        if (t.isEmpty()) return t
        t = firstSentence(t)
        t = capitalsWithSmallWords(t)
        // before title case: after a colon its first word keeps its capital ("Chapter VII: The Sounding of the Call")
        t = LABEL_THEN_TITLE.replace(t) { m -> "${m.groupValues[1]}: ${m.groupValues[2]}" }
        t = BookSections.tidyName(t)
        if (t.length > LONGEST) t = t.take(LONGEST - 1).substringBeforeLast(' ').trimEnd(',', ';', ':', '-', ' ') + "…"
        return t
    }

    /** A long name's first sentence ("There are several editions … collection. Various …" → "There are several … collection"). */
    private fun firstSentence(t: String): String {
        if (t.length <= LONGEST) return t
        val end = SENTENCE_END.findAll(t).firstOrNull { m ->
            val word = t.substring(0, m.range.first + 1).substringAfterLast(' ').trimEnd('.', '!', '?').lowercase()
            m.range.first >= MIN_SENTENCE && word !in ABBREVIATIONS
        } ?: return t
        return t.substring(0, end.range.first + 1).trimEnd('.')
    }

    /**
     * "PRIDE. and PREJUDICE" → "PRIDE AND PREJUDICE" (then title case): a name in capitals whose only lower-case words
     * are small ones ("and", "of", "the"…). A full stop just before such a word goes (a line break in the printed title).
     */
    private fun capitalsWithSmallWords(t: String): String {
        val words = t.split(' ')
        val lettersOf = words.map { w -> w.filter(Char::isLetter) }
        val capitals = lettersOf.any { it.length >= 2 && it.all(Char::isUpperCase) }
        val smallLower = lettersOf.map { it.isNotEmpty() && it.all(Char::isLowerCase) && it in SMALL }
        val rest = lettersOf.indices.all { i -> lettersOf[i].none(Char::isLowerCase) || smallLower[i] }
        if (!capitals || !rest || smallLower.none { it }) return t
        return words.mapIndexed { i, w ->
            val beforeSmall = smallLower.getOrElse(i + 1) { false }
            (if (beforeSmall && w.endsWith('.')) w.dropLast(1) else w).uppercase()
        }.joinToString(" ")
    }

    private const val LONGEST = 80
    private const val MIN_SENTENCE = 12
    private val SPACES = Regex("\\s+")
    private val SENTENCE_END = Regex("[.!?](?= \\S)")
    private val ABBREVIATIONS = setOf("mr", "mrs", "ms", "dr", "st", "no", "vol", "ch", "jr", "sr")
    private val SMALL = setOf("a", "an", "and", "as", "at", "by", "for", "in", "of", "on", "or", "the", "to", "with")
    private const val NUMBER_WORDS = "one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|" +
        "fifteen|sixteen|seventeen|eighteen|nineteen|twenty|thirty|forty|fifty"
    private val LABEL_THEN_TITLE = Regex(
        "(?i)^((?:chapter|stave|book|part|letter|section|volume|act|canto) (?:[ivxlcdm]+|\\d+|(?:$NUMBER_WORDS)(?:-\\w+)?))\\. " +
            "(?-i)([\\p{Lu}\\d“‘\"'].*)$",
    )
}
