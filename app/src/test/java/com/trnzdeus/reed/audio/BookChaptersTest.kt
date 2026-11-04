package com.trnzdeus.reed.audio

import com.trnzdeus.reed.data.BookChapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookChaptersTest {

    private val chapters = listOf(
        BookChapter("Opening Credits", 0, 16_000),
        BookChapter("Prologue", 16_000, 251_000, epubChapter = 4, epubTitle = "Prologue"),
        BookChapter("1", 251_000, 1_200_000, epubChapter = 5, epubTitle = "Chapter One"),
        BookChapter("2", 1_200_000, 2_000_000),
        BookChapter(null, 2_000_000, 2_100_000),
        BookChapter("10", 2_100_000, 2_200_000, epubChapter = 14, epubTitle = "10"),
    )
    private val numbered = { n: String -> "Chapter $n" }

    @Test
    fun currentChapterFollowsThePosition() {
        assertEquals(0, BookChapters.indexAt(chapters, 0))
        assertEquals(1, BookChapters.indexAt(chapters, 16_000)) // exactly at a start: the new chapter
        assertEquals(2, BookChapters.indexAt(chapters, 1_199_999))
        assertEquals(4, BookChapters.indexAt(chapters, 2_050_000))
        assertEquals(5, BookChapters.indexAt(chapters, 9_000_000))
        assertNull(BookChapters.indexAt(emptyList(), 5_000))
    }

    @Test
    fun namesPreferTheBooksOwnTitle() {
        assertEquals("Opening Credits", BookChapters.name(chapters[0], 0, numbered))
        assertEquals("Chapter One", BookChapters.name(chapters[2], 2, numbered))
        assertEquals("Chapter 2", BookChapters.name(chapters[3], 3, numbered)) // a bare number from the audio
        assertEquals("Chapter 5", BookChapters.name(chapters[4], 4, numbered)) // no name at all: its position
        assertEquals("Chapter 10", BookChapters.name(chapters[5], 5, numbered)) // the book's own title is a bare number too
    }

    @Test
    fun timeLeftInTheChapterIsAtTheCurrentSpeed() {
        assertEquals(200_000L, BookChapters.timeLeftMs(chapters, 1_000_000, 1f))
        assertEquals(100_000L, BookChapters.timeLeftMs(chapters, 1_000_000, 2f))
    }

    @Test
    fun endOfChapterSleepTimer() {
        val timer = SleepTimer.AtPosition(fileIndex = 0, positionMs = 1_200_000)
        assertEquals(200_000L, SleepMath.remainingMs(timer, 0, null, filePositionMs = 1_000_000, speed = 1f, fileIndex = 0))
        assertEquals(100_000L, SleepMath.remainingMs(timer, 0, null, filePositionMs = 1_000_000, speed = 2f, fileIndex = 0))
        assertEquals(0L, SleepMath.remainingMs(timer, 0, null, filePositionMs = 1_201_000, speed = 1f, fileIndex = 0)) // just past: stop
        assertNull(SleepMath.remainingMs(timer, 0, null, filePositionMs = 1_500_000, speed = 1f, fileIndex = 0)) // jumped on: off
        assertNull(SleepMath.remainingMs(timer, 0, null, filePositionMs = 10_000, speed = 1f, fileIndex = 1)) // another file: off
    }
}
