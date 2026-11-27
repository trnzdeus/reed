package com.trnzdeus.reed.sync.ocr

import kotlin.test.Test
import kotlin.test.assertEquals

/** Step 52: the plain-Kotlin parts PaddleOcr uses instead of Android's Bitmap (sizes and the bilinear resize). */
class OcrScaleTest {
    @Test
    fun bigPicturesAreReadAt1280OnTheirLongSide() {
        assertEquals(1400 to 1800, PaddleOcr.workingSize(1400, 1800))
        assertEquals(4000 to 3000, PaddleOcr.workingSize(4000, 3000)) // 4,000 is not over the limit
        assertEquals(853 to 1280, PaddleOcr.workingSize(4000, 6000))
        assertEquals(1280 to 10, PaddleOcr.workingSize(5000, 40))
    }

    @Test
    fun resizeKeepsFlatColoursAndBlendsEdges() {
        val red = 0xFFFF0000.toInt()
        assertEquals(List(6) { red }, PaddleOcr.scale(IntArray(16) { red }, 4, 4, 3, 2).toList())
        // a black | white picture halved: the middle pixel blends both halves
        val bw = intArrayOf(0xFF000000.toInt(), 0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt())
        val half = PaddleOcr.scale(bw, 4, 1, 2, 1)
        assertEquals(listOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), half.toList())
        val three = PaddleOcr.scale(bw, 4, 1, 3, 1)
        assertEquals(0xFF808080.toInt(), three[1])
        // upscaling repeats the edges
        assertEquals(List(4) { red }, PaddleOcr.scale(intArrayOf(red), 1, 1, 2, 2).toList())
    }
}
