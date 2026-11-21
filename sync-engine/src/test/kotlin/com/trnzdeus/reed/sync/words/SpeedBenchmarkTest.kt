package com.trnzdeus.reed.sync.words

import com.trnzdeus.reed.sync.align.AlignerSettings
import com.trnzdeus.reed.sync.align.CmuDict
import com.trnzdeus.reed.sync.align.NarratorLearning
import com.trnzdeus.reed.sync.align.Pauses
import com.trnzdeus.reed.sync.align.PauseRhythmAligner
import com.trnzdeus.reed.sync.align.RealChapters
import com.trnzdeus.reed.sync.align.SpokenLength
import com.trnzdeus.reed.sync.landmarks.ClipPlan
import com.trnzdeus.reed.sync.landmarks.LandmarkAlign
import com.trnzdeus.reed.sync.landmarks.LandmarkMatcher
import com.trnzdeus.reed.sync.landmarks.Landmarks
import com.trnzdeus.reed.sync.landmarks.SpokenWords
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.io.RandomAccessFile
import java.lang.management.ManagementFactory
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The Mac speed benchmark (Step 47, CLAUDE.md "Testing on devices", the working rhythm): CPU time per minute of audio
 * for the three jobs of a chapter, on a fixed set (Dawnshard's audio chapter 3 and A Christmas Carol's Stave One):
 * 1. the sync engine (pauses, the aligner with narrator learning, from the saved loudness),
 * 2. landmarks (the clip plan's 15 s pieces → features → onnxruntime → what was heard → match, filter, re-align),
 * 3. the word pass (every 15 s piece → features → onnxruntime → forced alignment).
 * Each is the median of 3 runs of the process's whole CPU time (onnxruntime's threads too). Decoding (MediaCodec) is
 * Android's, so it isn't here: the stage's emulator timing session measures it.
 *
 * Fails when any job is more than 25% slower than its baseline (`src/test/resources/speed-baseline.tsv`, this Mac).
 * `REED_BENCH=1` runs it; `REED_BENCH_RECORD=1` (with it) writes a new baseline (only on purpose, say why in the commit).
 */
class SpeedBenchmarkTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
    private val testdata = File(root, "testdata")
    private val baselineFile = File(root, "sync-engine/src/test/resources/speed-baseline.tsv")
    private val set = listOf("dawnshard-aligner" to 3, "carol-aligner" to 0)

    private val os = ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean
    private fun cpuMs() = os.processCpuTime / 1_000_000

    private fun samples(folder: String, chapter: Int, fromMs: Long, toMs: Long): FloatArray {
        RandomAccessFile(File(testdata, "$folder/audio16k/c$chapter.s16"), "r").use { raf ->
            val total = raf.length() / 2
            val a = (fromMs * 16).coerceAtMost(total)
            val b = (toMs * 16).coerceAtMost(total)
            val bytes = ByteArray(((b - a) * 2).toInt())
            raf.seek(a * 2)
            raf.readFully(bytes)
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            return FloatArray((b - a).toInt()) { bb.getShort(it * 2) / 32768f }
        }
    }

    /** CPU ms per minute of audio for each job, the median of [runs] runs. */
    private fun measure(scorer: OrtScorer, tokens: Tokens, length: SpokenLength, runs: Int = 3): Map<String, Double> {
        val books = set.map { (folder, ch) ->
            val book = RealChapters.load(File(testdata, folder), "truth.tsv", null, length, clauses = true)
            folder to book.chapters.first { it.index == ch }
        }
        val audioMin = books.sumOf { (_, c) -> c.endMs - c.startMs } / 60_000.0
        val times = mapOf("sync" to ArrayList<Long>(), "landmarks" to ArrayList(), "words" to ArrayList())
        val settings = AlignerSettings()
        repeat(runs) {
            for ((folder, c) in books) {
                val chapterMs = c.endMs - c.startMs
                // 1. sync engine
                var t0 = cpuMs()
                val r = PauseRhythmAligner.alignLearning(c.loudness, c.sentences, c.windowMs, settings, prior = NarratorLearning.typical(emptyList()))
                val starts = r.aligned.map { it.startMs }
                times.getValue("sync") += cpuMs() - t0
                // 2. landmarks
                t0 = cpuMs()
                val plan = ClipPlan.plan(chapterMs, starts, c.sentences.map { it.units ?: 0.0 })
                val clips = plan.map { p ->
                    val x = samples(folder, c.index, p.startMs, p.endMs)
                    val heard = CtcGreedy.words(scorer.score(Fbank.normalise(Fbank.of(x))), tokens).flatMap { w ->
                        SpokenWords.heard(w.text).map { LandmarkMatcher.Heard(it, p.startMs + w.startMs) }
                    }
                    Landmarks.Clip(p.startMs, p.endMs, heard)
                }
                val found = Landmarks.find(c.sentences.map { it.text }, starts, Pauses.detect(c.loudness), chapterMs, clips, fileStart = c.windowMs >= 60_000)
                LandmarkAlign.align(c.loudness, c.sentences, c.windowMs, settings, emptyList(), found, null)
                times.getValue("landmarks") += cpuMs() - t0
                // 3. word pass
                t0 = cpuMs()
                val texts = c.sentences.map { it.text }
                for (p in WordPlan.pieces(chapterMs, starts)) {
                    val x = samples(folder, c.index, p.startMs, p.endMs)
                    if (x.isEmpty()) continue
                    WordAligner.align(p, texts, x, scorer.score(Fbank.normalise(Fbank.of(x))), tokens)
                }
                times.getValue("words") += cpuMs() - t0
            }
        }
        // per run: the sum over the set's chapters; then the median run
        return times.mapValues { (_, v) ->
            val perRun = v.chunked(books.size).map { it.sum() }.sorted()
            perRun[perRun.size / 2] / audioMin
        }
    }

    @Test
    fun cpuTimePerMinuteOfAudio() {
        assumeTrue(System.getenv("REED_BENCH") == "1", "only on request")
        val modelDir = OrtScorer.modelDir(root)
        val cmu = CmuDict.pronunciations
        assumeTrue(cmu != null && File(modelDir, "model.int8.onnx").exists() && set.all { File(testdata, "${it.first}/audio16k").isDirectory }, "no model, CMUdict or test audio")
        val tokens = Tokens.parse(File(modelDir, "tokens.txt").readText())
        val now = OrtScorer(File(modelDir, "model.int8.onnx")).use { measure(it, tokens, SpokenLength(cmu!!)) }
        val record = System.getenv("REED_BENCH_RECORD") == "1" || !baselineFile.exists()
        val baseline = if (baselineFile.exists()) baselineFile.readLines().filter { it.isNotBlank() && !it.startsWith("#") }
            .associate { it.split("\t").let { c -> c[0] to c[1].toDouble() } } else emptyMap()
        val report = StringBuilder("== Mac speed benchmark: CPU ms per minute of audio (Dawnshard ch3 + Carol Stave One, median of 3)\n")
        val failures = ArrayList<String>()
        for ((job, ms) in now) {
            val base = baseline[job]
            val change = base?.let { 100.0 * (ms - it) / it }
            report.append("%-10s %8.0f ms/min".format(job, ms))
            if (base != null) report.append("   baseline %.0f, %+.1f%%".format(base, change))
            report.append('\n')
            if (!record && change != null && change > 25.0) failures += "$job is %.1f%% slower than its baseline (%.0f → %.0f ms per minute of audio)".format(change, base, ms)
        }
        println(report)
        File(testdata, "speed-benchmark.txt").writeText(report.toString())
        if (record) {
            baselineFile.parentFile.mkdirs()
            baselineFile.writeText("# job\tCPU ms per minute of audio (SpeedBenchmarkTest; this Mac, M-series, 16 GB)\n" +
                now.entries.joinToString("\n") { "%s\t%.1f".format(it.key, it.value) } + "\n")
            println("Baseline written: $baselineFile")
        }
        kotlin.test.assertTrue(failures.isEmpty(), failures.joinToString("\n"))
    }
}
