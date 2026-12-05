package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.audio.BookSections
import com.trnzdeus.reed.data.SyncedChapter
import com.trnzdeus.reed.data.TextRange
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
        // Step 41e: sections are sentence ranges; with a contents list of whole files they are exactly the old page ranges
        val sections = BookSections.of(chapters, toc).associate { it.entry.title to it.range }
        assertEquals(listOf("Title Page", "Dedication", "Prologue", "1", "Also By"), BookSections.of(chapters, toc).map { it.entry.title })
        assertEquals(TextRange.ofPages(7, 9), sections["Prologue"]) // the Prologue's second file belongs to it
        assertEquals(TextRange.ofPages(9, 30), sections["1"]) // stops before the named "Also by" page
        assertEquals(TextRange.ofPages(2, 7), sections["Dedication"])
        assertEquals(TextRange.ofPages(30, null), sections["Also By"]) // the last section runs to the end
        assertTrue(sections.values.all { it.wholeFiles })
    }

    @Test
    fun sentencesInReadingOrderWithParagraphEnds() {
        val sentences = ChapterText.sentences(chapters, TextRange.ofPages(7, 9))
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
        // Step 41e: a sync saved before database 22 (no text range) still fits a chapter of whole files, not a part of a file
        assertTrue(ChapterText.isUpToDate(synced, chapter.copy(epubEnd = 9), engineVersion = 1))
        assertFalse(ChapterText.isUpToDate(synced, chapter.copy(startSentence = 40, epubEnd = 9), engineVersion = 1))
        // ...and one saved with a range fits only that range
        val ranged = synced.copy(text = TextRange(SentenceId(7, 40), SentenceId(9, 0)))
        assertTrue(ChapterText.isUpToDate(ranged, chapter.copy(startSentence = 40, epubEnd = 9), engineVersion = 1))
        assertFalse(ChapterText.isUpToDate(ranged, chapter.copy(startSentence = 41, epubEnd = 9), engineVersion = 1))
    }

    /** R2: the sweep runs only on a sync made for this exact pairing, judged confident. */
    @Test
    fun theHighlightNeedsAConfidentSyncOfThisPairing() {
        val range = TextRange(SentenceId(7, 0), SentenceId(9, 0))
        val chapter = BookChapter("Prologue", 251_000, 844_000, epubChapter = 7, epubEnd = 9)
        val synced = SyncedChapter(3, 251_000, 844_000, engineVersion = 1, syncedAt = 0, sentenceCount = 5, loudnessMs = 0, alignMs = 0, text = range, words = 1_500)
        assertTrue(ChapterText.mayHighlight(synced, chapter)) // 152 wpm
        assertTrue(ChapterText.mayHighlight(synced.copy(engineVersion = 0), chapter)) // an older engine's: kept while it's redone
        assertFalse(ChapterText.mayHighlight(null, chapter)) // still preparing
        assertFalse(ChapterText.mayHighlight(synced, null))
        // the chapters were found again: the audio stretch or the text changed, so the old times belong to another pairing
        assertFalse(ChapterText.mayHighlight(synced, chapter.copy(startMs = 223_000)))
        assertFalse(ChapterText.mayHighlight(synced, chapter.copy(endMs = 900_000)))
        assertFalse(ChapterText.mayHighlight(synced, chapter.copy(startSentence = 3)))
        // unsure: the text and the audio don't fit at any narrator's pace
        assertFalse(ChapterText.mayHighlight(synced.copy(words = 9_000), chapter)) // 912 wpm
        // Razorblade's credits track: 28 s of audio with a 493-word chapter
        val credits = BookChapter("Chapter 1", 0, 28_000, epubChapter = 7, epubEnd = 9)
        assertFalse(ChapterText.mayHighlight(synced.copy(startMs = 0, endMs = 28_000, words = 493), credits))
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
