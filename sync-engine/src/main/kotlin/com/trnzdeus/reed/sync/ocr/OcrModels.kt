package com.trnzdeus.reed.sync.ocr

/**
 * Step 52: PaddleOCR's two models, run by whoever has onnxruntime (the app: OnnxOcrModels in :speech; the Mac tests:
 * onnxruntime's desktop build). Everything around them (preparing the inputs, reading the outputs) is [PaddleOcr], plain
 * Kotlin. Inputs are planar (channel by channel), batch 1, 3 channels.
 */
interface OcrModels : AutoCloseable {
    /** The detector: a (1, 3, [h], [w]) picture → its text map, [h] × [w] chances (0..1) that each pixel is text. */
    fun detect(input: FloatArray, h: Int, w: Int): FloatArray

    /** The recogniser: a (1, 3, [h], [w]) line → (T × C chances, C): for each of T steps along the line, C letters. */
    fun recognise(input: FloatArray, h: Int, w: Int): Pair<FloatArray, Int>

    /** The recogniser's letters, one per line of its dictionary (without the blank before them and the space after). */
    val chars: List<String>
}
