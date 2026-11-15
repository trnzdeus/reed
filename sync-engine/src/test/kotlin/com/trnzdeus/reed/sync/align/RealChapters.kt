package com.trnzdeus.reed.sync.align

import com.trnzdeus.reed.sync.timing.SweepTiming
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Real chapters exported from the app (EarCheckClips#exportAlignerInput: loudness, and per sentence its units, paragraph
 * flag and, since Step 40, its text) plus measured truth: `truth.tsv` (true sentence starts) and optionally `words.tsv`
 * (word starts heard by Whisper inside sentences). Shared by [RealChapterTuning], [RealBookAlignmentTest] and
 * [PhonemeStudy].
 */
internal class RealChapters(
    val chapters: List<Chapter>,
    private val truth: Map<Int, Map<String, Long>>,
    /** audio chapter → sentence → [(character where the word starts, true ms)] */
    val words: Map<Int, Map<String, List<Pair<Int, Long>>>> = emptyMap(),
) {
    class Chapter(val index: Int, val startMs: Long, val endMs: Long, val windowMs: Long, val loudness: FloatArray, val sentences: List<SentenceToAlign<String>>)

    class Score(val within: Int, val tenth: Int, val total: Int, val perChapter: String, val medianGapMs: Long) {
        val percent: Double get() = 100.0 * within / total
    }

    /** Every chapter aligned: chapter → its sentences' starts (whole-book ms), in order. */
    fun align(settings: AlignerSettings = AlignerSettings()): Map<Int, List<Long>> =
        chapters.associate { c -> c.index to PauseRhythmAligner.align(c.loudness, c.sentences, c.windowMs, settings).map { c.startMs + it.startMs } }

    /** How many measured starts [settings] gets within 0.5 s (and 0.1 s), overall and per chapter, and the median gap. */
    fun score(settings: AlignerSettings = AlignerSettings(), aligned: Map<Int, List<Long>> = align(settings)): Score {
        var n = 0; var half = 0; var tenth = 0
        val gaps = mutableListOf<Long>()
        val perChapter = StringBuilder()
        for (c in chapters) {
            val starts = c.sentences.map { it.id }.zip(aligned.getValue(c.index)).toMap()
            var ok = 0; var total = 0
            for ((id, trueMs) in truth[c.index].orEmpty()) {
                val err = abs((starts[id] ?: continue) - trueMs)
                gaps += err
                total++; if (err <= 500) ok++; if (err <= 100) tenth++
            }
            n += total; half += ok
            perChapter.append(" ${c.index}:$ok/$total")
        }
        return Score(half, tenth, n, perChapter.toString(), median(gaps))
    }

    /**
     * How far the sweep's word starts are from the heard ones (ms; every measured word except a sentence's first).
     * [following]: the sweep spread over the aligner's own sentence spans ([aligned]), what the reader sees.
     * [shape]: only the sweep's shape inside the sentence, pinned to the first and last heard word of the sentence, so
     * wrong sentence starts and the pause at the end don't count.
     */
    class WordErrors(val following: List<Long>, val shape: List<Long>)

    fun wordErrors(aligned: Map<Int, List<Long>>, length: SpokenLength?): WordErrors {
        val following = mutableListOf<Long>()
        val shape = mutableListOf<Long>()
        for (c in chapters) {
            val starts = aligned.getValue(c.index)
            val heardIn = words[c.index] ?: continue
            for ((k, s) in c.sentences.withIndex()) {
                val heard = heardIn[s.id]?.sortedBy { it.first } ?: continue
                val timing = SweepTiming.of(s.text, length)
                val firstChar = s.text.indexOfFirst { it.isLetterOrDigit() }
                val spanEnd = if (k + 1 < starts.size) starts[k + 1] else c.endMs
                val span = spanEnd - starts[k]
                for ((char, trueMs) in heard) {
                    if (char <= firstChar) continue
                    following += abs(starts[k] + timing.startMsOf(char, span) - trueMs)
                }
                if (heard.size >= 3) {
                    // Where each word sits in the sweep (any span works: it's linear), pinned to the first and last heard
                    val at = { char: Int -> timing.startMsOf(char, 1_000_000L).toDouble() }
                    val (c0, t0) = heard.first(); val (cL, tL) = heard.last()
                    val width = at(cL) - at(c0)
                    if (width <= 0.0) continue
                    for ((char, trueMs) in heard.subList(1, heard.size - 1)) {
                        val predicted = t0 + (at(char) - at(c0)) / width * (tL - t0)
                        shape += abs(predicted - trueMs).toLong()
                    }
                }
            }
        }
        return WordErrors(following, shape)
    }

    companion object {
        fun median(values: List<Long>): Long = if (values.isEmpty()) -1 else values.sorted()[values.size / 2]

        /**
         * @param truthFile the measured sentence starts to score against (`truth.tsv`, or a held-out set)
         * @param wordsFile the heard word starts, if any
         * @param length how sentence lengths are estimated from their text; null = the exported syllable units
         */
        fun load(dir: File, truthFile: String = "truth.tsv", wordsFile: String? = null, length: SpokenLength? = null): RealChapters {
            val chapters = File(dir, "chapters.tsv").readLines().drop(1).map { line ->
                val (i, start, end, window) = line.split("\t")
                val bytes = ByteBuffer.wrap(File(dir, "c$i.f32").readBytes()).order(ByteOrder.LITTLE_ENDIAN)
                val loudness = FloatArray(bytes.remaining() / 4) { bytes.getFloat() }
                val sentences = File(dir, "c$i.tsv").readLines().drop(1).map {
                    val cols = it.split("\t")
                    val text = cols.getOrElse(3) { "" }
                    require(length == null || text.isNotEmpty()) { "c$i.tsv has no text column (export it again; Step 40)" }
                    SentenceToAlign(cols[0], text, cols[2].toBoolean(), length?.units(text) ?: cols[1].toDouble())
                }
                Chapter(i.toInt(), start.toLong(), end.toLong(), window.toLong(), loudness, sentences)
            }
            // audio chapter → sentence → true start (whole-book ms)
            val truth = File(dir, truthFile).readLines().drop(1).map { it.split("\t") }
                .groupBy({ it[0].toInt() }, { it[1] to it[3].toLong() }).mapValues { it.value.toMap() }
            val words = wordsFile?.let { File(dir, it) }?.takeIf(File::exists)?.readLines()?.drop(1)?.map { it.split("\t") }
                ?.groupBy { it[0].toInt() }
                ?.mapValues { (_, rows) -> rows.groupBy({ it[1] }, { it[2].toInt() to it[3].toLong() }) }
                .orEmpty()
            return RealChapters(chapters, truth, words)
        }
    }
}
