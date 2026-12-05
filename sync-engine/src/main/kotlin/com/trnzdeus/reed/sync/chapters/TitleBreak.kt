package com.trnzdeus.reed.sync.chapters

/**
 * Step 52d part 2 (W7, 5 Dec 2026): a one-file book's chapter break moved to where the narrator is heard saying the
 * chapter's title ("Chapter Five. A Song for the Harbour."). The pause search (Step 39) finds the break from the words'
 * shares and the pauses; words it can't count (a picture's text read aloud, TEST 51) or a pause in the wrong place can put
 * it seconds to minutes off. Here the speech model's words heard round the found break (±[HALF_WINDOW_MS]) are searched
 * for the title, and the break goes [SingleFileChapters.LEAD_IN_MS] before its first word when the ears agree.
 *
 * Pure maths (no audio, no model): the app hears the window, this decides.
 */
object TitleBreak {
    /** Raise when the rule or its numbers change. */
    const val VERSION = 1

    /** How far each side of the found break is heard. */
    const val HALF_WINDOW_MS = 45_000L

    /** At least this share of the title's words must be heard in order (the same bar as the picture lines' ears). */
    const val MIN_SHARE = 0.75

    /** A title needs at least this many words ("Chapter 5" = 2): one word alone ("Five") is heard in any text. */
    const val MIN_TITLE_WORDS = 2

    /** The title's words may be spread over at most this many more heard words (a misheard or extra word, a breath). */
    const val SLACK_WORDS = 2

    /** A move smaller than this isn't made (the pause search's own break is as good there). */
    const val MIN_MOVE_MS = 1_000L

    /** Where the title was heard: [firstWordMs] = its first heard word, [breakMs] = the new break, [share] matched. */
    data class Heard(val firstWordMs: Long, val breakMs: Long, val share: Double, val titleWords: Int)

    /**
     * The title's words as compared: [OpeningCheck.tokens] (number words as digits), and a roman numeral after a label
     * ("Chapter IV", "Stave II") as digits, as a narrator says it ("chapter four").
     */
    fun titleTokens(title: String): List<String> {
        val t = OpeningCheck.tokens(title)
        return t.mapIndexed { i, w -> if (i > 0 && t[i - 1] in LABELS) roman(w)?.toString() ?: w else w }
    }

    /**
     * Where [title] is heard in [heard] ((word, ms) in order, whole-book audio time): the earliest place where at least
     * [MIN_SHARE] of its words are heard in order, starting on one of them, within the title's length + [SLACK_WORDS]
     * heard words. Null when the title is too short to tell or isn't heard.
     */
    fun find(heard: List<Pair<String, Long>>, title: String): Heard? {
        val t = titleTokens(title)
        if (t.size < MIN_TITLE_WORDS) return null
        val h = heard.flatMap { (w, ms) -> OpeningCheck.tokens(w).map { it to ms } }
        // "Chapter 4 …": the number must be heard right there ("end of chapter three, chapter four" is chapter four's)
        val number = t.getOrNull(1)?.takeIf { t[0] in LABELS && it.all(Char::isDigit) }
        for (k in h.indices) {
            val starts = when {
                number != null -> (OpeningCheck.alike(h[k].first, t[0]) && h.getOrNull(k + 1)?.first == number) || h[k].first == number
                else -> OpeningCheck.alike(h[k].first, t[0]) || (t.size >= 2 && OpeningCheck.alike(h[k].first, t[1]))
            }
            if (!starts) continue
            val span = h.subList(k, minOf(h.size, k + t.size + SLACK_WORDS)).map { it.first }
            val share = OpeningCheck.score(t, span) // the share of the title's words found in order in the span
            if (share >= MIN_SHARE) return Heard(h[k].second, (h[k].second - SingleFileChapters.LEAD_IN_MS).coerceAtLeast(0), share, t.size)
        }
        return null
    }

    /**
     * The break to use for one found break ([foundMs]): the heard title's, when it's heard, moves the break by at least
     * [MIN_MOVE_MS] and stays between the breaks before and after ([afterMs], [beforeMs]); else null (keep it).
     * - Earlier (the title is heard before the found break): the chapter's own title was cut off, always moved.
     * - Later: only when what's heard between the found break and the title is the previous chapter's ending
     *   ([previousEnding], its last words): the break came too early and took the end of that chapter. Anything else there
     *   (a LibriVox notice "Chapter 3 of …, this is a LibriVox recording", music, an intro) has no text, and a break before
     *   it is as right as one after it (measured on the five books: moving there put all 9 of Jekyll's breaks after the
     *   notice and fixed none; docs/results-step-52d.md).
     */
    fun moved(
        foundMs: Long,
        heard: List<Pair<String, Long>>,
        title: String,
        afterMs: Long,
        beforeMs: Long,
        previousEnding: String,
    ): Heard? {
        val h = find(heard, title) ?: return null
        if (kotlin.math.abs(h.breakMs - foundMs) < MIN_MOVE_MS) return null
        if (h.breakMs <= afterMs || h.breakMs >= beforeMs) return null
        if (h.breakMs > foundMs && !textBefore(foundMs, heard, h, previousEnding)) return null
        return h
    }

    /**
     * Is what's heard between [foundMs] and the title [h] book text (the break came too early), not a spoken notice? Either
     * clearly the previous chapter's ending ([MIN_ENDING_SHARE]), or partly ([MIN_SOME_SHARE]: a chapter whose read picture
     * lines aren't in its text, TEST 51 scored 0.19–0.65) with no notice words ([NOTICE]: LibriVox's spoken notices scored
     * up to 0.42 by their common words alone).
     */
    fun textBefore(foundMs: Long, heard: List<Pair<String, Long>>, h: Heard, previousEnding: String): Boolean {
        val share = endingShare(foundMs, heard, h, previousEnding) ?: return false
        if (share >= MIN_ENDING_SHARE) return true
        val between = heard.filter { it.second in foundMs until h.firstWordMs }.flatMap { OpeningCheck.tokens(it.first) }
        val notice = between.zipWithNext().any { (a, b) -> "$a $b" in NOTICE } || between.any { it in NOTICE }
        return share >= MIN_SOME_SHARE && !notice
    }

    /** Words (and word pairs) only a spoken notice says between chapters ("This is a LibriVox recording…"). */
    private val NOTICE = setOf("librivox", "recording", "recordings", "public domain", "volunteer", "volunteers", "visit")

    /** See [textBefore]. */
    const val MIN_SOME_SHARE = 0.15

    /**
     * The share of the words heard between [foundMs] and the title [h] that are the previous chapter's ending, in order;
     * null when fewer than [MIN_BETWEEN_WORDS] are heard there.
     */
    fun endingShare(foundMs: Long, heard: List<Pair<String, Long>>, h: Heard, previousEnding: String): Double? {
        val between = heard.filter { it.second in foundMs until h.firstWordMs }.flatMap { OpeningCheck.tokens(it.first) }
        if (between.size < MIN_BETWEEN_WORDS) return null
        return OpeningCheck.score(between, OpeningCheck.tokens(previousEnding).takeLast(ENDING_WORDS))
    }

    /** Moving later: at least this share of the words heard before the title must be the previous chapter's ending. */
    const val MIN_ENDING_SHARE = 0.75

    /** Moving later needs at least this many words heard before the title (fewer: nothing to tell text from a notice). */
    const val MIN_BETWEEN_WORDS = 4

    /** How many of the previous chapter's last words are compared (45 s of reading is ~120 words). */
    const val ENDING_WORDS = 200

    private val LABELS = setOf("chapter", "chap", "stave", "part", "book", "letter", "volume", "canto", "section", "act")

    private fun roman(token: String): Int? {
        if (token.isEmpty() || !token.all { it in "ivxlc" }) return null
        val values = mapOf('i' to 1, 'v' to 5, 'x' to 10, 'l' to 50, 'c' to 100)
        var total = 0
        for (k in token.indices) {
            val v = values.getValue(token[k])
            val next = token.getOrNull(k + 1)?.let(values::getValue) ?: 0
            total += if (v < next) -v else v
        }
        return total.takeIf { it > 0 }
    }
}
