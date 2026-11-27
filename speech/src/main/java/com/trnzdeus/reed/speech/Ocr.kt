package com.trnzdeus.reed.speech

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.res.AssetManager
import android.os.SystemClock
import android.util.Log
import com.trnzdeus.reed.sync.ocr.OcrLine
import com.trnzdeus.reed.sync.ocr.OcrModels
import com.trnzdeus.reed.sync.ocr.PaddleOcr
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.FloatBuffer

/**
 * Step 52: reading the words in a book's pictures for one batch. Open it, read the pictures, close it: the models (~13 MB,
 * ~235 MB peak while reading in Experiment 3) are in memory only between [Ocr.open] and [close]. Decoding the picture is
 * the caller's job (pixels as Bitmap.getPixels gives them: ARGB, row by row; a picture over
 * [PaddleOcr.BIG_SIDE] px is best decoded straight at [PaddleOcr.workingSize]).
 */
interface OcrSession : AutoCloseable {
    /** Every line of text in the picture, in reading order (boxes in the picture's own pixels). */
    fun read(argb: IntArray, w: Int, h: Int): List<OcrLine>

    /** The cheap check (the detector alone): false means the picture surely has no text to read. */
    fun hasText(argb: IntArray, w: Int, h: Int): Boolean

    /** How long loading the models took. */
    val loadMs: Long
}

/** Opens OCR sessions; an interface so the app's tests can use a fake one (the native library isn't on the Mac). */
fun interface Ocr {
    fun open(): OcrSession
}

/**
 * PaddleOCR PP-OCRv5 mobile (Apache 2.0) from the APK's assets (downloaded and checked by speech/build.gradle.kts), run by
 * Reed's onnxruntime. The pipeline around the models is [PaddleOcr] in :sync-engine (plain Kotlin, tested on the Mac).
 * 2 threads: the phone also plays the audio and draws the page.
 */
class OnnxOcr(private val assets: AssetManager, private val threads: Int = THREADS) : Ocr {
    override fun open(): OcrSession {
        val t0 = SystemClock.elapsedRealtime()
        val models = OnnxOcrModels(assets, threads)
        val load = SystemClock.elapsedRealtime() - t0
        Log.i(TAG, "OCR models loaded in $load ms ($threads threads); peak memory ${ModelSpeech.peakMemoryMb()} MB")
        return Session(models, load)
    }

    private class Session(private val models: OnnxOcrModels, override val loadMs: Long) : OcrSession {
        private val ocr = PaddleOcr(models)

        override fun read(argb: IntArray, w: Int, h: Int): List<OcrLine> = ocr.read(argb, w, h)

        override fun hasText(argb: IntArray, w: Int, h: Int): Boolean = ocr.hasText(argb, w, h)

        override fun close() {
            models.close()
            Log.i(TAG, "OCR models released; peak memory ${ModelSpeech.peakMemoryMb()} MB")
        }
    }

    companion object {
        const val TAG = "Ocr"
        const val THREADS = 2
    }
}

/**
 * The two PaddleOCR models in onnxruntime sessions, from assets `ocr/det.onnx`, `ocr/rec.onnx`, `ocr/rec_dict.txt`.
 * As Experiment 3's bench: onnxruntime's CPU memory pool and memory patterns OFF (no growing pool kept between pictures of
 * different sizes: 404 MB peak with it, 235 MB without).
 */
class OnnxOcrModels(assets: AssetManager, threads: Int = OnnxOcr.THREADS) : OcrModels {
    private val env = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(threads)
        setInterOpNumThreads(1)
        setCPUArenaAllocator(false)
        setMemoryPatternOptimization(false)
    }
    private val det: OrtSession
    private val rec: OrtSession
    override val chars: List<String>

    init {
        // compressed in the APK: unpacked into native memory only while onnxruntime reads it (it keeps its own copy)
        det = assets.open("$DIR/det.onnx", AssetManager.ACCESS_STREAMING).use { env.createSession(direct(it, DET_BYTES), options) }
        rec = try {
            assets.open("$DIR/rec.onnx", AssetManager.ACCESS_STREAMING).use { env.createSession(direct(it, REC_BYTES), options) }
        } catch (e: Throwable) {
            det.close()
            throw e
        }
        chars = assets.open("$DIR/rec_dict.txt").bufferedReader(Charsets.UTF_8).use { it.readLines() }
    }

    override fun detect(input: FloatArray, h: Int, w: Int): FloatArray =
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1, 3, h.toLong(), w.toLong())).use { t ->
            det.run(mapOf(det.inputNames.first() to t)).use { res ->
                // straight from onnxruntime's buffer (no nested Java arrays)
                FloatArray(h * w).also { (res[0] as OnnxTensor).floatBuffer.get(it) }
            }
        }

    override fun recognise(input: FloatArray, h: Int, w: Int): Pair<FloatArray, Int> =
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1, 3, h.toLong(), w.toLong())).use { t ->
            rec.run(mapOf(rec.inputNames.first() to t)).use { res ->
                val tensor = res[0] as OnnxTensor
                val shape = tensor.info.shape // (1, T, C)
                val out = FloatArray((shape[1] * shape[2]).toInt())
                tensor.floatBuffer.get(out)
                out to shape[2].toInt()
            }
        }

    override fun close() {
        det.close()
        rec.close()
        options.close()
    }

    private companion object {
        const val DIR = "ocr"
        /** The model files' sizes (fixed by their checksums in speech/build.gradle.kts). */
        const val DET_BYTES = 4_826_518
        const val REC_BYTES = 7_848_423

        fun direct(input: InputStream, size: Int): ByteBuffer {
            val buf = ByteBuffer.allocateDirect(size)
            val chunk = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(chunk)
                if (n < 0) break
                buf.put(chunk, 0, n)
            }
            buf.flip()
            return buf
        }
    }
}
