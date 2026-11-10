package com.trnzdeus.reed.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** The pill's percentage: Doto digits, a clear Plex Mono % sign. */
class PillPercentTest {

    @Test
    fun onlyThePercentSignGetsTheMonoFont() {
        val text = pillPercent("8%")
        assertEquals("8%", text.text)
        val span = text.spanStyles.single()
        assertEquals("just the %", 1 until 2, span.start until span.end)
        assertEquals(PERCENT_SIGN, span.item)
    }

    @Test
    fun twoDigitsAndAHundred() {
        assertEquals(2 until 3, pillPercent("42%").spanStyles.single().let { it.start until it.end })
        assertEquals("100%", pillPercent("100%").text)
    }

    @Test
    fun textWithoutAPercentIsLeftAlone() {
        assertEquals(0, pillPercent("New").spanStyles.size)
    }
}
