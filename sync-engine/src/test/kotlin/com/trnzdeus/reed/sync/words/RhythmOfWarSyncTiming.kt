package com.trnzdeus.reed.sync.words

import com.trnzdeus.reed.sync.align.AlignerSettings
import com.trnzdeus.reed.sync.align.Clauses
import com.trnzdeus.reed.sync.align.CmuDict
import com.trnzdeus.reed.sync.align.LoudnessFrames
import com.trnzdeus.reed.sync.align.NarratorLearning
import com.trnzdeus.reed.sync.align.PauseRhythmAligner
import com.trnzdeus.reed.sync.align.Pauses
import com.trnzdeus.reed.sync.align.SentenceToAlign
import com.trnzdeus.reed.sync.align.SpokenLength
import com.trnzdeus.reed.sync.chapters.SectionCheck
import com.trnzdeus.reed.sync.landmarks.ClipPlan
import com.trnzdeus.reed.sync.landmarks.LandmarkAlign
import com.trnzdeus.reed.sync.landmarks.LandmarkMatcher
import com.trnzdeus.reed.sync.landmarks.Landmarks
import com.trnzdeus.reed.sync.landmarks.SpokenWords
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.lang.management.ManagementFactory
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicLong

/**
 * RW1 (8 Dec 2026, docs/plan-rhythm-of-war.md, docs/results-rw1.md): a full sync of two sample chapters of Rhythm of
 * War on the Mac, for later phone estimates: time and memory per hour of audio. The stages as the app runs them:
 * 1. decode (ffmpeg, 16 kHz mono: the Mac's stand-in for MediaCodec) and loudness every 10 ms ([LoudnessFrames]),
 * 2. the sync engine (pauses, the aligner with narrator learning),
 * 3. landmarks (the clip plan's 15 s pieces heard, matched, filtered, re-aligned),
 * 4. the word pass (every 15 s piece → features → onnxruntime → forced alignment).
 * Wall time and CPU time (the whole process, onnxruntime's threads too) per stage; memory = the test process's resident
 * size, sampled every 100 ms (ffmpeg's own process not counted). Prints numbers only; writes local/rhythm-of-war/
 * rw1-timing.txt. Needs RhythmOfWarSampleExport's local/rhythm-of-war/sample-*.tsv, the model and CMUdict.
 *
 *   ./gradlew :app:testDebugUnitTest --tests '*RhythmOfWarSampleExport*'
 *   export REED_RW1_TIMING=1 && ./gradlew :sync-engine:test --tests '*RhythmOfWarSyncTiming*'
 */
class RhythmOfWarSyncTiming {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
    private val local = File(root, "local/rhythm-of-war")
    private val os = ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean
    private fun cpuMs() = os.processCpuTime / 1_000_000

    private val peakKb = AtomicLong(0)
    private fun rssKb(): Long = runCatching {
        val p = ProcessBuilder("ps", "-o", "rss=", "-p", "${ProcessHandle.current().pid()}").start()
        p.inputStream.bufferedReader().readText().trim().toLong().also { p.waitFor() }
    }.getOrDefault(0)

    @Test
    fun timeTwoChapters() {
        assumeTrue(System.getenv("REED_RW1_TIMING") == "1", "only on request")
        val samples = (local.listFiles { f -> f.name.matches(Regex("sample-\\d+\\.tsv")) } ?: emptyArray()).sortedBy { it.name }
        val modelDir = OrtScorer.modelDir(root)
        val cmu = CmuDict.pronunciations
        assumeTrue(samples.isNotEmpty() && cmu != null && File(modelDir, "model.int8.onnx").exists(), "no samples, CMUdict or model")
        val length = SpokenLength(cmu!!)
        val tokens = Tokens.parse(File(modelDir, "tokens.txt").readText())
        val sampler = Thread {
            while (!Thread.currentThread().isInterrupted) {
                peakKb.accumulateAndGet(rssKb(), ::maxOf)
                try { Thread.sleep(100) } catch (_: InterruptedException) { break }
            }
        }.apply { isDaemon = true; start() }
        val report = StringBuilder("== RW1: full sync of Rhythm of War sample chapters on the Mac (numbers only)\n")
        report.append("start: resident %d MB\n".format(rssKb() / 1024))
        val totals = LinkedHashMap<String, Pair<Long, Long>>() // stage → (wall ms, cpu ms) summed
        val peaks = LinkedHashMap<String, Long>()
        var audioMsTotal = 0L
        for (file in samples) {
            val lines = file.readLines()
            val (start, end, window, path) = lines[0].removePrefix("#").split("\t")
            val startMs = start.toLong()
            val chapterMs = end.toLong() - startMs
            audioMsTotal += chapterMs
            val rows = lines.drop(1).filter { it.isNotBlank() }.map { it.split("\t") }
            val sentences = rows.map { c ->
                val text = c[3]
                SentenceToAlign(c[0], text, c[1].toBoolean(), length.units(text), Clauses.pieces(text) { length.units(it) }, isHeading = c[2].toBoolean())
            }
            val texts = sentences.map { it.text }
            val words = texts.sumOf { t -> t.split(Regex("\\s+")).count { it.isNotEmpty() } }
            fun <T> stage(name: String, block: () -> T): T {
                peakKb.set(rssKb())
                val w0 = System.nanoTime()
                val c0 = cpuMs()
                val r = block()
                val wall = (System.nanoTime() - w0) / 1_000_000
                val cpu = cpuMs() - c0
                val (tw, tc) = totals[name] ?: (0L to 0L)
                totals[name] = (tw + wall) to (tc + cpu)
                peaks[name] = maxOf(peaks[name] ?: 0, peakKb.get())
                report.append("  %-9s wall %6d ms, cpu %6d ms, %6.0f× real time, peak resident %4d MB\n".format(
                    name, wall, cpu, chapterMs.toDouble() / wall.coerceAtLeast(1), peakKb.get() / 1024))
                return r
            }
            report.append("${file.name.removeSuffix(".tsv")}: %.1f min, %d sentences, %d words, %.0f wpm\n".format(
                chapterMs / 60_000.0, sentences.size, words, SectionCheck.check(words, chapterMs).wpm))
            // 1. decode + loudness
            val (pcm, loudness) = stage("decode") {
                val x = decode(File(path), startMs, chapterMs)
                val frames = LoudnessFrames(0, chapterMs * 1000)
                frames.addFloat(x, x.size, 1, Fbank.RATE, 0)
                x to frames.result()
            }
            // 2. the sync engine
            val learned = stage("sync") {
                PauseRhythmAligner.alignLearning(loudness, sentences, window.toLong(), AlignerSettings(), prior = NarratorLearning.typical(emptyList()))
            }
            val starts = learned.aligned.map { it.startMs }
            report.append("  sync: aligner fell back (spread evenly): ${learned.fellBack}; own habits learned: ${learned.own != null}; " +
                "pauses ${learned.pauses?.pauses?.size}, shortest pause ${learned.pauses?.minPauseFrames?.times(10)} ms\n")
            if (learned.fellBack) {
                // diagnosis only (not timed): does it fit with a 60 s first-start window, or without the clause pieces?
                val wide = PauseRhythmAligner.alignLearning(loudness, sentences, 60_000, AlignerSettings(), prior = NarratorLearning.typical(emptyList()))
                val noClauses = PauseRhythmAligner.alignLearning(loudness, sentences.map { it.copy(pieces = null) }, window.toLong(), AlignerSettings(), prior = NarratorLearning.typical(emptyList()))
                val firstFive = learned.aligned.take(5).joinToString { "${it.startMs}" }
                report.append("  diagnosis: 60 s window fell back ${wide.fellBack} (first start ${wide.aligned.firstOrNull()?.startMs} ms); " +
                    "no clause pieces fell back ${noClauses.fellBack}; guessed first starts $firstFive ms\n")
            }
            fun slice(a: Long, b: Long) = pcm.copyOfRange((a * 16).toInt().coerceIn(0, pcm.size), (b * 16).toInt().coerceIn(0, pcm.size))
            OrtScorer(File(modelDir, "model.int8.onnx")).use { scorer ->
                // 3. landmarks
                val outcome = stage("landmarks") {
                    val clips = ClipPlan.plan(chapterMs, starts, sentences.map { it.units ?: 0.0 }).map { p ->
                        val x = slice(p.startMs, p.endMs)
                        val heard = CtcGreedy.words(scorer.score(Fbank.normalise(Fbank.of(x))), tokens).flatMap { w ->
                            SpokenWords.heard(w.text).map { LandmarkMatcher.Heard(it, p.startMs + w.startMs) }
                        }
                        Landmarks.Clip(p.startMs, p.endMs, heard)
                    }
                    val found = Landmarks.find(texts, starts, Pauses.detect(loudness), chapterMs, clips, fileStart = window.toLong() >= 60_000)
                    found to LandmarkAlign.align(loudness, sentences, window.toLong(), AlignerSettings(), emptyList(), found, learned.used)
                }
                val (found, aligned) = outcome
                // as the app: the word pass's text windows come from the starts after the landmark pass
                val wordStarts = aligned.learned?.aligned?.map { it.startMs } ?: starts
                val moved = starts.indices.count { kotlin.math.abs(starts[it] - wordStarts[it]) > 500 }
                report.append("  landmarks: %d kept, %d rejected, %s; %d of %d sentence starts moved > 0.5 s\n".format(
                    found.kept.size, found.rejected.size, aligned.how, moved, starts.size))
                // 4. the word pass
                val timed = stage("words") {
                    var n = 0
                    for (p in WordPlan.pieces(chapterMs, wordStarts)) {
                        val x = slice(p.startMs, p.endMs)
                        if (x.isEmpty()) continue
                        n += WordAligner.merge(WordAligner.align(p, texts, x, scorer.score(Fbank.normalise(Fbank.of(x))), tokens).words)
                            .count { it.startMs in p.keepFromMs until p.keepToMs }
                    }
                    n
                }
                report.append("  words timed: %d of %d (%.1f%%)\n".format(timed, words, 100.0 * timed / words.coerceAtLeast(1)))
            }
        }
        sampler.interrupt()
        val hours = audioMsTotal / 3_600_000.0
        report.append("== per hour of audio (%.2f h in all)\n".format(hours))
        var wallSum = 0L
        var cpuSum = 0L
        for ((name, t) in totals) {
            wallSum += t.first
            cpuSum += t.second
            report.append("  %-9s wall %6.1f s/h, cpu %6.1f s/h, peak resident %4d MB\n".format(name, t.first / 1000.0 / hours, t.second / 1000.0 / hours, (peaks[name] ?: 0) / 1024))
        }
        report.append("  %-9s wall %6.1f s/h, cpu %6.1f s/h (%.0f× real time)\n".format("all", wallSum / 1000.0 / hours, cpuSum / 1000.0 / hours, audioMsTotal.toDouble() / wallSum))
        println(report)
        local.resolve("rw1-timing.txt").writeText(report.toString())
    }

    /**
     * Diagnosis (RW1): the sentence sync alone (decode, loudness, the aligner with narrator learning, the habits of the
     * chapters before it as the prior, as the app) on every audio chapter RhythmOfWarSampleExport wrote with REED_RW1_ALL=1.
     * Which chapters' aligner finds no placement and spreads the sentences evenly (a "guess": SYNC UNSURE until the
     * landmark pass). Writes local/rhythm-of-war/rw1-every-chapter.tsv (numbers only).
     */
    @Test
    fun everyChapter() {
        assumeTrue(System.getenv("REED_RW1_TIMING") == "1", "only on request")
        val files = (File(local, "all").listFiles { f -> f.name.endsWith(".tsv") } ?: emptyArray()).sortedBy { it.name }
        val cmu = CmuDict.pronunciations
        assumeTrue(files.isNotEmpty() && cmu != null, "no exported chapters or CMUdict")
        val length = SpokenLength(cmu!!)
        val habits = ArrayList<com.trnzdeus.reed.sync.align.NarratorHabits>()
        val out = StringBuilder("audio\tminutes\tsentences\twords\twpm\tpauses\tfell_back\tlearned\talign_ms\n")
        var fell = 0
        val fellIn = ArrayList<Int>()
        val began = System.nanoTime()
        for (file in files) {
            val lines = file.readLines()
            val (start, end, window, path) = lines[0].removePrefix("#").split("\t")
            val chapterMs = end.toLong() - start.toLong()
            val sentences = lines.drop(1).filter { it.isNotBlank() }.map { it.split("\t") }.map { c ->
                SentenceToAlign(c[0], c[3], c[1].toBoolean(), length.units(c[3]), Clauses.pieces(c[3]) { length.units(it) }, isHeading = c[2].toBoolean())
            }
            val words = sentences.sumOf { s -> s.text.split(Regex("\\s+")).count { it.isNotEmpty() } }
            val x = decode(File(path), start.toLong(), chapterMs)
            val frames = LoudnessFrames(0, chapterMs * 1000).apply { addFloat(x, x.size, 1, Fbank.RATE, 0) }.result()
            val t0 = System.nanoTime()
            val r = PauseRhythmAligner.alignLearning(frames, sentences, window.toLong(), AlignerSettings(), prior = NarratorLearning.typical(habits))
            val ms = (System.nanoTime() - t0) / 1_000_000
            r.own?.let { habits += it }
            if (r.fellBack) fell++
            val n = file.name.removePrefix("a").removeSuffix(".tsv").toInt()
            if (r.fellBack) fellIn += n
            out.append("$n\t%.1f\t${sentences.size}\t$words\t%.0f\t${r.pauses?.pauses?.size}\t${r.fellBack}\t${r.own != null}\t$ms\n".format(
                chapterMs / 60_000.0, SectionCheck.check(words, chapterMs).wpm))
        }
        File(local, "rw1-every-chapter.tsv").writeText(out.toString())
        println("rhythm-of-war: ${files.size} chapters synced (sentences only) in %.0f s; aligner fell back (guess) in $fell".format((System.nanoTime() - began) / 1e9))
        // RW5: since the wider-beam retry only the tracks this export (RW1's pairing, before listening and RW4) gives the
        // wrong text may guess: three interludes' text for one track. Before RW5 also 5, 15, 45, 90, 92, 106, 126 and 136.
        val wronglyPaired = setOf(23, 51, 82, 110)
        org.junit.jupiter.api.Assertions.assertEquals(emptyList<Int>(), fellIn.filter { it !in wronglyPaired },
            "Rhythm of War: rightly paired chapters whose aligner guessed")
    }

    /**
     * RW5 (8 Dec 2026, docs/results-rw5.md): the sentence aligner alone on the audio chapters named in REED_RW5 (e.g.
     * "5,15,45"), with the pause counts, whether it still guesses, and its time. Writes local/rhythm-of-war/rw5-diagnosis.txt.
     */
    @Test
    fun diagnoseGuesses() {
        assumeTrue(System.getenv("REED_RW5") != null, "only on request")
        val only = System.getenv("REED_RW5").split(",").mapNotNull { it.trim().toIntOrNull() }.toSet()
        val cmu = CmuDict.pronunciations
        assumeTrue(cmu != null, "no CMUdict")
        val length = SpokenLength(cmu!!)
        val out = StringBuilder()
        for (n in only.sorted()) {
            val file = File(local, "all/a%03d.tsv".format(n))
            if (!file.exists()) continue
            val lines = file.readLines()
            val (start, end, window, path) = lines[0].removePrefix("#").split("\t")
            val chapterMs = end.toLong() - start.toLong()
            val sentences = lines.drop(1).filter { it.isNotBlank() }.map { it.split("\t") }.map { c ->
                SentenceToAlign(c[0], c[3], c[1].toBoolean(), length.units(c[3]), Clauses.pieces(c[3]) { length.units(it) }, isHeading = c[2].toBoolean())
            }
            val pieces = sentences.sumOf { it.pieces?.size?.coerceAtLeast(1) ?: 1 }
            val x = decode(File(path), start.toLong(), chapterMs)
            val frames = LoudnessFrames(0, chapterMs * 1000).apply { addFloat(x, x.size, 1, Fbank.RATE, 0) }.result()
            val map = Pauses.detect(frames)
            out.append("track $n: ${sentences.size} sentences, $pieces pieces, ${map.pauses.size} pauses, ${map.candidates.size} candidates, " +
                "first speech ${map.firstSpeech}, last ${map.lastSpeechEnd}, headings ${sentences.count { it.isHeading }}, paragraphs ${sentences.count { it.endsParagraph }}\n")
            val t0 = System.nanoTime()
            val r = PauseRhythmAligner.alignLearning(frames, sentences, window.toLong(), AlignerSettings(), prior = NarratorLearning.typical(emptyList()))
            out.append("  fellBack ${r.fellBack}, learned ${r.own != null}, %d ms\n".format((System.nanoTime() - t0) / 1_000_000))
        }
        println(out)
        File(local, "rw5-diagnosis.txt").writeText(out.toString())
    }

    /** [ms] of audio from [startMs] of [file], 16 kHz mono floats (ffmpeg; Mac tests only). */
    private fun decode(file: File, startMs: Long, ms: Long): FloatArray {
        val p = ProcessBuilder("ffmpeg", "-v", "error", "-ss", "%.3f".format(startMs / 1000.0), "-t", "%.3f".format(ms / 1000.0),
            "-i", file.path, "-ac", "1", "-ar", "${Fbank.RATE}", "-f", "s16le", "-").redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val bytes = p.inputStream.readBytes()
        check(p.waitFor() == 0) { "ffmpeg failed" }
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(bytes.size / 2) { bb.getShort(it * 2) / 32768f }
    }
}
