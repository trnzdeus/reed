package com.trnzdeus.reed.player

import com.trnzdeus.reed.data.BookChapter
import org.junit.Assert.assertEquals
import org.junit.Test

/** The word card's chapter labels: the number in a chapter's name, else its name (not its place in the list). */
class ChapterLabelTest {

    private val chapters = listOf(
        BookChapter("Opening Credits", 0, 10), BookChapter("Prologue", 10, 20, 6, "Prologue"),
        BookChapter("1", 20, 30, 7, "1"), BookChapter("Chapter 2", 30, 40, 9, null),
    )
    private val numbered = { n: Int -> "Ch %02d".format(n) }

    @Test
    fun numberedChaptersShowTheirNumberOthersTheirName() {
        assertEquals("Prologue", PillText.chapterLabel(chapters, 1, numbered))
        assertEquals("Ch 01", PillText.chapterLabel(chapters, 2, numbered))
        assertEquals("Ch 02", PillText.chapterLabel(chapters, 3, numbered))
        assertEquals("Opening Credits", PillText.chapterLabel(chapters, 0, numbered))
    }
}
