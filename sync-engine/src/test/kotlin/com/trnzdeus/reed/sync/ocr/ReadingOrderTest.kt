package com.trnzdeus.reed.sync.ocr

import kotlin.test.Test
import kotlin.test.assertEquals

/** Step 52: the XY-cut reading order (Experiment 3's `reading_order`) on tiny made-up boxes (line height 20 px). */
class ReadingOrderTest {
    private fun line(text: String, x0: Float, y0: Float, x1: Float, y1: Float = y0 + 20) = OcrLine(text, OcrBox(x0, y0, x1, y1), 1f)
    private fun texts(lines: List<OcrLine>) = ReadingOrder.of(lines).map { it.text }

    @Test
    fun emptyAndSingle() {
        assertEquals(emptyList(), texts(emptyList()))
        assertEquals(listOf("a"), texts(listOf(line("a", 0f, 0f, 100f))))
    }

    @Test
    fun linesTopToBottom() {
        val l = listOf(line("c", 0f, 60f, 300f), line("a", 0f, 0f, 300f), line("b", 0f, 30f, 300f))
        assertEquals(listOf("a", "b", "c"), texts(l))
    }

    @Test
    fun twoColumnsAtAClearGutter() {
        // prose-wide lines (300 px ≥ 5 line heights) with a 40 px gutter (≥ 0.8 line heights): the left column first
        val l = listOf(
            line("L1", 0f, 0f, 300f), line("R1", 340f, 0f, 640f),
            line("L2", 0f, 30f, 300f), line("R2", 340f, 30f, 640f),
            line("L3", 0f, 60f, 300f), line("R3", 340f, 60f, 640f),
        )
        assertEquals(listOf("L1", "L2", "L3", "R1", "R2", "R3"), texts(l))
    }

    @Test
    fun clippingHeadlineAcrossColumnsThenTheColumns() {
        // a newspaper clipping: the headline spans both columns, then the widest gap, then two columns
        val l = listOf(
            line("L1", 0f, 50f, 300f), line("R1", 340f, 50f, 640f),
            line("L2", 0f, 80f, 300f), line("R2", 340f, 80f, 640f),
            line("Headline", 0f, 0f, 640f, 30f),
        )
        assertEquals(listOf("Headline", "L1", "L2", "R1", "R2"), texts(l))
    }

    @Test
    fun narrowLabelsSideBySideAreReadAcrossNotAsColumns() {
        // labels 60 px wide (< 5 line heights): no columns, row by row, left to right
        val l = listOf(
            line("d", 140f, 40f, 200f), line("b", 140f, 0f, 200f),
            line("c", 0f, 40f, 60f), line("a", 0f, 0f, 60f),
        )
        assertEquals(listOf("a", "b", "c", "d"), texts(l))
    }

    @Test
    fun overlappingNotesAreGroupedByTheirCentres() {
        // two notes slightly out of line (overlapping up and down): one row, left to right; a note well below comes after
        val l = listOf(line("B", 120f, 5f, 200f), line("A", 0f, 0f, 80f), line("C", 0f, 15f, 80f, 45f))
        // A (centre 10) and B (15) are one row; C (centre 30) is 20 px (> 0.6 line heights) below A, so a new row
        assertEquals(listOf("A", "B", "C"), texts(l))
    }
}
