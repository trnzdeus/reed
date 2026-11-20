package com.trnzdeus.reed.sync.words

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Step 46's check of the Kotlin speech path against Python (tools/words/reference.py) on Experiment 2's 40 clips:
 * the features, the model's scores, the forced alignment and the model's own reading (sherpa-onnx's result).
 * Needs the local files (testdata/words-ref, tools/experiment-2/work/bench/clips, the model); skipped without them.
 */
class SpeechReferenceTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
    private val ref = File(root, "testdata/words-ref")
    private val clips = File(root, "tools/experiment-2/work/bench/clips")
    private val model = OrtScorer.modelDir(root)

    private fun ids(): List<String> {
        assumeTrue(ref.isDirectory && clips.isDirectory && File(model, "model.int8.onnx").exists(), "local speech files missing")
        return ref.listFiles()!!.filter { it.name.endsWith(".fb") }.map { it.name.removeSuffix(".fb") }.sorted()
    }

    @Test
    fun featuresMatchPython() {
        var worst = 0f
        for (id in ids()) {
            val mine = Fbank.of(wav(File(clips, "$id.wav")))
            val (rows, cols, theirs) = matrix(File(ref, "$id.fb"))
            assertEquals(rows, mine.frames, id)
            assertEquals(cols, Fbank.BINS)
            for (i in theirs.indices) worst = maxOf(worst, abs(theirs[i] - mine.data[i]))
        }
        println("features: largest difference from Python $worst")
        assertTrue(worst < 1e-3f, "features differ by $worst")
    }

    @Test
    fun scoresAlignmentAndReadingMatchPython() {
        val tokens = Tokens.parse(File(model, "tokens.txt").readText())
        var worstLp = 0f
        var worstAny = 0f
        var framesSame = 0
        var framesAll = 0
        var vitSame = 0
        var vitAll = 0
        var wordsSame = 0
        var wordsAll = 0
        var timesSame = 0
        OrtScorer(File(model, "model.int8.onnx")).use { scorer ->
            for (id in ids()) {
                val s = scorer.score(Fbank.normalise(Fbank.of(wav(File(clips, "$id.wav")))))
                val (rows, cols, theirs) = matrix(File(ref, "$id.lp"))
                assertEquals(rows, s.frames, id)
                assertEquals(cols, s.vocab, id)
                // only scores that matter (a probability above 1 in 10,000): far below that, the log can swing wildly
                // between builds while nothing changes
                for (i in theirs.indices) if (maxOf(theirs[i], s.lp[i]) > -9.2f) worstLp = maxOf(worstLp, abs(theirs[i] - s.lp[i]))
                for (i in theirs.indices) worstAny = maxOf(worstAny, abs(theirs[i] - s.lp[i]))
                for (f in 0 until s.frames) {
                    var a = 0; var b = 0
                    for (v in 1 until s.vocab) { if (theirs[f * s.vocab + v] > theirs[f * s.vocab + a]) a = v; if (s.lp[f * s.vocab + v] > s.lp[f * s.vocab + b]) b = v }
                    framesAll++; if (a == b) framesSame++
                }
                // forced alignment with Experiment 2's tokens
                val tok = File(clips.parentFile, "ctc/$id.tok").readLines()
                val blank = tok[0].trim().toInt()
                val rowsT = tok.drop(1).filter { it.isNotBlank() }.map { it.trim().split(" ") }
                val got = CtcAligner.firstFrames(s, rowsT.map { it[0].toInt() }.toIntArray(), rowsT.map { it[1].toInt() }.toIntArray(),
                    rowsT.map { it[2] == "1" }.toBooleanArray(), blank)
                val want = File(ref, "$id.vit").readLines().filter { it.isNotBlank() }.associate { l -> l.split(" ").let { it[0].toInt() to it[1].toInt() } }
                vitAll += want.size
                vitSame += want.count { (w, f) -> got[w] == f }
                // the model's own reading vs sherpa-onnx's
                val heard = CtcGreedy.words(s, tokens)
                // for the phone's spike (SpeechSpikeRun): the best piece of every frame and the words, on the Mac
                val best = IntArray(s.frames) { f -> var b = 0; for (v in 1 until s.vocab) if (s.lp[f * s.vocab + v] > s.lp[f * s.vocab + b]) b = v; b }
                File(ref, "$id.jvm").writeText("${best.joinToString(",")}\t${heard.joinToString(" ") { "${it.text}@${it.startMs}" }}\n")
                val sherpa = sherpaWords(File(ref, "$id.sherpa"))
                wordsAll += maxOf(heard.size, sherpa.size)
                val pairs = lcs(heard.map { it.text }, sherpa.map { it.text })
                wordsSame += pairs.size
                timesSame += pairs.count { (i, j) -> heard[i].startMs == sherpa[j].startMs }
            }
        }
        println("scores: largest difference from Python $worstLp (where it matters; anywhere $worstAny); best piece the same in $framesSame of $framesAll frames")
        println("alignment: $vitSame of $vitAll word starts on the same frame as Python")
        println("reading: $wordsSame of $wordsAll words the same as sherpa-onnx (same place), $timesSame with the same time")
        // Bars on what comes out, not on raw scores: Python's onnxruntime (1.32) and the app's (1.28) compute the int8
        // model slightly differently, so a piece's peak can move by one 40 ms frame (measured 20 Nov: 99.3% of frames
        // pick the same piece, 98.6% of word starts on the same frame, 99.0% of words the same as sherpa-onnx's own)
        assertTrue(framesSame >= framesAll * 0.99, "best piece the same in only $framesSame of $framesAll frames")
        assertTrue(vitSame >= vitAll * 0.98, "alignment differs: $vitSame of $vitAll")
        assertTrue(wordsSame >= wordsAll * 0.98, "reading differs from sherpa-onnx: $wordsSame of $wordsAll")
    }

    /** Pairs (i, j) of a longest common subsequence of two word lists. */
    private fun lcs(a: List<String>, b: List<String>): List<Pair<Int, Int>> {
        val d = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.indices.reversed()) for (j in b.indices.reversed())
            d[i][j] = if (a[i] == b[j]) d[i + 1][j + 1] + 1 else maxOf(d[i + 1][j], d[i][j + 1])
        val out = ArrayList<Pair<Int, Int>>()
        var i = 0; var j = 0
        while (i < a.size && j < b.size) {
            if (a[i] == b[j]) { out += i to j; i++; j++ } else if (d[i + 1][j] >= d[i][j + 1]) i++ else j++
        }
        return out
    }

    private fun sherpaWords(f: File): List<Heard> {
        val out = ArrayList<Heard>()
        val word = StringBuilder()
        var start = 0L
        for (line in f.readLines().filter { it.isNotEmpty() }) {
            val (piece, secs) = line.split('\t')
            val ms = Math.round(secs.toDouble() * 1000)
            if (piece.startsWith(" ") || piece.startsWith(Tokens.WORD_START)) {
                if (word.isNotEmpty()) out += Heard(word.toString(), start)
                word.setLength(0); word.append(piece.trimStart(' ', '▁')); start = ms
            } else {
                if (word.isEmpty()) start = ms
                word.append(piece)
            }
        }
        if (word.isNotEmpty()) out += Heard(word.toString(), start)
        return out
    }

    companion object {
        fun matrix(f: File): Triple<Int, Int, FloatArray> {
            val b = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            val rows = b.int
            val cols = b.int
            val data = FloatArray(rows * cols)
            b.asFloatBuffer().get(data)
            return Triple(rows, cols, data)
        }

        /** A 16-bit PCM WAV file → samples (−1..1). */
        fun wav(f: File): FloatArray {
            val b = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            var pos = 12
            while (pos + 8 <= b.limit()) {
                val id = String(ByteArray(4) { b.get(pos + it) }, Charsets.US_ASCII)
                val size = b.getInt(pos + 4)
                if (id == "data") {
                    return FloatArray(size / 2) { b.getShort(pos + 8 + it * 2) / 32768f }
                }
                pos += 8 + size + (size and 1)
            }
            error("no data in ${f.name}")
        }
    }
}
