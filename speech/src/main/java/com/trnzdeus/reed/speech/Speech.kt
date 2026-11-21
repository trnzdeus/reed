package com.trnzdeus.reed.speech

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.res.AssetManager
import android.os.SystemClock
import android.util.Log
import com.trnzdeus.reed.sync.words.CtcGreedy
import com.trnzdeus.reed.sync.words.Fbank
import com.trnzdeus.reed.sync.words.Scores
import com.trnzdeus.reed.sync.words.Tokens
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.nio.ByteBuffer

/** One word the model heard, starting [startMs] after the start of the sound it was given. */
data class HeardWord(val text: String, val startMs: Long)

/**
 * The speech model for one stretch of work (a chapter's landmarks or word timings). Open it, use it, close it: the model
 * (~46 MB, a few hundred MB while working) is in memory only between [Speech.open] and [close].
 */
interface SpeechSession : AutoCloseable {
    /** 16 kHz mono samples (−1..1), ideally ~15 s → the words heard, in order (Step 45: landmarks). */
    fun recognise(samples16k: FloatArray): List<HeardWord>

    /** The model's scores for every 40 ms of the sound (Step 46: forced alignment of the known words). */
    fun scores(samples16k: FloatArray): Scores

    /** The model's word-pieces (to spell the known words for alignment). */
    val tokens: Tokens

    /** How long loading the model took. */
    val loadMs: Long
}

/** Opens sessions; an interface so the app's tests can use a fake one (the native library isn't on the Mac). */
fun interface Speech {
    fun open(): SpeechSession

    /** Step 46: with a chosen number of threads (a catch-up burst, which playback waits for, gets more). */
    fun open(threads: Int): SpeechSession = open()
}

/**
 * NVIDIA's Conformer-CTC small (int8) run by onnxruntime, read from the APK's assets. The input (Fbank) and the reading (CtcGreedy) are Step 46's Kotlin, checked against sherpa-onnx on Step 45's
 * clips of all five books: the landmark numbers are the same. 2 threads: the phone also plays the audio and draws the page.
 */
class ModelSpeech(private val assets: AssetManager, private val threads: Int = THREADS) : Speech {
    override fun open(): SpeechSession = open(threads)

    override fun open(threads: Int): SpeechSession {
        val t0 = SystemClock.elapsedRealtime()
        val env = OrtEnvironment.getEnvironment()
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads)
            setInterOpNumThreads(1)
        }
        // The model is compressed in the APK: unpacked into native memory only while onnxruntime reads it (it keeps its
        // own copy of the weights), then freed: never a 46 MB array on the Java heap
        val session = assets.open("$DIR/model.int8.onnx", AssetManager.ACCESS_STREAMING).use { input ->
            val model = ByteBuffer.allocateDirect(MODEL_BYTES)
            val chunk = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(chunk)
                if (n < 0) break
                model.put(chunk, 0, n)
            }
            model.flip()
            env.createSession(model, options)
        }
        val tokens = Tokens.parse(assets.open("$DIR/tokens.txt").bufferedReader().use { it.readText() })
        val load = SystemClock.elapsedRealtime() - t0
        Log.i(TAG, "Speech model loaded in $load ms ($threads threads); peak memory ${peakMemoryMb()} MB")
        return Session(env, session, options, tokens, load)
    }

    private class Session(
        private val env: OrtEnvironment,
        private val session: OrtSession,
        private val options: OrtSession.SessionOptions,
        override val tokens: Tokens,
        override val loadMs: Long,
    ) : SpeechSession {
        override fun recognise(samples16k: FloatArray): List<HeardWord> =
            CtcGreedy.words(scores(samples16k), tokens).map { HeardWord(it.text, it.startMs) }

        override fun scores(samples16k: FloatArray): Scores {
            val f = Fbank.normalise(Fbank.of(samples16k))
            val t = f.frames
            if (t == 0) return Scores(0, tokens.size, FloatArray(0))
            val input = FloatArray(Fbank.BINS * t) // the model wants (1, 80, T)
            for (i in 0 until t) for (b in 0 until Fbank.BINS) input[b * t + i] = f.data[i * Fbank.BINS + b]
            OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1, Fbank.BINS.toLong(), t.toLong())).use { audio ->
                OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(t.toLong())), longArrayOf(1)).use { length ->
                    session.run(mapOf("audio_signal" to audio, "length" to length)).use { out ->
                        val tensor = out[0] as OnnxTensor
                        val shape = tensor.info.shape // (1, T', V)
                        val lp = FloatArray((shape[1] * shape[2]).toInt())
                        tensor.floatBuffer.get(lp)
                        return Scores(shape[1].toInt(), shape[2].toInt(), lp)
                    }
                }
            }
        }

        override fun close() {
            session.close()
            options.close()
            Log.i(TAG, "Speech model released; peak memory ${peakMemoryMb()} MB")
        }
    }

    companion object {
        const val TAG = "Speech"
        const val RATE = 16_000
        const val THREADS = 2
        /** Step 46: a catch-up burst (playback waits for it): all four cores. */
        const val BURST_THREADS = 4
        private const val DIR = "speech"
        /** The model file's size (fixed by its checksum in speech/build.gradle.kts). */
        private const val MODEL_BYTES = 46_419_854

        /** This process's peak memory so far (VmHWM), MB. */
        fun peakMemoryMb(): Long = File("/proc/self/status").readLines()
            .firstOrNull { it.startsWith("VmHWM") }?.filter(Char::isDigit)?.toLongOrNull()?.div(1024) ?: -1
    }
}
