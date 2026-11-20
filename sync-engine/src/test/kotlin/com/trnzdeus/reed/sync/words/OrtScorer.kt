package com.trnzdeus.reed.sync.words

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/** The speech model on the Mac (onnxruntime's desktop build): the same model file and inputs as the app. Mac tests only. */
class OrtScorer(model: File, threads: Int = 2) : CtcScorer, AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session = env.createSession(model.path, OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(threads)
    })

    override fun score(normalisedFeatures: Fbank.Features): Scores {
        val t = normalisedFeatures.frames
        // the model wants (1, 80, T): features by row, frames along
        val input = FloatArray(Fbank.BINS * t)
        for (f in 0 until t) for (b in 0 until Fbank.BINS) input[b * t + f] = normalisedFeatures.data[f * Fbank.BINS + b]
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1, Fbank.BINS.toLong(), t.toLong())).use { audio ->
            OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(t.toLong())), longArrayOf(1)).use { length ->
                session.run(mapOf("audio_signal" to audio, "length" to length)).use { out ->
                    val tensor = out[0] as OnnxTensor
                    val shape = tensor.info.shape // (1, T', V)
                    val frames = shape[1].toInt()
                    val vocab = shape[2].toInt()
                    val buf = tensor.floatBuffer
                    val lp = FloatArray(frames * vocab)
                    buf.get(lp)
                    return Scores(frames, vocab, lp)
                }
            }
        }
    }

    override fun close() {
        session.close()
    }

    companion object {
        /** speech/src/main/assets/speech (downloaded by the :speech build; git-ignored). */
        fun modelDir(root: File) = File(root, "speech/src/main/assets/speech")
    }
}
