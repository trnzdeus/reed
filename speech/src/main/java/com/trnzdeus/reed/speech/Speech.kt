package com.trnzdeus.reed.speech

import android.content.res.AssetManager
import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import java.io.File

/** One word the model heard, starting [startMs] after the start of the sound it was given. */
data class HeardWord(val text: String, val startMs: Long)

/**
 * The speech model for one stretch of work (Step 45: one chapter's landmarks). Open it, recognise clips, close it: the
 * model (~46 MB, a few hundred MB while working) is in memory only between [Speech.open] and [close].
 */
interface SpeechSession : AutoCloseable {
    /** 16 kHz mono samples (−1..1), ideally ~15 s → the words heard, in order. */
    fun recognise(samples16k: FloatArray): List<HeardWord>
    /** How long loading the model took. */
    val loadMs: Long
}

/** Opens sessions; an interface so the app's tests can use a fake one (the native library isn't on the Mac). */
fun interface Speech {
    fun open(): SpeechSession
}

/**
 * sherpa-onnx with NVIDIA's Conformer-CTC small (int8), read straight from the APK's assets. 2 threads: the phone also plays
 * the audio and draws the page meanwhile (Experiment 2: 112× real time on the emulator with 4).
 */
class SherpaSpeech(private val assets: AssetManager, private val threads: Int = THREADS) : Speech {
    override fun open(): SpeechSession {
        val t0 = SystemClock.elapsedRealtime()
        val config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = RATE, featureDim = 80),
            modelConfig = OfflineModelConfig(
                nemo = OfflineNemoEncDecCtcModelConfig(model = "$DIR/model.int8.onnx"),
                tokens = "$DIR/tokens.txt",
                numThreads = threads,
            ),
        )
        val recognizer = OfflineRecognizer(assets, config)
        val load = SystemClock.elapsedRealtime() - t0
        Log.i(TAG, "Speech model loaded in $load ms ($threads threads); peak memory ${peakMemoryMb()} MB")
        return Session(recognizer, load)
    }

    private class Session(private val recognizer: OfflineRecognizer, override val loadMs: Long) : SpeechSession {
        override fun recognise(samples16k: FloatArray): List<HeardWord> {
            val stream = recognizer.createStream()
            try {
                stream.acceptWaveform(samples16k, RATE)
                recognizer.decode(stream)
                val r = recognizer.getResult(stream)
                return words(r.tokens.asList(), r.timestamps.asList())
            } finally {
                stream.release()
            }
        }

        override fun close() {
            recognizer.release()
            Log.i(TAG, "Speech model released; peak memory ${peakMemoryMb()} MB")
        }
    }

    companion object {
        const val TAG = "Speech"
        const val RATE = 16_000
        const val THREADS = 2
        private const val DIR = "speech"

        /**
         * The model's word-pieces → words: a piece starting with a space (or "▁") begins a new word, which starts at that
         * piece's time.
         */
        fun words(tokens: List<String>, times: List<Float>): List<HeardWord> {
            val out = ArrayList<HeardWord>()
            var word: StringBuilder? = null
            var start = 0L
            for ((i, t) in tokens.withIndex()) {
                val ms = ((times.getOrNull(i) ?: 0f) * 1000).toLong()
                if (word == null || t.startsWith(" ") || t.startsWith("▁")) {
                    word?.let { if (it.isNotEmpty()) out += HeardWord(it.toString(), start) }
                    word = StringBuilder(t.trimStart(' ', '▁'))
                    start = ms
                } else word.append(t)
            }
            word?.let { if (it.isNotEmpty()) out += HeardWord(it.toString(), start) }
            return out
        }

        /** This process's peak memory so far (VmHWM), MB. */
        fun peakMemoryMb(): Long = File("/proc/self/status").readLines()
            .firstOrNull { it.startsWith("VmHWM") }?.filter(Char::isDigit)?.toLongOrNull()?.div(1024) ?: -1
    }
}
