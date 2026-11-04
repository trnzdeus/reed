package com.trnzdeus.reed.audio

import com.trnzdeus.reed.data.AudioPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookTimeTest {

    private val min = 60_000L

    @Test
    fun `a single-file book is simple`() {
        val time = BookTime(listOf(425 * min))
        assertEquals(425 * min, time.totalMs)
        assertEquals(62 * min, time.bookPosition(AudioPosition(0, 62 * min)))
        assertEquals(AudioPosition(0, 62 * min), time.filePosition(62 * min))
    }

    @Test
    fun `several files add up`() {
        val time = BookTime(listOf(10 * min, 20 * min, 30 * min))
        assertEquals(60 * min, time.totalMs)
        assertEquals(35 * min, time.bookPosition(AudioPosition(2, 5 * min)))
        assertEquals(AudioPosition(1, 5 * min), time.filePosition(15 * min))
        assertEquals(AudioPosition(1, 0L), time.filePosition(10 * min)) // exactly on a file boundary: start of the next file
    }

    @Test
    fun `positions outside the book are clamped`() {
        val time = BookTime(listOf(10 * min, 20 * min))
        assertEquals(AudioPosition(0, 0L), time.filePosition(-5 * min))
        assertEquals(AudioPosition(1, 20 * min), time.filePosition(99 * min))
    }

    @Test
    fun `unknown lengths give no total`() {
        assertNull(BookTime(listOf(10 * min, null)).totalMs)
    }

    @Test
    fun `times are shown with hours only when needed`() {
        assertEquals("0:05", formatTime(5_000))
        assertEquals("12:34", formatTime((12 * 60 + 34) * 1000L))
        assertEquals("1:02:14", formatTime((3600 + 2 * 60 + 14) * 1000L))
        assertEquals("7:05:46", formatTime((7 * 3600 + 5 * 60 + 46) * 1000L))
        assertEquals("0:00", formatTime(-3))
    }
}
