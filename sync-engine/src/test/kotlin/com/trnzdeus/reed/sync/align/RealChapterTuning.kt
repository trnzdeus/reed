package com.trnzdeus.reed.sync.align

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.test.Test

/**
 * Tunes the aligner on real chapters (not a normal test: does nothing unless REED_TUNING_DIR is set).
 * The folder holds numbers only, exported by the app's EarCheckClips#exportAlignerInput (loudness per 10 ms, each
 * sentence's syllable units and paragraph flag) plus `truth.tsv`, the true sentence starts the ear check measured
 * (tools/earcheck). Prints how many measured starts each setting gets within 0.5 s and 0.1 s, overall and per chapter.
 */
class RealChapterTuning {

    private class Chapter(val index: Int, val startMs: Long, val windowMs: Long, val loudness: FloatArray, val sentences: List<SentenceToAlign<String>>)

    @Test
    fun tune() {
        val dir = System.getenv("REED_TUNING_DIR")?.let(::File) ?: return
        val chapters = File(dir, "chapters.tsv").readLines().drop(1).map { line ->
            val (i, start, _, window) = line.split("\t")
            val bytes = ByteBuffer.wrap(File(dir, "c$i.f32").readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            val loudness = FloatArray(bytes.remaining() / 4) { bytes.getFloat() }
            val sentences = File(dir, "c$i.tsv").readLines().drop(1).map {
                val cols = it.split("\t")
                SentenceToAlign(cols[0], "", cols[2].toBoolean(), cols[1].toDouble())
            }
            Chapter(i.toInt(), start.toLong(), window.toLong(), loudness, sentences)
        }
        // audio chapter → sentence → true start (whole-book ms)
        val truth = File(dir, "truth.tsv").readLines().drop(1).map { it.split("\t") }
            .groupBy({ it[0].toInt() }, { it[1] to it[3].toLong() }).mapValues { it.value.toMap() }

        fun score(label: String, settings: AlignerSettings): Int {
            var n = 0; var half = 0; var tenth = 0
            val perChapter = StringBuilder()
            for (c in chapters) {
                val aligned = PauseRhythmAligner.align(c.loudness, c.sentences, c.windowMs, settings).associate { it.id to c.startMs + it.startMs }
                var ok = 0; var total = 0
                for ((id, trueMs) in truth[c.index].orEmpty()) {
                    val err = abs((aligned[id] ?: continue) - trueMs)
                    total++; if (err <= 500) ok++; if (err <= 100) tenth++
                }
                n += total; half += ok
                perChapter.append(" ${c.index}:$ok/$total")
            }
            println("%-62s %3d/%d (%.1f%%) within 0.5 s, %3d within 0.1 s %s".format(label, half, n, 100.0 * half / n, tenth, perChapter))
            return half
        }

        score("v3", AlignerSettings(4.0, 0.6, 0.6, 1.5, 35.0, 90.0))
        score("defaults", AlignerSettings())
        if (System.getenv("REED_TUNING_GRID") == null) return
        val results = mutableListOf<Pair<Int, String>>()
        for (short in listOf(1.5, 2.0, 2.5, 3.0)) for (length in listOf(2.5, 3.0, 3.5)) for (long in listOf(0.3, 0.6, 1.0))
            for (merge in listOf(1.5, 2.5)) for (sentencePause in listOf(25.0, 35.0, 50.0)) {
                val label = "short $short length $length long $long merge $merge sentence pause $sentencePause"
                results += score(label, AlignerSettings(length, long, short, merge, sentencePause, 90.0)) to label
            }
        println("BEST:"); results.sortedByDescending { it.first }.take(12).forEach { println("  ${it.first}  ${it.second}") }
    }
}
