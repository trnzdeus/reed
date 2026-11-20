package com.trnzdeus.reed.audio

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.trnzdeus.reed.speech.ModelSpeech
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Step 46's spike (docs/results-words.md): the speech model through onnxruntime on the phone, on Experiment 2's clips
 * pushed to /data/local/tmp/words-spike/ (read through the shell; nothing of Reed's is touched). Writes, per clip, the
 * best piece of every 40 ms frame and the words heard, to the app's files folder (speech-spike.txt), to compare with the
 * Mac's Kotlin path (SpeechReferenceTest). Only on request:
 *
 *   tools/device-test.sh :app:connectedDebugAndroidTest \
 *     -Pandroid.testInstrumentationRunnerArguments.class=com.trnzdeus.reed.audio.SpeechSpikeRun \
 *     -Pandroid.testInstrumentationRunnerArguments.speechSpike=true
 */
@RunWith(AndroidJUnit4::class)
class SpeechSpikeRun {

    @Test
    fun clips() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Run with -e speechSpike true", args.getString("speechSpike") == "true")
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = inst.targetContext.applicationContext
        val ids = shell(inst, "ls /data/local/tmp/words-spike").toString(Charsets.UTF_8).lines()
            .filter { it.endsWith(".wav") }.map { it.removeSuffix(".wav") }.sorted()
        val out = StringBuilder()
        val before = ModelSpeech.peakMemoryMb()
        ModelSpeech(app.assets).open().use { session ->
            out.append("load\t${session.loadMs}\tpeak_before\t$before\n")
            var audioMs = 0L
            var workMs = 0L
            for (id in ids) {
                val x = wav(shell(inst, "cat /data/local/tmp/words-spike/$id.wav"))
                val t0 = System.nanoTime()
                val s = session.scores(x)
                workMs += (System.nanoTime() - t0) / 1_000_000
                audioMs += x.size / 16L
                val best = IntArray(s.frames) { f ->
                    var b = 0
                    for (v in 1 until s.vocab) if (s.lp[f * s.vocab + v] > s.lp[f * s.vocab + b]) b = v
                    b
                }
                val words = com.trnzdeus.reed.sync.words.CtcGreedy.words(s, session.tokens)
                out.append("clip\t$id\t${best.joinToString(",")}\t${words.joinToString(" ") { "${it.text}@${it.startMs}" }}\n")
            }
            out.append("speed\t$audioMs\t$workMs\t%.1f\tpeak\t%d\n".format(audioMs.toDouble() / workMs.coerceAtLeast(1), ModelSpeech.peakMemoryMb()))
        }
        File(app.getExternalFilesDir(null), "speech-spike.txt").writeText(out.toString())
        Log.i(TAG, out.lines().filter { !it.startsWith("clip") }.joinToString(" | "))
    }

    private fun shell(inst: android.app.Instrumentation, cmd: String): ByteArray =
        android.os.ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand(cmd)).use { it.readBytes() }

    private fun wav(bytes: ByteArray): FloatArray {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        while (pos + 8 <= b.limit()) {
            val id = String(ByteArray(4) { b.get(pos + it) }, Charsets.US_ASCII)
            val size = b.getInt(pos + 4)
            if (id == "data") return FloatArray(size / 2) { b.getShort(pos + 8 + it * 2) / 32768f }
            pos += 8 + size + (size and 1)
        }
        error("no data")
    }

    private companion object {
        const val TAG = "SpeechSpikeRun"
    }
}
