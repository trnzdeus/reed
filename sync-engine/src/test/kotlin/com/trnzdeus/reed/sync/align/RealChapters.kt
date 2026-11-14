package com.trnzdeus.reed.sync.align

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Real chapters exported from the app (EarCheckClips#exportAlignerInput: numbers only, no words and no sound) plus
 * `truth.tsv`, the measured true sentence starts. Shared by [RealChapterTuning] and [RealBookAlignmentTest].
 */
internal class RealChapters(val chapters: List<Chapter>, private val truth: Map<Int, Map<String, Long>>) {
    class Chapter(val index: Int, val startMs: Long, val windowMs: Long, val loudness: FloatArray, val sentences: List<SentenceToAlign<String>>)

    class Score(val within: Int, val tenth: Int, val total: Int, val perChapter: String) {
        val percent: Double get() = 100.0 * within / total
    }

    /** How many measured starts [settings] gets within 0.5 s (and 0.1 s), overall and per chapter. */
    fun score(settings: AlignerSettings = AlignerSettings()): Score {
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
        return Score(half, tenth, n, perChapter.toString())
    }

    companion object {
        fun load(dir: File): RealChapters {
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
            return RealChapters(chapters, truth)
        }
    }
}
