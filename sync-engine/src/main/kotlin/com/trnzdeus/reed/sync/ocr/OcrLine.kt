package com.trnzdeus.reed.sync.ocr

/** A box in the picture's own pixels (x to the right, y down), from the top-left corner [x0], [y0] to [x1], [y1]. */
data class OcrBox(val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
    val w: Float get() = x1 - x0
    val h: Float get() = y1 - y0
}

/** One line of text found in a picture: what it says, where it is, and how sure the recogniser was (0..1). */
data class OcrLine(val text: String, val box: OcrBox, val conf: Float)
