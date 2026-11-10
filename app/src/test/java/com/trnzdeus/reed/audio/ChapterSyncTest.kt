package com.trnzdeus.reed.audio

import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.ui.ChapterTitles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterSyncTest {

    // Like Dawnshard: pages 0–1 aren't narrated, Dedication = page 2, Prologue = page 7 (and its second file, page 8),
    // Chapter 1 = page 9, About the Author = page 30; credits are audio only.
    private val chapters = listOf(
        BookChapter("Opening Credits", 0, 15_000),
        BookChapter("Dedication", 15_000, 29_000, epubChapter = 2, epubTitle = "Dedication"),
        BookChapter("Prologue", 29_000, 600_000, epubChapter = 7, epubTitle = "Prologue"),
        BookChapter("1", 600_000, 1_800_000, epubChapter = 9, epubTitle = "1"),
        BookChapter("About the Author", 1_800_000, 1_850_000, epubChapter = 30, epubTitle = "About the Author"),
        BookChapter("End Credits", 1_850_000, 1_880_000),
    )

    @Test
    fun aPageLeadsToItsAudioChapter() {
        assertEquals(2, ChapterSync.audioChapterFor(chapters, 7)) // Prologue
        assertEquals(2, ChapterSync.audioChapterFor(chapters, 8)) // the Prologue's second file
        assertEquals(3, ChapterSync.audioChapterFor(chapters, 9))
        assertEquals(1, ChapterSync.audioChapterFor(chapters, 5)) // a page after the Dedication that isn't narrated
        assertEquals(0, ChapterSync.audioChapterFor(chapters, 0)) // the title page, before anything narrated: the start
        assertEquals(4, ChapterSync.audioChapterFor(chapters, 33)) // "Also by" at the very end
        assertNull(ChapterSync.audioChapterFor(emptyList(), 3))
    }

    @Test
    fun anAudioChapterLeadsToItsPages() {
        assertEquals(7..8, ChapterSync.spineRangeFor(chapters, 2))
        assertEquals(9..29, ChapterSync.spineRangeFor(chapters, 3))
        assertEquals(2..6, ChapterSync.spineRangeFor(chapters, 0)) // opening credits → the first narrated chapter
        assertEquals(30, ChapterSync.spineRangeFor(chapters, 5)!!.first) // end credits → the last one
        assertNull(ChapterSync.spineRangeFor(chapters, 9))
        assertNull(ChapterSync.spineRangeFor(listOf(BookChapter("Track 1", 0, 10)), 0)) // nothing matched
    }

    @Test
    fun alreadyThereChecks() {
        assertTrue(ChapterSync.contains(chapters[3], 600_000))
        assertFalse(ChapterSync.contains(chapters[3], 1_800_000)) // the next chapter's first moment
        assertTrue(ChapterSync.keepsReadingPosition(SentenceId(8, 40), 7..8))
        assertFalse(ChapterSync.keepsReadingPosition(SentenceId(9, 0), 7..8))
        assertFalse(ChapterSync.keepsReadingPosition(null, 7..8))
    }

    @Test
    fun chapterNamesAreTheSameEverywhere() {
        val numbered = { n: String -> "Chapter $n" }
        assertEquals("Chapter 10", ChapterTitles.display(" 10 ", numbered))
        assertEquals("Prologue", ChapterTitles.display("Prologue", numbered))
        assertEquals("Chapter 12", BookChapters.name(BookChapter("12", 0, 1, epubChapter = 3, epubTitle = "12"), 0, numbered))
    }

    // An omnibus: book 1 (pages 1–10) has audio; books 2 and 3 (pages 11 on) don't. Saved by finder 4 with each
    // chapter's text end.
    private val omnibus = listOf(
        BookChapter("Opening Credits", 0, 20_000),
        BookChapter("Chapter 1", 20_000, 600_000, epubChapter = 2, epubTitle = "Chapter 1", epubEnd = 4),
        BookChapter("Chapter 2", 600_000, 1_200_000, epubChapter = 4, epubTitle = "Chapter 2", epubEnd = 11),
        BookChapter("End Credits", 1_200_000, 1_230_000),
    )

    @Test
    fun pagesAfterTheAudioHaveNoAudioChapter() {
        assertEquals(11, ChapterSync.audioEndsAt(omnibus))
        assertTrue(ChapterSync.hasAudio(omnibus, 10))
        assertFalse(ChapterSync.hasAudio(omnibus, 11))
        assertEquals(2, ChapterSync.audioChapterFor(omnibus, 10))
        assertNull("book 2: nothing to play", ChapterSync.audioChapterFor(omnibus, 11))
        assertNull(ChapterSync.audioChapterFor(omnibus, 40))
        assertEquals("the last narrated chapter stops at its own end", 4..10, ChapterSync.spineRangeFor(omnibus, 2))
        assertEquals(4..10, ChapterSync.spineRangeFor(omnibus, 3)) // end credits borrow it
    }

    @Test
    fun withoutAKnownEndEverythingHasAudio() {
        assertNull(ChapterSync.audioEndsAt(chapters)) // matched by an older finder
        assertTrue(ChapterSync.hasAudio(chapters, 500))
        assertTrue(ChapterSync.hasAudio(emptyList(), 3)) // no chapters at all (one MP3): can't tell, so don't claim
    }
}
