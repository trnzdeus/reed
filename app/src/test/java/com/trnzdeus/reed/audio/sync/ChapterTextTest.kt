package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.SyncedChapter
import com.trnzdeus.reed.epub.Block
import com.trnzdeus.reed.epub.Chapter
import com.trnzdeus.reed.epub.Sentence
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.epub.TocEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterTextTest {

    /** A paragraph whose sentences are split at ". " (good enough for a test). */
    private fun paragraph(chapter: Int, firstSentence: Int, text: String): Block.Paragraph {
        val parts = text.split(". ").map { it.trimEnd('.') + "." }
        var at = 0
        val sentences = parts.mapIndexed { i, p ->
            Sentence(SentenceId(chapter, firstSentence + i), at, at + p.length).also { at += p.length + 1 }
        }
        return Block.Paragraph(parts.joinToString(" "), sentences, emptyList())
    }

    // Like Dawnshard: 0 title page, 2 Dedication (named, not in the contents), 7 Prologue + 8 its second file,
    // 9 Chapter 1, 30 "Also by" (named), 31 the end
    private val chapters = (0..31).map { i -> Chapter(i, null, emptyList()) }.toMutableList().apply {
        set(2, Chapter(2, null, listOf(paragraph(2, 0, "For Emily.")), label = "Dedication"))
        set(7, Chapter(7, "Prologue", listOf(Block.Heading(1, "Prologue", listOf(Sentence(SentenceId(7, 0), 0, 8)), emptyList()), paragraph(7, 1, "Yalb waited. The sea was calm."))))
        set(8, Chapter(8, null, listOf(paragraph(8, 0, "Dok laughed. Then he left."))))
        set(30, Chapter(30, null, listOf(paragraph(30, 0, "Also by the author.")), label = "Also By"))
    }
    private val toc = listOf(TocEntry("Title Page", 0), TocEntry("Prologue", 7), TocEntry("1", 9))

    @Test
    fun aChapterIsItsPagePlusContinuationPages() {
        val starts = ChapterText.sectionStarts(chapters, toc)
        assertEquals(setOf(0, 2, 7, 9, 30), starts)
        assertEquals(7..8, ChapterText.pagesFor(7, starts, chapters.size)) // the Prologue's second file belongs to it
        assertEquals(9..29, ChapterText.pagesFor(9, starts, chapters.size)) // stops before the named "Also by" page
        assertEquals(2..6, ChapterText.pagesFor(2, starts, chapters.size))
        assertEquals(30..31, ChapterText.pagesFor(30, starts, chapters.size)) // the last section runs to the end
    }

    @Test
    fun sentencesInReadingOrderWithParagraphEnds() {
        val sentences = ChapterText.sentences(chapters, 7..8)
        assertEquals(
            listOf(SentenceId(7, 0), SentenceId(7, 1), SentenceId(7, 2), SentenceId(8, 0), SentenceId(8, 1)),
            sentences.map { it.id },
        )
        assertEquals(listOf("Prologue", "Yalb waited.", "The sea was calm.", "Dok laughed.", "Then he left."), sentences.map { it.text })
        assertEquals(listOf(true, false, true, false, true), sentences.map { it.endsParagraph }) // a heading ends a "paragraph"
    }

    @Test
    fun whenAChapterNeedsSyncing() {
        val chapter = BookChapter("Prologue", 251_000, 844_000, epubChapter = 7)
        val synced = SyncedChapter(3, 251_000, 844_000, engineVersion = 1, syncedAt = 0, sentenceCount = 5, loudnessMs = 0, alignMs = 0)
        assertTrue(ChapterText.isUpToDate(synced, chapter, engineVersion = 1))
        assertFalse(ChapterText.isUpToDate(null, chapter, engineVersion = 1)) // never synced
        assertFalse(ChapterText.isUpToDate(synced, chapter, engineVersion = 2)) // the aligner improved since
        assertFalse(ChapterText.isUpToDate(synced, chapter.copy(startMs = 250_000), engineVersion = 1)) // the chapter moved
    }

    @Test
    fun aBareNumberHeadingIsReadAsChapterN() {
        val heading = BookSentence(SentenceId(9, 0), "12", endsParagraph = true, isHeading = true)
        val line = BookSentence(SentenceId(9, 1), "12 ships sailed.", endsParagraph = false)
        assertEquals(listOf("Chapter 12", "12 ships sailed."), ChapterText.forAligner(listOf(heading, line)).map { it.text })
    }

    @Test
    fun onlyTheFirstNarratedChapterMayHaveAnIntro() {
        val chapters = listOf(
            BookChapter("Opening Credits", 0, 15_000),
            BookChapter("Dedication", 15_000, 29_000, epubChapter = 2),
            BookChapter("1", 29_000, 900_000, epubChapter = 7),
        )
        assertEquals(60_000L, ChapterText.firstStartWindowMs(chapters, 1))
        assertEquals(3_000L, ChapterText.firstStartWindowMs(chapters, 2))
    }

    /** Step 39c: one file per chapter (LibriVox): every file may start with its own spoken notice. */
    @Test
    fun aChapterThatStartsItsOwnFileMayHaveAnIntro() {
        val chapters = listOf(
            BookChapter("01", 0, 855_275, epubChapter = 2),
            BookChapter("02", 855_275, 2_013_701, epubChapter = 3),
            BookChapter("03", 2_013_701, 2_348_852, epubChapter = 4),
        )
        val fileStarts = listOf(0L, 855_275L, 2_013_701L)
        assertEquals(60_000L, ChapterText.firstStartWindowMs(chapters, 1, fileStarts))
        assertEquals(60_000L, ChapterText.firstStartWindowMs(chapters, 2, fileStarts))
        // One file with markers (Dawnshard): unchanged
        assertEquals(3_000L, ChapterText.firstStartWindowMs(chapters, 2, listOf(0L)))
    }
}
