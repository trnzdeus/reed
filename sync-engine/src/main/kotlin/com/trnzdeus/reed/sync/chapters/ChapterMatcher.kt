package com.trnzdeus.reed.sync.chapters

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min

/**
 * One entry of the book's table of contents, as the matcher sees it.
 * @param words how many words of text it covers (until the next entry)
 * @param listed false for a page the table of contents doesn't list, named from the page itself (a Dedication page):
 *   it only matches an audio chapter with an agreeing title, never by length alone
 */
data class TextSection(
    val title: String,
    val words: Int,
    val listed: Boolean = true,
    /** Step 41e: false = it shares an EPUB file with other sections (it starts or ends inside a file) */
    val wholeFiles: Boolean = true,
)

/**
 * The matcher's answer for one audio chapter: the text section it reads ([textIndex]), or null if it's
 * audio only (credits, a narrator's intro, music).
 */
data class ChapterMatch(val audioIndex: Int, val textIndex: Int?)

/**
 * Lines up the audio chapters with the EPUB's table of contents. Both are in reading order, so it walks along both
 * lists at once, and at each point picks one of three moves:
 * - **match**: this audio chapter reads this text section;
 * - **skip audio**: this audio has no text (opening/end credits, "This is Audible", music);
 * - **skip text**: this text is never read aloud (cover, copyright, contents, "Also by", index).
 *
 * Every move has a cost; the best path (lowest total) is found with dynamic programming: work out the cheapest way to
 * reach every (audio, text) point once, from the points before it. Matching is cheap when the titles agree ("1" vs
 * "Chapter One") and when the audio's length fits the number of words; skipping is cheap for typical extras.
 *
 * Audio may cover only the start of the EPUB (an omnibus with the first book's audiobook): text left over after the
 * last audio chapter costs very little, so the path ends where the audio ends and the rest stays without audio
 * ([audioEndsBefore]).
 */
object ChapterMatcher {

    /**
     * @param heard R3: what the listening check heard at each audio chapter's opening ([OpeningCheck.judge]; by audio
     *   index, null or missing = not heard). A clear verdict all but decides the pair; "no text" makes the audio extra.
     */
    fun match(audio: List<AudioChapter>, text: List<TextSection>, heard: List<OpeningCheck.Verdict?> = emptyList()): List<ChapterMatch> {
        val n = audio.size
        val m = text.size
        if (n == 0) return emptyList()
        if (m == 0) return audio.indices.map { ChapterMatch(it, null) }
        // R3: audio titles that are only their own track number ("Chapter 1", "Chapter 2"… in order) say nothing but the
        // order; as chapter numbers they'd be wrong whenever the audio has an extra track first (Razorblade Tears' opening
        // credits made every pair one chapter late, docs/diagnosis-razorblade.md). Lengths and listening decide.
        val audioIn = if (trackNumbered(audio)) audio.map { it.copy(title = null) } else audio
        val words = text.map { it.words }

        // Pass 1: the narrator's pace (ms per word) guessed from everything that looks like real reading
        val first = solve(audioIn, text, pace(audioIn, text), heard, words)
        // Pass 2: the pace measured on what pass 1 matched. For a normal book that's nearly everything (no change); for
        // an omnibus with audio for its first book only, it drops the other books' words, which aren't read aloud.
        val measured = measuredPace(audioIn, text, first) ?: return first
        return solve(audioIn, text, measured, heard, words)
    }

    /**
     * R3: are the audio chapters' titles nothing but their own place, counted from 1 ("Chapter 1", "2", "Track 3"…, no
     * other words)? At least 3 chapters (fewer say too little to tell).
     */
    fun trackNumbered(audio: List<AudioChapter>): Boolean = audio.size >= 3 && audio.withIndex().all { (i, a) ->
        val key = TitleKey.of(a.title)
        key.number == i + 1 && key.words.isEmpty()
    }

    /**
     * Where the audio stops covering the book: the index of the first text section after the last one that has audio,
     * or null if the audio reads on to the last section.
     */
    fun audioEndsBefore(matches: List<ChapterMatch>, textCount: Int): Int? {
        val last = matches.mapNotNull { it.textIndex }.maxOrNull() ?: return null
        return (last + 1).takeIf { it < textCount }
    }

    private fun solve(
        audio: List<AudioChapter>,
        text: List<TextSection>,
        msPerWord: Double,
        heard: List<OpeningCheck.Verdict?>,
        words: List<Int>,
    ): List<ChapterMatch> {
        val n = audio.size
        val m = text.size
        val cost = Array(n + 1) { DoubleArray(m + 1) { Double.POSITIVE_INFINITY } }
        val move = Array(n + 1) { IntArray(m + 1) } // 1 = match, 2 = skip audio, 3 = skip text
        cost[0][0] = 0.0
        val audioSkip = DoubleArray(n) { skipAudioCost(audio[it]) + skipAudioListen(heard.getOrNull(it)) }
        val textSkip = DoubleArray(m) { skipTextCost(text[it]) }
        for (i in 0..n) for (j in 0..m) {
            val here = cost[i][j]
            if (here == Double.POSITIVE_INFINITY) continue
            if (i < n && j < m) {
                val c = here + matchCost(audio[i], text[j], msPerWord) + matchListen(heard.getOrNull(i), j, words)
                if (c < cost[i + 1][j + 1]) { cost[i + 1][j + 1] = c; move[i + 1][j + 1] = 1 }
            }
            if (i < n) {
                val c = here + audioSkip[i]
                if (c < cost[i + 1][j]) { cost[i + 1][j] = c; move[i + 1][j] = 2 }
            }
            if (j < m) {
                // Once all the audio is used up, the rest of the text is simply "after the audio" (the other books of
                // an omnibus, a bonus story): cheap. Text skipped before or between audio chapters keeps its full price,
                // so the audio is laid on the book as early as it fits.
                val c = here + if (i == n) AFTER_AUDIO else textSkip[j]
                if (c < cost[i][j + 1]) { cost[i][j + 1] = c; move[i][j + 1] = 3 }
            }
        }

        // Walk back from the end along the cheapest path
        val result = arrayOfNulls<ChapterMatch>(n)
        var i = n
        var j = m
        while (i > 0 || j > 0) {
            when (move[i][j]) {
                1 -> { result[i - 1] = ChapterMatch(i - 1, j - 1); i--; j-- }
                2 -> { result[i - 1] = ChapterMatch(i - 1, null); i-- }
                else -> j--
            }
        }
        return result.map { it!! }
    }

    /** ms per word over the matched pairs only (null if nothing real was matched). */
    private fun measuredPace(audio: List<AudioChapter>, text: List<TextSection>, matches: List<ChapterMatch>): Double? {
        val pairs = matches.mapNotNull { mt -> mt.textIndex?.let { audio[mt.audioIndex] to text[it] } }.filter { it.second.words > 0 }
        val ms = pairs.sumOf { it.first.durationMs }.toDouble()
        val words = pairs.sumOf { it.second.words }.toDouble()
        if (ms <= 0 || words <= 0) return null
        return (ms / words).coerceIn(DEFAULT_MS_PER_WORD / 3, DEFAULT_MS_PER_WORD * 3)
    }

    // ---- costs ----

    private fun matchCost(audio: AudioChapter, text: TextSection, msPerWord: Double): Double {
        val titles = titleCost(audio.title, text.title)
        val length = if (text.words <= 0) 4.0 else {
            val ratio = audio.durationMs.coerceAtLeast(1L) / (text.words * msPerWord)
            min(6.0, 1.5 * abs(ln(ratio)))
        }
        // An obvious extra (credits, contents, copyright…) only matches something with an agreeing title,
        // even if the lengths happen to fit
        val extra = looksLike(audio.title, AUDIO_ONLY) || looksLike(text.title, NOT_NARRATED)
        val unsure = when {
            !text.listed && titles >= 0 -> 20.0 // an unlisted page needs its name to agree
            extra && titles >= 0 -> 4.0
            else -> 0.0
        }
        return titles + length + unsure
    }

    /**
     * R3: what the listening says about pairing this audio with section [j]. Clear: a big bonus for the section heard
     * (or one reached from it across short sections, a preface read first), a big price for any other. No text: a big
     * price for any section. Unsure or not heard: nothing (the other evidence decides).
     */
    private fun matchListen(v: OpeningCheck.Verdict?, j: Int, words: List<Int>): Double = when (v?.kind) {
        OpeningCheck.Kind.CLEAR -> if (v.reaches(j, words)) -LISTEN else LISTEN
        OpeningCheck.Kind.NO_TEXT -> LISTEN
        else -> 0.0
    }

    /** R3: skipping audio the listening clearly heard reading a section is expensive; audio that matched nothing is cheap. */
    private fun skipAudioListen(v: OpeningCheck.Verdict?): Double = when (v?.kind) {
        OpeningCheck.Kind.CLEAR -> LISTEN
        OpeningCheck.Kind.NO_TEXT -> -1.5
        else -> 0.0
    }

    private fun skipAudioCost(audio: AudioChapter): Double = when {
        looksLike(audio.title, AUDIO_ONLY) -> 0.5
        audio.durationMs < 60_000 -> 2.0
        else -> 6.0
    }

    private fun skipTextCost(text: TextSection): Double = when {
        !text.listed -> 0.3 // not even in the contents: often not narrated
        looksLike(text.title, NOT_NARRATED) -> 0.5
        text.words < 50 -> 1.0
        text.words < 300 -> 3.0
        else -> 6.0
    }

    /** Negative = the titles agree (a bonus), positive = they clearly disagree, 0 = can't tell. */
    internal fun titleCost(a: String?, b: String?): Double {
        val ka = TitleKey.of(a)
        val kb = TitleKey.of(b)
        if (ka.number != null && kb.number != null) return if (ka.number == kb.number && ka.wordsAgree(kb)) -4.0 else 4.0
        if (ka.words.isEmpty() || kb.words.isEmpty()) return if (ka.number != null || kb.number != null) 1.0 else 0.0
        if (ka.words == kb.words) return -4.0
        if (ka.words.containsAll(kb.words) || kb.words.containsAll(ka.words)) return -2.0
        return 0.5
    }

    /** ms per word: total length / total words, using only chapters and sections that aren't obvious extras. */
    private fun pace(audio: List<AudioChapter>, text: List<TextSection>): Double {
        val audioMs = audio.filterNot { looksLike(it.title, AUDIO_ONLY) }.sumOf { it.durationMs }.toDouble()
        val words = text.filterNot { looksLike(it.title, NOT_NARRATED) }.sumOf { it.words }.toDouble()
        val measured = if (audioMs > 0 && words > 0) audioMs / words else DEFAULT_MS_PER_WORD
        return measured.coerceIn(DEFAULT_MS_PER_WORD / 3, DEFAULT_MS_PER_WORD * 3)
    }

    /** R3: the weight of a clear listening verdict (twice a title agreement: hearing the text beats a name). */
    private const val LISTEN = 8.0

    /** The cost of each text section left over after the last of the audio. */
    private const val AFTER_AUDIO = 0.2

    /** About 155 words a minute, a usual audiobook pace. */
    private const val DEFAULT_MS_PER_WORD = 60_000.0 / 155

    /** A section that's normally not read aloud (contents, copyright, "Also by"…) or audio-only (credits). */
    fun isExtra(title: String?): Boolean = looksLike(title, NOT_NARRATED) || looksLike(title, AUDIO_ONLY)

    /**
     * Does [title] contain one of [phrases] as whole words? RW4: a ONE-word audio-only phrase ([AUDIO_ONLY]: "music",
     * "credits", "intro"…) must be the whole name ("Music", "01 Credits"), never a word inside a chapter's name ("15. The
     * Light and the Music"); the longer ones ("opening credits", "this is audible") still count anywhere in a name.
     */
    private fun looksLike(title: String?, phrases: List<String>): Boolean {
        val t = title?.lowercase()?.replace(Regex("[^a-z ]"), " ")?.replace(Regex("\\s+"), " ")?.trim() ?: return false
        return phrases.any { phrase ->
            if (phrases === AUDIO_ONLY && ' ' !in phrase) t == phrase
            else t == phrase || t.startsWith("$phrase ") || t.endsWith(" $phrase") || t.contains(" $phrase ")
        }
    }

    private val AUDIO_ONLY = listOf(
        "opening credits", "end credits", "closing credits", "credits", "intro", "introduction by the narrator",
        "this is audible", "audible", "outro", "preview", "music", "sample",
    )
    private val NOT_NARRATED = listOf(
        "cover", "title page", "title", "half title", "copyright", "copyright page", "contents", "table of contents", "toc",
        "also by", "books by", "other books by", "by the same author", "praise", "praise for", "index", "maps", "map",
        "newsletter", "sign up", "about the publisher", "front matter", "back matter", "insert", "landmarks",
    )
}

/** A title boiled down for comparing: its chapter number (if any) and the other words. */
internal data class TitleKey(val number: Int?, val words: Set<String>) {

    fun wordsAgree(other: TitleKey): Boolean =
        words.isEmpty() || other.words.isEmpty() || words.containsAll(other.words) || other.words.containsAll(words)

    companion object {
        fun of(title: String?): TitleKey {
            val tokens = title.orEmpty().lowercase()
                .replace(COMPOUND, "$1$2") // "twenty-one" → "twentyone"
                .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
                .split(Regex("\\s+")).filter { it.isNotEmpty() }
            var number: Int? = null
            val words = mutableSetOf<String>()
            for ((i, token) in tokens.withIndex()) {
                val value = token.toIntOrNull() ?: NUMBER_WORDS[token] ?: tensAndUnits(token)
                    ?: roman(token)?.takeIf { tokens.size <= 3 && (i == 0 || tokens[i - 1] in LABELS) }
                if (value != null) {
                    if (number == null) number = value // only the first number counts ("Chapter 3 of 40" → 3)
                } else if (token !in LABELS && token !in FILLER) words += token
            }
            return TitleKey(number, words)
        }

        private val COMPOUND =
            Regex("\\b(twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety)[- ](one|two|three|four|five|six|seven|eight|nine)\\b")

        private val LABELS = setOf("chapter", "chap", "ch", "track", "part")
        private val FILLER = setOf("the", "a", "an", "of")

        private val NUMBER_WORDS = listOf(
            "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
            "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
        ).withIndex().associate { (i, w) -> w to i } +
            mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90)

        /** "twentyone" (from "twenty-one" after removing the dash) → 21. */
        private fun tensAndUnits(token: String): Int? {
            for ((tens, value) in NUMBER_WORDS) {
                if (value < 20 || !token.startsWith(tens) || token.length == tens.length) continue
                val unit = NUMBER_WORDS[token.removePrefix(tens)] ?: continue
                if (unit in 1..9) return value + unit
            }
            return null
        }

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
}
