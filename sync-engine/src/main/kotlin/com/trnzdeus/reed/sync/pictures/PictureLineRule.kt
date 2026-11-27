package com.trnzdeus.reed.sync.pictures

import com.trnzdeus.reed.sync.words.Scores
import com.trnzdeus.reed.sync.words.Tokens

/**
 * Step 52: which of a picture's lines the narrator reads, and when ("path and ears", Experiment 3's rule v3.1, a
 * line-for-line port of `tools/experiment-3/decide.py`; docs/experiment-3-ocr.md). Both must agree:
 *  1. PATH: the text (required) and each picture's candidate lines (OCR lines in reading order, then the caption;
 *     optional) are forced-aligned together ([OptionalCtcAligner]; a run of optional lines may be skipped);
 *  2. EARS: for each line the path used, the WHOLE words the model hears on exactly the frames the line was placed on
 *     ([heardWords], greedy decoding) must match the line's words: [similarity] ≥ [MATCH]; lines with fewer than
 *     [MIN_LETTERS] letters are never read (a stray mark can't be heard).
 * A line that passes both is read; its words get the path's frames. The alignment itself is kept as it is (a line the
 * ears reject still covered that sound; it just gets no times), so the text's frames are the path's.
 *
 * Settings fixed in Experiment 3 before the real chapters and the messy copy were run, and kept by Step 52's sealed
 * exam (Just So Stories: 0 of 70 unread lines placed). Any change to them is a new [VERSION].
 */
object PictureLineRule {
    /** Saved with every placed line (`picture_line_timings.rule_version`); v1 = Experiment 3's rule 3.1. */
    const val VERSION = 1
    const val MATCH = 0.75
    const val MIN_LETTERS = 3

    /** How far past a line's last frame a word that started inside it is still decoded: 25 frames = 1 s. */
    private const val TAIL = 25

    /** What goes into [decide], in book order. Text words are already [SpokenWords]; picture lines are raw OCR text. */
    sealed interface Item {
        data class Text(val words: List<String>) : Item
        data class Picture(val id: Int, val lines: List<String>) : Item
    }

    /**
     * One candidate line: [used] by the path, [read] when the ears agree too, [sim] / [heard] what the ears compared
     * (null when the path didn't use it), [wordFrames] word index → first frame, only for a read line.
     */
    data class LineDecision(
        val text: String,
        val used: Boolean,
        val read: Boolean,
        val sim: Double?,
        val heard: String?,
        val wordFrames: Map<Int, Int>,
    )

    /** [pictures]: picture id → its lines in order; [text]: item index of each Text → word index → first frame. */
    data class Decision(val pictures: Map<Int, List<LineDecision>>, val text: Map<Int, Map<Int, Int>>)

    /**
     * [textOptional]: whether the text may be skipped too (Experiment 3's real chapters: a window's sentences may or
     * may not be read); false for a chapter's own text.
     */
    fun decide(s: Scores, tokens: Tokens, items: List<Item>, textOptional: Boolean): Decision {
        val segs = ArrayList<OptionalCtcAligner.Segment>()
        val where = ArrayList<Pair<Int, Int?>>()
        for ((ii, it) in items.withIndex()) {
            when (it) {
                is Item.Text -> { segs += OptionalCtcAligner.Segment(textOptional, it.words); where += ii to null }
                is Item.Picture -> for ((ci, text) in it.lines.withIndex()) {
                    segs += OptionalCtcAligner.Segment(true, SpokenWords.of(text)); where += ii to ci
                }
            }
        }
        val out = OptionalCtcAligner.align(s, tokens, segs)
        val pictures = LinkedHashMap<Int, MutableList<LineDecision>>()
        val text = LinkedHashMap<Int, Map<Int, Int>>()
        for ((si, w) in where.withIndex()) {
            val (ii, ci) = w
            val r = out[si]
            if (ci == null) { text[ii] = r.wordFrames; continue }
            val pic = items[ii] as Item.Picture
            val line = pic.lines[ci]
            val words = SpokenWords.of(line)
            var o = LineDecision(line, r.used, false, null, null, emptyMap())
            if (r.used && r.wordFrames.isNotEmpty()) {
                val heard = heardWords(s, tokens, r.wordFrames.values.min(), r.lastFrame!!)
                val sim = similarity(words, heard)
                val chars = words.sumOf { it.codePointCount(0, it.length) } // Python: sum(len(w) for w in words)
                val read = chars >= MIN_LETTERS && sim >= MATCH
                o = o.copy(heard = heard.joinToString(" "), sim = sim, read = read, wordFrames = if (read) r.wordFrames else emptyMap())
            }
            pictures.getOrPut(pic.id) { ArrayList() } += o
        }
        for (it in items) if (it is Item.Picture) pictures.getOrPut(it.id) { ArrayList() }
        return Decision(pictures, text)
    }

    /**
     * Greedy CTC decoding: the WHOLE words the model hears starting in frames [f0]..[f1] (a word that starts inside is
     * decoded to its end, up to [TAIL] frames further, so half a word, "chap" of "chapter", never counts). Lower case.
     */
    fun heardWords(s: Scores, tokens: Tokens, f0: Int, f1: Int, tail: Int = TAIL): List<String> {
        val words = ArrayList<StringBuilder>()
        var last = tokens.blank
        val end = minOf(s.frames, f1 + 1 + tail)
        for (f in f0 until end) {
            val row = f * s.vocab
            var id = 0
            var bestLp = s.lp[row]
            for (v in 1 until s.vocab) if (s.lp[row + v] > bestLp) { bestLp = s.lp[row + v]; id = v }
            val t = f - f0
            if (id != last && id != tokens.blank) {
                val p = if (id < tokens.size) tokens.symbol(id) else ""
                if (p.startsWith(Tokens.WORD_START) || words.isEmpty()) {
                    if (t > f1 - f0) break // a new word starting after the span: not this line's
                    words += StringBuilder(p.trimStart('▁'))
                } else {
                    words.last().append(p)
                }
            }
            last = id
        }
        return words.map { it.toString() }.filter { it.isNotEmpty() }.map { it.lowercase() }
    }

    /** Python's `difflib.SequenceMatcher(None, a, b, autojunk=False).ratio()` on the words' letters; 0 if either has none. */
    fun similarity(aWords: List<String>, bWords: List<String>): Double {
        val a = SpokenWords.letters(aWords)
        val b = SpokenWords.letters(bWords)
        return if (a.isNotEmpty() && b.isNotEmpty()) SequenceRatio.ratio(a, b) else 0.0
    }

    /**
     * The plan's guard (docs/plan-step-52-ocr.md §8, new in Step 52 and only ever stricter than the rule): a picture
     * line whose words repeat the book's own text near the picture is kept as found but never tried, so the same spoken
     * words can never be given to both the text and the picture (scanned pages that repeat the text, e.g. Just So
     * Stories #32488). False when the line has fewer than [MIN_LETTERS] letters, or when its [SpokenWords] appear in
     * [nearbySentenceTexts] (the text sentences within ±3 sentences of the picture's place, in order; case and
     * punctuation ignored): a line of 2 or more words found there as a contiguous run, or a 1-word line equal to a
     * whole word there.
     */
    fun worthTrying(line: String, nearbySentenceTexts: List<String>): Boolean {
        if (SpokenWords.letterCount(line) < MIN_LETTERS) return false
        val lw = SpokenWords.of(line)
        if (lw.isEmpty()) return false
        val near = nearbySentenceTexts.flatMap { SpokenWords.of(it) }
        if (lw.size == 1) return lw[0] !in near
        for (start in 0..near.size - lw.size) {
            var k = 0
            while (k < lw.size && near[start + k] == lw[k]) k++
            if (k == lw.size) return false
        }
        return true
    }
}

/**
 * Python's `difflib.SequenceMatcher(None, a, b, autojunk=False).ratio()`, ported exactly: matching blocks by the
 * longest-common-substring recursion (ties: earliest in a, then earliest in b), ratio = 2 × matched / (|a| + |b|).
 * No junk and no "popular" elements (autojunk off). Works on code points.
 */
internal object SequenceRatio {
    fun ratio(a: String, b: String): Double =
        ratio(a.codePoints().toArray(), b.codePoints().toArray())

    fun ratio(a: IntArray, b: IntArray): Double {
        val total = a.size + b.size
        if (total == 0) return 1.0
        return 2.0 * matched(a, b) / total
    }

    /** The total size of the matching blocks (their order doesn't change the sum). */
    fun matched(a: IntArray, b: IntArray): Int {
        val b2j = HashMap<Int, MutableList<Int>>()
        for ((j, x) in b.withIndex()) b2j.getOrPut(x) { ArrayList() } += j
        var sum = 0
        val queue = ArrayDeque<IntArray>()
        queue.addLast(intArrayOf(0, a.size, 0, b.size))
        while (queue.isNotEmpty()) {
            val (alo, ahi, blo, bhi) = queue.removeLast()
            val (i, j, k) = longest(a, b, b2j, alo, ahi, blo, bhi)
            if (k > 0) {
                sum += k
                if (alo < i && blo < j) queue.addLast(intArrayOf(alo, i, blo, j))
                if (i + k < ahi && j + k < bhi) queue.addLast(intArrayOf(i + k, ahi, j + k, bhi))
            }
        }
        return sum
    }

    private fun longest(a: IntArray, b: IntArray, b2j: Map<Int, List<Int>>, alo: Int, ahi: Int, blo: Int, bhi: Int): IntArray {
        var besti = alo
        var bestj = blo
        var bestsize = 0
        var j2len = HashMap<Int, Int>()
        for (i in alo until ahi) {
            val newj2len = HashMap<Int, Int>()
            for (j in b2j[a[i]] ?: emptyList()) {
                if (j < blo) continue
                if (j >= bhi) break
                val k = (j2len[j - 1] ?: 0) + 1
                newj2len[j] = k
                if (k > bestsize) { besti = i - k + 1; bestj = j - k + 1; bestsize = k }
            }
            j2len = newj2len
        }
        // Python then extends the match over equal neighbours (junk-aware); with no junk this never changes it, kept
        // for faithfulness
        while (besti > alo && bestj > blo && a[besti - 1] == b[bestj - 1]) { besti--; bestj--; bestsize++ }
        while (besti + bestsize < ahi && bestj + bestsize < bhi && a[besti + bestsize] == b[bestj + bestsize]) bestsize++
        return intArrayOf(besti, bestj, bestsize)
    }
}
