package com.trnzdeus.reed.sync.landmarks

/**
 * Finds where a recognised clip was read in the chapter's text (Step 45, Experiment 2's rules, docs/experiment-2-speech.md).
 *
 * A fuzzy local alignment (Smith-Waterman: the best-matching stretch, close spellings count) of the heard words against
 * the WHOLE chapter's words. Accepted only if the match is strong (score ≥ [MIN_SCORE], a run of ≥ [MIN_RUN] exactly
 * matched words), clearly better than anywhere else in the chapter (≥ [RATIO] × the best match more than [AWAY] words
 * away, so a phrase that repeats elsewhere is refused), and near where today's timing expects it.
 */
object LandmarkMatcher {
    const val MIN_SCORE = 20 // Step 45: 8 (Experiment 2) let short common phrases match by chance (10 of 687 clips from another chapter)
    const val RATIO = 1.5
    const val MIN_RUN = 4
    const val AWAY = 50

    /** One word of the chapter: in sentence [sentenceIndex] (its place in the chapter), at [char] of its text. */
    data class ChapterWord(val sentenceIndex: Int, val char: Int, val word: String, val startsSentence: Boolean)

    /** One recognised word: when it starts, in ms of the chapter's audio. */
    data class Heard(val word: String, val startMs: Long)

    /**
     * A moment the clip heard: sentence [sentenceIndex] began at [heardMs] (the recogniser's time), or, when [inside], was
     * still being read then (a word in its middle).
     */
    data class SentenceStart(val sentenceIndex: Int, val wordIndex: Int, val heardMs: Long, val inside: Boolean = false)

    sealed interface Result
    data class Found(val starts: List<SentenceStart>, val score: Int, val second: Int, val firstWord: Int, val lastWord: Int) : Result
    data class Refused(val reason: String, val score: Int = 0, val second: Int = 0) : Result

    fun chapterWords(texts: List<String>): List<ChapterWord> {
        val out = ArrayList<ChapterWord>()
        for ((k, text) in texts.withIndex()) {
            SpokenWords.of(text).forEachIndexed { i, w -> out += ChapterWord(k, w.char, w.word, i == 0) }
        }
        return out
    }

    /**
     * Matches [heard] against [chapter]. [expected]: the chapter words where today's timing places the clip (give or take a
     * few minutes); a match outside it is refused. Null = anywhere (for tests).
     */
    fun match(heard: List<Heard>, chapter: List<ChapterWord>, expected: IntRange? = null): Result {
        if (heard.isEmpty()) return Refused("nothing heard")
        if (chapter.isEmpty()) return Refused("no text")
        val hyp = heard.map { it.word }
        val text = chapter.map { it.word }
        val a = align(hyp, text)
        if (a.score < MIN_SCORE || a.pairs.isEmpty()) return Refused("weak match", a.score)
        val lo = a.pairs.first().second
        val hi = a.pairs.last().second
        var second = 0
        for (j in text.indices) if (j < lo - AWAY || j > hi + AWAY) second = maxOf(second, a.columnBest[j + 1])
        if (second > 0 && a.score < RATIO * second) return Refused("not unique", a.score, second)
        if (expected != null && (hi < expected.first || lo > expected.last)) return Refused("far from where it was expected", a.score, second)
        // runs of exactly matched words, in step in both lists
        val runs = ArrayList<List<Pair<Int, Int>>>()
        var run = ArrayList<Pair<Int, Int>>()
        for ((i, j, exact) in a.pairs) {
            val p = i to j
            if (exact && run.isNotEmpty() && i == run.last().first + 1 && j == run.last().second + 1) run += p
            else {
                if (run.size >= MIN_RUN) runs += run
                run = if (exact) arrayListOf(p) else ArrayList()
            }
        }
        if (run.size >= MIN_RUN) runs += run
        if (runs.isEmpty()) return Refused("no run of $MIN_RUN exact words", a.score, second)
        val exact = runs.flatten()
        // A sentence start: its first word heard exactly inside a run of exact words, or (a title the model spelled
        // differently: "Stave One" heard as "stave I") its first word exact and at least 2 of its next 3 words exact too.
        val exactAt = a.pairs.filter { it.third }.associate { it.second to it.first }
        val starts = (exact.map { it.second } + exactAt.keys.filter { j -> (1..3).count { j + it in exactAt } >= 2 }).distinct()
            .filter { j -> chapter[j].startsSentence }
            .map { j -> SentenceStart(chapter[j].sentenceIndex, j, heard[exactAt.getValue(j)].startMs) }.sortedBy { it.wordIndex }.toMutableList()
        // the last word heard exactly, when it's inside a sentence: that sentence was still being read then (Step 45: a long
        // sentence otherwise gets ended too soon, e.g. Pride and Prejudice Ch 49's 23-second first sentence)
        exact.last().let { (i, j) -> if (!chapter[j].startsSentence) starts += SentenceStart(chapter[j].sentenceIndex, j, heard[i].startMs, inside = true) }
        if (starts.isEmpty()) return Refused("no sentence start heard", a.score, second)
        return Found(starts, a.score, second, lo, hi)
    }

    private class Alignment(val score: Int, val pairs: List<Triple<Int, Int, Boolean>>, val columnBest: IntArray)

    /** Smith-Waterman: exact word +2, close spelling +1, wrong word −1, skipped word −1. */
    private fun align(hyp: List<String>, text: List<String>): Alignment {
        val n = hyp.size
        val m = text.size
        var prev = IntArray(m + 1)
        val back = Array(n) { ByteArray(m + 1) } // 0 stop, 1 diagonal, 2 skip a heard word, 3 skip a text word
        val columnBest = IntArray(m + 1)
        var best = 0; var bi = 0; var bj = 0
        for (i in 1..n) {
            val cur = IntArray(m + 1)
            val h = hyp[i - 1]
            val ptr = back[i - 1]
            for (j in 1..m) {
                val t = text[j - 1]
                val s = if (h == t) 2 else if (similar(h, t)) 1 else -1
                var v = 0; var p = 0
                val d = prev[j - 1] + s; if (d > v) { v = d; p = 1 }
                val u = prev[j] - 1; if (u > v) { v = u; p = 2 }
                val l = cur[j - 1] - 1; if (l > v) { v = l; p = 3 }
                cur[j] = v; ptr[j] = p.toByte()
                if (v > columnBest[j]) columnBest[j] = v
                if (v > best) { best = v; bi = i; bj = j }
            }
            prev = cur
        }
        val pairs = ArrayList<Triple<Int, Int, Boolean>>()
        var i = bi; var j = bj
        while (i > 0 && j > 0) {
            when (back[i - 1][j].toInt()) {
                0 -> break
                1 -> { pairs += Triple(i - 1, j - 1, hyp[i - 1] == text[j - 1]); i--; j-- }
                2 -> i--
                else -> j--
            }
        }
        pairs.reverse()
        return Alignment(best, pairs, columnBest)
    }

    /** Close spellings of words of 4+ letters (≥ 75% alike, like Python's difflib ratio, by the longest common subsequence). */
    fun similar(a: String, b: String): Boolean {
        if (a.length < 4 || b.length < 4) return false
        val total = a.length + b.length
        if (2.0 * minOf(a.length, b.length) / total < 0.75) return false
        val dp = IntArray(b.length + 1)
        for (x in a) {
            var diag = 0
            for (y in 1..b.length) {
                val keep = dp[y]
                dp[y] = if (x == b[y - 1]) diag + 1 else maxOf(dp[y], dp[y - 1])
                diag = keep
            }
        }
        return 2.0 * dp[b.length] / total >= 0.75
    }
}
