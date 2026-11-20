package com.trnzdeus.reed.sync.words

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Step 46: hears Step 45's landmark clips with the Kotlin speech path (features → onnxruntime 1.28 → greedy reading),
 * the way the app will after the engine switch, and writes testdata/<folder>/landmark-words-ort.tsv in the same form
 * as recognise.py's landmark-words.tsv. RealBookLandmarksTest then re-proves Step 45's numbers with it:
 *
 *   tools/experiment-2/.venv/bin/python -I tools/landmarks/recognise.py <folders>   (with RECOGNISE_DUMP=1)
 *   REED_LANDMARK_KOTLIN=1 ./gradlew :sync-engine:test --tests '*HearClipsWithKotlin*'
 *   REED_LANDMARKS=1 REED_LANDMARK_WORDS=landmark-words-ort.tsv ./gradlew :sync-engine:test --tests '*RealBookLandmarksTest*'
 */
class HearClipsWithKotlin {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }

    @Test
    fun hear() {
        assumeTrue(System.getenv("REED_LANDMARK_KOTLIN") == "1", "only on request")
        val model = OrtScorer.modelDir(root)
        val tokens = Tokens.parse(File(model, "tokens.txt").readText())
        OrtScorer(File(model, "model.int8.onnx")).use { scorer ->
            for (folder in FOLDERS) {
                val dir = File(root, "testdata/$folder")
                val index = File(dir, "landmark-audio.tsv")
                val audio = File(dir, "landmark-audio.s16")
                if (!index.exists() || !audio.exists()) { println("$folder: no landmark-audio, skipped"); continue }
                val began = System.nanoTime()
                val out = StringBuilder("audio_chapter\tclip_start_ms\tclip_end_ms\tword\tword_ms\n")
                java.io.RandomAccessFile(audio, "r").use { raf ->
                    var heardMs = 0L
                    for (line in index.readLines().drop(1).filter { it.isNotBlank() }) {
                        val (ch, start, end, samples, clipFileMs, add) = line.split("\t")
                        val bytes = ByteArray(samples.toInt() * 2)
                        raf.readFully(bytes)
                        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                        val x = FloatArray(samples.toInt()) { b.getShort(it * 2) / 32768f }
                        val words = CtcGreedy.words(scorer.score(Fbank.normalise(Fbank.of(x))), tokens)
                        for (w in words) out.append("$ch\t$start\t$end\t${w.text}\t${clipFileMs.toLong() + w.startMs - add.toLong()}\n")
                        if (words.isEmpty()) out.append("$ch\t$start\t$end\t\t\n")
                        heardMs += end.toLong() - start.toLong()
                    }
                    val secs = (System.nanoTime() - began) / 1e9
                    println("$folder: %.1f min heard in %.0f s (%.0f×)".format(heardMs / 60000.0, secs, heardMs / 1000.0 / secs))
                }
                File(dir, "landmark-words-ort.tsv").writeText(out.toString())
            }
        }
    }

    private operator fun <T> List<T>.component6() = this[5]

    companion object {
        val FOLDERS = listOf("dawnshard-aligner", "jekyll-aligner", "cotw-aligner", "carol-aligner", "pp-aligner-41h")
    }
}
