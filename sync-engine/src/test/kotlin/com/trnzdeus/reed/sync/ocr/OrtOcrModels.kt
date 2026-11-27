package com.trnzdeus.reed.sync.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.FloatBuffer

/**
 * PaddleOCR's models on the Mac (onnxruntime's desktop build, the same version as the app), with the same session settings
 * as the app's OnnxOcrModels (no memory pool kept between pictures). Mac tests only.
 */
class OrtOcrModels(det: File, rec: File, dict: File, threads: Int = 4) : OcrModels {
    private val env = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(threads)
        setInterOpNumThreads(1)
        setCPUArenaAllocator(false)
        setMemoryPatternOptimization(false)
    }
    private val det = env.createSession(det.path, options)
    private val rec = env.createSession(rec.path, options)
    override val chars: List<String> = dict.readLines(Charsets.UTF_8)

    override fun detect(input: FloatArray, h: Int, w: Int): FloatArray =
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1, 3, h.toLong(), w.toLong())).use { t ->
            det.run(mapOf(det.inputNames.first() to t)).use { res ->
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

    companion object {
        /**
         * The models: the ones the :speech build downloads (speech/src/main/assets/ocr), else Experiment 3's own copies
         * (tools/experiment-3/models; the same files by checksum). Null when neither is here (CI).
         */
        fun find(root: File): OrtOcrModels? {
            val built = File(root, "speech/src/main/assets/ocr")
            if (listOf("det.onnx", "rec.onnx", "rec_dict.txt").all { File(built, it).exists() }) {
                return OrtOcrModels(File(built, "det.onnx"), File(built, "rec.onnx"), File(built, "rec_dict.txt"))
            }
            val exp = File(root, "tools/experiment-3/models")
            val det = File(exp, "PP-OCRv5_mobile_det_onnx/inference.onnx")
            val rec = File(exp, "en_PP-OCRv5_mobile_rec_onnx/inference.onnx")
            val dict = File(exp, "en_PP-OCRv5_mobile_rec_onnx/dict.txt")
            return if (det.exists() && rec.exists() && dict.exists()) OrtOcrModels(det, rec, dict) else null
        }
    }
}
