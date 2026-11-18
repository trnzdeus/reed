package com.trnzdeus.reed.speechbench

/**
 * CTC forced alignment (Experiment 2): the best path through the model's scores that spells the known tokens in order,
 * free to start before any word and stop after any word. The same maths as tools/experiment-2/ctc.py.
 * lp: T frames × V scores (log-probabilities), row by row. Returns word index -> first frame of its first token.
 */
object Viterbi {
    private const val NEG = -1e30f

    fun firstFrames(lp: FloatArray, t: Int, v: Int, tokens: IntArray, wordOf: IntArray, first: BooleanArray, blank: Int): Map<Int, Int> {
        val l = tokens.size
        val s = 2 * l + 1
        val lab = IntArray(s) { if (it % 2 == 1) tokens[(it - 1) / 2] else blank }
        val canSkip = BooleanArray(s) { it >= 3 && it % 2 == 1 && lab[it] != lab[it - 2] }
        val startOk = BooleanArray(s)
        for (k in 0 until l) if (first[k]) { startOk[2 * k] = true; startOk[2 * k + 1] = true }
        startOk[s - 1] = true
        var delta = FloatArray(s) { if (startOk[it]) lp[lab[it]] else NEG }
        var next = FloatArray(s)
        val back = Array(t) { ByteArray(s) }
        for (f in 1 until t) {
            val row = f * v
            for (i in 0 until s) {
                var best = delta[i]
                var arg = 0
                if (i >= 1 && delta[i - 1] > best) { best = delta[i - 1]; arg = 1 }
                if (canSkip[i] && delta[i - 2] > best) { best = delta[i - 2]; arg = 2 }
                next[i] = best + lp[row + lab[i]]
                back[f][i] = arg.toByte()
            }
            val tmp = delta; delta = next; next = tmp
        }
        val endOk = BooleanArray(s)
        for (k in 0 until l) if (k == l - 1 || first[k + 1]) { endOk[2 * k + 1] = true; endOk[2 * k + 2] = true }
        var st = -1
        var bestEnd = NEG
        for (i in 0 until s) if (endOk[i] && (st < 0 || delta[i] > bestEnd)) { bestEnd = delta[i]; st = i }
        val out = HashMap<Int, Int>()
        for (f in t - 1 downTo 0) {
            if (st % 2 == 1) {
                val k = (st - 1) / 2
                if (first[k]) out[wordOf[k]] = f
            }
            val a = back[f][st].toInt()
            if (a == 1 || a == 2) st -= a
        }
        return out
    }
}
