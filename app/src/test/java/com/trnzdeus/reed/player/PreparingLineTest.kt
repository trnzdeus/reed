package com.trnzdeus.reed.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** Step 30: the pill's quiet "Ch 7 · PREPARING SYNC" while the chapter playing is being synced. */
class PreparingLineTest {
    @Test
    fun theChapterStaysAndTheLabelIsInCapitals() {
        val line = preparingLine("Ch 7", "Preparing sync")
        assertEquals("Ch 7 · PREPARING SYNC", line.text)
        val label = line.spanStyles.single()
        assertEquals("only the label is styled", "Ch 7 · ".length until line.text.length, label.start until label.end)
    }

    @Test
    fun withoutAChapterJustTheLabel() {
        assertEquals("PREPARING SYNC", preparingLine(null, "Preparing sync").text)
    }
}
