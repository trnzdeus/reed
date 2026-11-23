package com.trnzdeus.reed.sync.words

/**
 * The speech model's output (Step 46): for every 40 ms of sound ([FRAME_MS]), a log-probability for each word-piece
 * and for "blank" (nothing new). [frames] rows of [vocab] values, row by row.
 */
class Scores(val frames: Int, val vocab: Int, val lp: FloatArray) {
    companion object {
        /** 10 ms features, made 4× coarser inside the model. */
        const val FRAME_MS = 40
    }
}

/** Something that runs the speech model (onnxruntime in the app and in the Mac tests); sync-engine never sees it. */
fun interface CtcScorer {
    fun score(normalisedFeatures: Fbank.Features): Scores
}

/** The model's word-pieces (tokens.txt: "piece index" per line; "▁" starts a word; "<blk>" is blank). */
class Tokens(private val symbols: List<String>, val blank: Int) {
    private val index = symbols.withIndex().associate { it.value to it.index }
    private val longest = symbols.maxOf { it.length }

    fun symbol(i: Int) = symbols[i]
    val size get() = symbols.size

    /** The longest-match pieces of one word ("▁" + word); null if it can't be spelled (Experiment 2's rule). */
    fun spell(word: String): IntArray? {
        val s = WORD_START + word
        val out = ArrayList<Int>()
        var i = 0
        while (i < s.length) {
            var found = -1
            var j = minOf(s.length, i + longest)
            while (j > i) {
                val id = index[s.substring(i, j)]
                if (id != null) { found = id; break }
                j--
            }
            if (found < 0) return null
            out += found
            i = j
        }
        return out.toIntArray()
    }

    companion object {
        const val WORD_START = "▁"

        fun parse(text: String): Tokens {
            val pairs = text.lineSequence().filter { it.isNotBlank() }.map { line ->
                val cut = line.lastIndexOf(' ')
                line.substring(0, cut) to line.substring(cut + 1).trim().toInt()
            }.toList()
            val symbols = Array(pairs.maxOf { it.second } + 1) { "" }
            for ((sym, i) in pairs) symbols[i] = sym
            val blank = pairs.first { it.first == "<blk>" }.second
            return Tokens(symbols.toList(), blank)
        }
    }
}

/** A word heard by greedy decoding, and when it started (ms from the piece's start). */
data class Heard(val text: String, val startMs: Long)

object CtcGreedy {
    /**
     * The model's own reading of the sound (what sherpa-onnx returns for this model): the best piece each frame,
     * repeats merged, blanks dropped; a word starts at a piece beginning with "▁", at that piece's first frame.
     */
    fun words(s: Scores, tokens: Tokens): List<Heard> {
        val out = ArrayList<Heard>()
        val word = StringBuilder()
        var wordStart = 0L
        var prev = -1
        for (t in 0 until s.frames) {
            var best = 0
            var bestLp = Float.NEGATIVE_INFINITY
            val row = t * s.vocab
            for (v in 0 until s.vocab) if (s.lp[row + v] > bestLp) { bestLp = s.lp[row + v]; best = v }
            if (best != prev && best != tokens.blank) {
                val piece = tokens.symbol(best)
                if (piece.startsWith(Tokens.WORD_START)) {
                    if (word.isNotEmpty()) out += Heard(word.toString(), wordStart)
                    word.setLength(0)
                    word.append(piece.removePrefix(Tokens.WORD_START))
                    wordStart = t.toLong() * Scores.FRAME_MS
                } else {
                    if (word.isEmpty()) wordStart = t.toLong() * Scores.FRAME_MS
                    word.append(piece)
                }
            }
            prev = best
        }
        if (word.isNotEmpty()) out += Heard(word.toString(), wordStart)
        return out
    }
}

/**
 * CTC forced alignment (Experiment 2, moved from its bench): the best path through the scores that spells the known
 * pieces in order, free to start before any word and to stop after any word (the text given is a little longer than
 * what is heard). Returns word index → the frame its first piece starts.
 */
object CtcAligner {
    private const val NEG = -1e30f

    fun firstFrames(s: Scores, tokens: IntArray, wordOf: IntArray, first: BooleanArray, blank: Int): Map<Int, Int> =
        align(s, tokens, wordOf, first, blank).mapValues { it.value.frame }

    /**
     * Step 47: where a word starts ([frame]) and how sure the model is of it ([confidence]: the mean log-probability of
     * the word's own pieces on the frames the best path gives them; 0 = certain, more negative = less sure).
     */
    data class Aligned(val frame: Int, val confidence: Float)

    /** [firstFrames] with each word's [Aligned.confidence]. */
    fun align(s: Scores, tokens: IntArray, wordOf: IntArray, first: BooleanArray, blank: Int): Map<Int, Aligned> {
        val l = tokens.size
        if (l == 0 || s.frames == 0) return emptyMap()
        val n = 2 * l + 1
        val v = s.vocab
        val lp = s.lp
        val lab = IntArray(n) { if (it % 2 == 1) tokens[(it - 1) / 2] else blank }
        val canSkip = BooleanArray(n) { it >= 3 && it % 2 == 1 && lab[it] != lab[it - 2] }
        val startOk = BooleanArray(n)
        for (k in 0 until l) if (first[k]) { startOk[2 * k] = true; startOk[2 * k + 1] = true }
        startOk[n - 1] = true
        var delta = FloatArray(n) { if (startOk[it]) lp[lab[it]] else NEG }
        var next = FloatArray(n)
        val back = Array(s.frames) { ByteArray(n) }
        for (f in 1 until s.frames) {
            val row = f * v
            for (i in 0 until n) {
                var best = delta[i]
                var arg = 0
                if (i >= 1 && delta[i - 1] > best) { best = delta[i - 1]; arg = 1 }
                if (canSkip[i] && delta[i - 2] > best) { best = delta[i - 2]; arg = 2 }
                next[i] = best + lp[row + lab[i]]
                back[f][i] = arg.toByte()
            }
            val tmp = delta; delta = next; next = tmp
        }
        val endOk = BooleanArray(n)
        for (k in 0 until l) if (k == l - 1 || first[k + 1]) { endOk[2 * k + 1] = true; endOk[2 * k + 2] = true }
        var st = -1
        var bestEnd = NEG
        for (i in 0 until n) if (endOk[i] && (st < 0 || delta[i] > bestEnd)) { bestEnd = delta[i]; st = i }
        val firstFrame = HashMap<Int, Int>()
        val sum = HashMap<Int, Float>()
        val count = HashMap<Int, Int>()
        for (f in s.frames - 1 downTo 0) {
            if (st % 2 == 1) {
                val k = (st - 1) / 2
                val w = wordOf[k]
                sum[w] = (sum[w] ?: 0f) + lp[f * v + lab[st]]
                count[w] = (count[w] ?: 0) + 1
                if (first[k]) firstFrame[w] = f
            }
            val a = back[f][st].toInt()
            if (a == 1 || a == 2) st -= a
        }
        return firstFrame.mapValues { (w, f) -> Aligned(f, sum.getValue(w) / count.getValue(w)) }
    }
}
