package com.trnzdeus.reed.sync.pictures

import com.trnzdeus.reed.sync.words.Scores
import com.trnzdeus.reed.sync.words.Tokens

/**
 * Step 52: CTC forced alignment with OPTIONAL segments (a picture's OCR lines and its caption), a line-for-line port of
 * Experiment 3's `tools/experiment-3/optalign.py` `align` as the rule uses it (no filler, line penalty 0).
 *
 * The same path search as [com.trnzdeus.reed.sync.words.CtcAligner] (blank, piece, blank, piece, …, blank), with one
 * difference: a run of optional segments may be skipped, any of them, by jumping from the blank before a segment (or
 * from the last piece before the run) to the blank before any later segment of the run, or to the blank after the run.
 * Required segments are never skipped, and unlike CtcAligner the path must start at the very beginning (or at a jump
 * target there) and end after the last piece. A segment is "used" when the best path passes through its pieces.
 *
 * Kept exactly as in Python so the Mac tests can compare the two: the scores are summed in double precision (as numpy
 * does after the first frame), ties go to the earliest choice (stay, then one step, then two, then a jump), and a jump
 * wins only when it is strictly better. Words that can't be spelled with the model's pieces are skipped ([Tokens.spell]
 * = Experiment 2's `ctc.tokenize`).
 *
 * Memory: one byte of back-pointer per state per 40 ms frame (a 60 s window with 1,000 pieces ≈ 3 MB).
 */
object OptionalCtcAligner {
    /** Python's NEG. */
    private const val NEG = -1e30

    /** Python's first frame is float32 (numpy keeps lp's type there), so its "impossible" value is NEG as a float. */
    private val NEG_F32 = (-1e30f).toDouble()

    data class Segment(val optional: Boolean, val words: List<String>)

    /**
     * [wordFrames]: word index (in the segment's words, unspellable ones counted) → the frame its first piece starts;
     * [lastFrame]: the segment's last piece frame; [confidence]: the mean log-probability of its pieces on the path.
     */
    data class SegmentResult(val used: Boolean, val wordFrames: Map<Int, Int>, val lastFrame: Int?, val confidence: Float?)

    fun align(s: Scores, tokens: Tokens, segments: List<Segment>, linePenalty: Double = 0.0): List<SegmentResult> {
        val tok = ArrayList<Int>()
        val segOfL = ArrayList<Int>()
        val wordOfL = ArrayList<Int>()
        val firstL = ArrayList<Boolean>()
        for ((si, seg) in segments.withIndex()) {
            for ((wi, w) in seg.words.withIndex()) {
                val tk = tokens.spell(w) ?: continue
                if (tk.isEmpty()) continue
                for ((j, t) in tk.withIndex()) {
                    tok += t; segOfL += si; wordOfL += wi; firstL += (j == 0)
                }
            }
        }
        val l = tok.size
        val t = s.frames
        // Python can't run without pieces or frames; here nothing is used
        if (l == 0 || t == 0) return segments.map { SegmentResult(false, emptyMap(), null, null) }
        val segOf = segOfL.toIntArray()
        val wordOf = wordOfL.toIntArray()
        val first = firstL.toBooleanArray()
        val n = 2 * l + 1
        val v = s.vocab
        val lp = s.lp
        val blank = tokens.blank
        val lab = IntArray(n) { if (it % 2 == 1) tok[(it - 1) / 2] else blank }
        val canSkip = BooleanArray(n) { it >= 3 && it % 2 == 1 && lab[it] != lab[it - 2] }

        // the piece range of each segment that has pieces, in segment order
        val segLo = HashMap<Int, Int>()
        val segHi = HashMap<Int, Int>()
        for (k in 0 until l) {
            val si = segOf[k]
            if (si !in segLo) segLo[si] = k
            segHi[si] = k
        }
        val order = segLo.keys.sorted()
        // runs of consecutive optional segments → jump targets and their sources (in Python's order: argmax picks the
        // first best source)
        val jumps = LinkedHashMap<Int, MutableList<Int>>()
        var i = 0
        while (i < order.size) {
            if (!segments[order[i]].optional) { i++; continue }
            var j = i
            while (j + 1 < order.size && segments[order[j + 1]].optional) j++
            val starts = (i..j).map { 2 * segLo.getValue(order[it]) }
            val after = 2 * segHi.getValue(order[j]) + 2
            val targets = starts.drop(1) + after
            for ((ti, tgt) in targets.withIndex()) {
                val srcs = ArrayList(starts.subList(0, ti + 1))
                if (starts[0] - 1 >= 0) srcs += starts[0] - 1
                jumps.getOrPut(tgt) { ArrayList() }.addAll(srcs)
            }
            i = j + 1
        }
        val enter = DoubleArray(n)
        for (si in order) if (segments[si].optional) enter[2 * segLo.getValue(si) + 1] = linePenalty
        val startOk = BooleanArray(n)
        startOk[0] = true
        startOk[1] = true
        for ((tgt, srcs) in jumps) if (0 in srcs) startOk[tgt] = true

        val tg = jumps.keys.sorted().toIntArray()
        val tgSrcs = Array(tg.size) { jumps.getValue(tg[it]).toIntArray() }
        val jsrc = Array(tg.size) { IntArray(t) }
        val tgIndex = IntArray(n) { -1 }
        for ((x, tgt) in tg.withIndex()) tgIndex[tgt] = x

        var delta = DoubleArray(n) { if (startOk[it]) lp[lab[it]].toDouble() else NEG_F32 }
        var best = DoubleArray(n)
        val back = Array(t) { ByteArray(n) }
        for (f in 1 until t) {
            val row = f * v
            val bk = back[f]
            for (st in 0 until n) {
                var b = delta[st]
                var arg = 0
                val one = (if (st >= 1) delta[st - 1] else NEG) + enter[st]
                if (one > b) { b = one; arg = 1 }
                val two = if (canSkip[st]) delta[st - 2] + enter[st] else NEG
                if (two > b) { b = two; arg = 2 }
                best[st] = b
                bk[st] = arg.toByte()
            }
            for (x in tg.indices) {
                val tgt = tg[x]
                val srcs = tgSrcs[x]
                var m = 0
                for (q in 1 until srcs.size) if (delta[srcs[q]] > delta[srcs[m]]) m = q
                if (delta[srcs[m]] > best[tgt]) {
                    best[tgt] = delta[srcs[m]]
                    bk[tgt] = 3
                    jsrc[x][f] = srcs[m]
                }
            }
            for (st in 0 until n) best[st] += lp[row + lab[st]].toDouble()
            val tmp = delta; delta = best; best = tmp
        }
        // the end: after the last piece, or the blank after it (Python: the first best of all states, others NEG)
        var st = 0
        var bestEnd = Double.NEGATIVE_INFINITY
        for (q in 0 until n) {
            val value = if (q >= n - 2) delta[q] else NEG
            if (value > bestEnd) { bestEnd = value; st = q }
        }
        val used = BooleanArray(segments.size)
        val words = Array(segments.size) { HashMap<Int, Int>() }
        val last = arrayOfNulls<Int>(segments.size)
        val sum = DoubleArray(segments.size)
        val count = IntArray(segments.size)
        for (f in t - 1 downTo 0) {
            if (st % 2 == 1) {
                val k = (st - 1) / 2
                val si = segOf[k]
                used[si] = true
                sum[si] += lp[f * v + lab[st]].toDouble()
                count[si]++
                if (last[si] == null) last[si] = f // walking back: the first piece frame met is the segment's last
                if (first[k]) words[si][wordOf[k]] = f
            }
            when (val a = back[f][st].toInt()) {
                3 -> st = jsrc[tgIndex[st]][f]
                1, 2 -> st -= a
            }
        }
        return segments.indices.map { si ->
            SegmentResult(used[si], words[si], last[si], if (used[si]) (sum[si] / count[si]).toFloat() else null)
        }
    }
}
