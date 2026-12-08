package com.trnzdeus.reed.sync.chapters

/**
 * R3 (5 Dec 2026): the chapter-opening listening check (Terry's idea, tried in R1 on Razorblade Tears:
 * docs/diagnosis-razorblade.md). For each audio chapter, Reed's speech model hears the first stretch after the leading
 * silence or music; the words heard are compared with every text section's title + opening words. What was heard decides
 * which text the audio reads when it is clearly one section; audio that matches nothing is extra audio (credits, intro).
 *
 * Pure maths here (no audio, no model): the app hears the openings, this judges them, and [ChapterMatcher] uses the
 * verdicts. The thresholds were chosen on the five tuning books' chapter openings only (docs/decisions.md, R3).
 */
object OpeningCheck {
    /** Raise when the rule or its numbers change: books are heard and judged again. */
    // 2 (RW4): one-word audio-only names ("Music") only as a whole name ([ChapterMatcher.isExtra]); and a book whose
    //   sections changed (finder 9) must not keep verdicts that name sections by their old numbers
    const val VERSION = 2

    /** How much audio is decoded from an audio chapter's start, at most (the first word must be heard in it). */
    const val HEAR_MS = 90_000L

    /** How much is compared, from the first heard word. */
    const val LISTEN_MS = 45_000L

    /** How many of a section's opening words (after its title) it is compared with. */
    const val OPENING_WORDS = 200

    /** A clear match: the best section's score is at least this… */
    const val CLEAR_SCORE = 0.40

    /** …and at least this much above the runner-up. */
    const val CLEAR_MARGIN = 0.20

    /** Audio whose best score is below this matches no section at all: extra audio (no text). */
    const val NO_TEXT_SCORE = 0.25

    /** Fewer heard words than this: nothing to judge (music, silence, a very short track). */
    const val MIN_HEARD_WORDS = 8

    /**
     * A section shorter than this (words) may be read just before the chapter in the same audio (a preface, a title page,
     * a dedication): the narrator starting there still agrees with pairing the audio with the chapter after it.
     */
    const val SHORT_WORDS = 300

    enum class Kind {
        /** One section clearly: it reads that one. */
        CLEAR,
        /** Nothing matches: credits, an intro, music (audio with no text). */
        NO_TEXT,
        /** Heard, but no clear answer (two sections alike, or a weak match). */
        UNSURE,
        /** Too little heard to judge. */
        NOT_HEARD,
    }

    /**
     * The verdict for one audio chapter: the best section ([best], index into the sections given), its score, and the
     * runner-up's. Scores are the share of heard words found in order in the section's title + opening (0..1).
     */
    data class Verdict(val kind: Kind, val best: Int?, val bestScore: Double, val second: Int?, val secondScore: Double, val heardWords: Int) {
        /**
         * Does the listening agree with pairing this audio chapter with [section] (null = audio only)? [words] = every
         * section's words: the narrator may read short sections before the paired one ([SHORT_WORDS], [reaches]).
         */
        fun agreesWith(section: Int?, words: List<Int>): Boolean = when (kind) {
            Kind.NOT_HEARD -> true
            Kind.NO_TEXT -> section == null
            Kind.CLEAR -> section != null && reaches(section, words)
            // an unsure verdict doesn't argue against "no text" (nothing is highlighted there anyway)
            Kind.UNSURE -> section == null || reaches(section, words)
        }

        /** Starting at [best], does the reading reach [section] across short sections only? */
        fun reaches(section: Int, words: List<Int>): Boolean {
            val b = best ?: return false
            if (section < b) return false
            return (b until section).all { words.getOrElse(it) { 0 } < SHORT_WORDS }
        }

        fun describe(): String = "%s, best %s (%.2f), second %s (%.2f), %d words heard".format(
            kind, best ?: "-", bestScore, second ?: "-", secondScore, heardWords)
    }

    /**
     * A section as the check sees it: its title and opening words, already through [tokens]; [extra] = by its name, a
     * page that's normally not read aloud (copyright, "Also by"…, [ChapterMatcher.isExtra]): an opening that sounds most
     * like it is credits (a publisher's announcement reads the same facts), so audio with no text.
     */
    class Section(val tokens: List<String>, val extra: Boolean = false) {
        companion object {
            fun of(title: String?, opening: String): Section =
                Section(tokens(title.orEmpty()) + tokens(opening).take(OPENING_WORDS), ChapterMatcher.isExtra(title))
        }
    }

    /** Judges what was heard ([heard], through [tokens]) against every section. */
    fun judge(heard: List<String>, sections: List<Section>): Verdict {
        if (heard.size < MIN_HEARD_WORDS || sections.isEmpty()) return Verdict(Kind.NOT_HEARD, null, 0.0, null, 0.0, heard.size)
        val scores = sections.map { score(heard, it.tokens) }
        val order = scores.indices.sortedByDescending { scores[it] }
        val best = order[0]
        val second = order.getOrNull(1)
        val b = scores[best]
        val s = second?.let { scores[it] } ?: 0.0
        val kind = when {
            b < NO_TEXT_SCORE || sections[best].extra -> Kind.NO_TEXT
            b >= CLEAR_SCORE && b - s >= CLEAR_MARGIN -> Kind.CLEAR
            else -> Kind.UNSURE
        }
        return Verdict(kind, best, b, second, s, heard.size)
    }

    /**
     * The words heard in the listening window: those starting within [LISTEN_MS] of the first heard word.
     * [words] = (word, start ms) in order.
     */
    fun window(words: List<Pair<String, Long>>): List<String> {
        val first = words.firstOrNull()?.second ?: return emptyList()
        return words.filter { it.second < first + LISTEN_MS }.flatMap { tokens(it.first) }
    }

    private val UNITS = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven",
        "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen").withIndex().associate { (i, w) -> w to i }
    private val TENS = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90)
    private val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")
    private val APOSTROPHES = Regex("[’']")

    /** Lower case, letters and digits only, number words as digits ("Twenty-One" → "21", "three" → "3"). */
    fun tokens(text: String): List<String> {
        val raw = text.lowercase().replace(APOSTROPHES, "").replace(SEPARATORS, " ").trim().split(" ").filter { it.isNotEmpty() }
        val out = ArrayList<String>(raw.size)
        var i = 0
        while (i < raw.size) {
            val t = raw[i]
            val tens = TENS[t]
            val next = raw.getOrNull(i + 1)?.let(UNITS::get)
            when {
                tens != null && next != null && next in 1..9 -> { out += "${tens + next}"; i += 2; continue }
                tens != null -> out += "$tens"
                UNITS[t] != null -> out += "${UNITS[t]}"
                else -> out += t
            }
            i++
        }
        return out
    }

    /** Share of [heard] words found in order in [text] (longest common subsequence; misheard words: ≥ 75% letters alike). */
    fun score(heard: List<String>, text: List<String>): Double {
        if (heard.isEmpty() || text.isEmpty()) return 0.0
        val prev = IntArray(text.size + 1)
        val cur = IntArray(text.size + 1)
        for (h in heard) {
            for (j in 1..text.size) cur[j] = if (alike(h, text[j - 1])) prev[j - 1] + 1 else maxOf(prev[j], cur[j - 1])
            cur.copyInto(prev)
        }
        return prev[text.size].toDouble() / heard.size
    }

    /** Two words heard alike: equal, or (4+ letters) at least 75% of their letters alike. Also used by [TitleBreak]. */
    internal fun alike(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.length < 4 || b.length < 4) return false
        return 1.0 - distance(a, b).toDouble() / maxOf(a.length, b.length) >= 0.75
    }

    private fun distance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1).also { it[0] = i }
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[b.length]
    }
}
