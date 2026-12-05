package com.trnzdeus.reed.audio

import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.TextRange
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

    /** The first sentence of page (spine index) [n]. */
    private fun p(n: Int) = SentenceId(n, 0)

    /** Whole pages [pages] as a text range (what every chapter read before Step 41e). */
    private fun r(pages: IntRange) = TextRange(p(pages.first), p(pages.last + 1))

    @Test
    fun aPageLeadsToItsAudioChapter() {
        assertEquals(2, ChapterSync.audioChapterFor(chapters, p(7))) // Prologue
        assertEquals(2, ChapterSync.audioChapterFor(chapters, p(8))) // the Prologue's second file
        assertEquals(3, ChapterSync.audioChapterFor(chapters, p(9)))
        assertEquals(1, ChapterSync.audioChapterFor(chapters, p(5))) // a page after the Dedication that isn't narrated
        assertEquals(0, ChapterSync.audioChapterFor(chapters, p(0))) // the title page, before anything narrated: the start
        assertEquals(4, ChapterSync.audioChapterFor(chapters, p(33))) // "Also by" at the very end
        assertNull(ChapterSync.audioChapterFor(emptyList(), p(3)))
    }

    @Test
    fun anAudioChapterLeadsToItsPages() {
        assertEquals(r(7..8), ChapterSync.textFor(chapters, 2))
        assertEquals(r(9..29), ChapterSync.textFor(chapters, 3))
        assertEquals(r(2..6), ChapterSync.textFor(chapters, 0)) // opening credits → the first narrated chapter
        assertEquals(p(30), ChapterSync.textFor(chapters, 5)!!.start) // end credits → the last one
        assertNull(ChapterSync.textFor(chapters, 9))
        assertNull(ChapterSync.textFor(listOf(BookChapter("Track 1", 0, 10)), 0)) // nothing matched
    }

    @Test
    fun alreadyThereChecks() {
        assertTrue(ChapterSync.contains(chapters[3], 600_000))
        assertFalse(ChapterSync.contains(chapters[3], 1_800_000)) // the next chapter's first moment
        assertTrue(ChapterSync.keepsReadingPosition(SentenceId(8, 40), r(7..8)))
        assertFalse(ChapterSync.keepsReadingPosition(SentenceId(9, 0), r(7..8)))
        assertFalse(ChapterSync.keepsReadingPosition(null, r(7..8)))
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
        assertEquals(p(11), ChapterSync.audioEndsAt(omnibus))
        assertTrue(ChapterSync.hasAudio(omnibus, p(10)))
        assertFalse(ChapterSync.hasAudio(omnibus, p(11)))
        assertEquals(2, ChapterSync.audioChapterFor(omnibus, p(10)))
        assertNull("book 2: nothing to play", ChapterSync.audioChapterFor(omnibus, p(11)))
        assertNull(ChapterSync.audioChapterFor(omnibus, p(40)))
        assertEquals("the last narrated chapter stops at its own end", r(4..10), ChapterSync.textFor(omnibus, 2))
        assertEquals(r(4..10), ChapterSync.textFor(omnibus, 3)) // end credits borrow it
    }

    @Test
    fun withoutAKnownEndEverythingHasAudio() {
        assertNull(ChapterSync.audioEndsAt(chapters)) // matched by an older finder
        assertTrue(ChapterSync.hasAudio(chapters, p(500)))
        assertTrue(ChapterSync.hasAudio(emptyList(), p(3))) // no chapters at all (one MP3): can't tell, so don't claim
    }

    // ---- Step 41e: several chapters in one file (A Christmas Carol: staves 1–4 in file 1, the end of stave 4 and stave 5
    // in file 2), and a chapter spread over two files ----
    private val staves = listOf(
        BookChapter("Stave 01", 0, 2_000_000, epubChapter = 1, epubTitle = "STAVE ONE.", epubEnd = 1, startSentence = 56, endSentence = 459),
        BookChapter("Stave 02", 2_000_000, 4_000_000, epubChapter = 1, epubTitle = "STAVE TWO.", epubEnd = 1, startSentence = 459, endSentence = 838),
        BookChapter("Stave 03", 4_000_000, 7_000_000, epubChapter = 1, epubTitle = "STAVE THREE.", epubEnd = 1, startSentence = 838, endSentence = 1227),
        BookChapter("Stave 04", 7_000_000, 8_700_000, epubChapter = 1, epubTitle = "STAVE FOUR.", epubEnd = 2, startSentence = 1227, endSentence = 24),
        BookChapter("Stave 05", 8_700_000, 9_500_000, epubChapter = 2, epubTitle = "STAVE FIVE.", epubEnd = 3, startSentence = 24),
    )

    @Test
    fun aSentenceLeadsToItsChapterInsideAFile() {
        assertEquals(0, ChapterSync.audioChapterFor(staves, SentenceId(1, 300)))
        assertEquals(1, ChapterSync.audioChapterFor(staves, SentenceId(1, 459))) // the first sentence of stave 2
        assertEquals(2, ChapterSync.audioChapterFor(staves, SentenceId(1, 1226)))
        assertEquals(3, ChapterSync.audioChapterFor(staves, SentenceId(2, 10))) // stave 4 goes on into file 2
        assertEquals(4, ChapterSync.audioChapterFor(staves, SentenceId(2, 24)))
        assertEquals(0, ChapterSync.audioChapterFor(staves, SentenceId(1, 3))) // Gutenberg's front page: the start
        assertNull(ChapterSync.audioChapterFor(staves, SentenceId(3, 0))) // the licence: no audio
    }

    @Test
    fun eachChapterReadsOnlyItsOwnSentences() {
        assertEquals(TextRange(SentenceId(1, 459), SentenceId(1, 838)), ChapterSync.textFor(staves, 1))
        assertEquals(TextRange(SentenceId(1, 1227), SentenceId(2, 24)), ChapterSync.textFor(staves, 3)) // across two files
        assertEquals(TextRange(SentenceId(2, 24), SentenceId(3, 0)), ChapterSync.textFor(staves, 4))
        assertTrue(SentenceId(1, 837) in ChapterSync.textFor(staves, 1)!!)
        assertFalse(SentenceId(1, 838) in ChapterSync.textFor(staves, 1)!!)
        assertFalse(ChapterSync.textFor(staves, 1)!!.wholeFiles)
        assertEquals(p(3), ChapterSync.audioEndsAt(staves))
        assertTrue(ChapterSync.hasAudio(staves, SentenceId(2, 239)))
        assertFalse(ChapterSync.hasAudio(staves, SentenceId(3, 0)))
    }

    /** R2: a jump moves the audio to the start paired with the place the text jumps to. */
    @Test
    fun aJumpGoesToThePairedAudioStart() {
        assertEquals(600_000L, ChapterSync.jumpTarget(chapters, 600_000L, p(9))) // a Chapters panel row with its start
        assertEquals(600_000L, ChapterSync.jumpTarget(chapters, null, p(9))) // a contents row: its paired chapter's start
        assertEquals(29_000L, ChapterSync.jumpTarget(chapters, null, SentenceId(8, 4))) // inside the Prologue's second file
        assertEquals(1_234_567L, ChapterSync.jumpTarget(chapters, 1_234_567L, p(9))) // a synced sentence's own time wins
        assertEquals(1_850_000L, ChapterSync.jumpTarget(chapters, 1_850_000L, null)) // an audio-only row (credits)
        assertNull(ChapterSync.jumpTarget(emptyList(), null, p(9))) // no chapters yet: the player finds them itself
        assertNull(ChapterSync.jumpTarget(chapters, null, null))
    }
}
