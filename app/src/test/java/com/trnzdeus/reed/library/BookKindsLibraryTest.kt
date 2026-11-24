package com.trnzdeus.reed.library

import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.BookKind
import com.trnzdeus.reed.data.BookPart
import com.trnzdeus.reed.epub.SentenceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Step 42: the Shelf's kind filter, reading times, and an ebook-only book's Continue card. */
class BookKindsLibraryTest {

    private fun book(id: String, audio: Int, progress: Float = 0f, started: Boolean = false, hasEbook: Boolean = true) =
        Book(id, "T $id", "A", progress, started = started, bookmark = if (started) SentenceId(4, 0) else null,
            bookmarkAt = if (started) 1L else null, audioFileCount = audio, hasEbook = hasEbook)

    private val books = listOf(
        LibraryModel.describe(book("both-new", audio = 1), null, false),
        LibraryModel.describe(book("both-reading", audio = 1, progress = 0.4f, started = true), null, false),
        LibraryModel.describeEbook(book("ebook-new", audio = 0), null, false),
        LibraryModel.describeEbook(book("ebook-done", audio = 0, progress = 1f, started = true), null, false),
        LibraryModel.describe(book("audio-reading", audio = 3, progress = 0.2f, started = true, hasEbook = false), null, false),
    )

    private fun ids(filter: ShelfFilter, kind: KindFilter) = LibraryModel.shelf(books, filter, kind).map { it.id }

    @Test
    fun theKindFilterCombinesWithTheChips() {
        assertEquals(books.map { it.id }, ids(ShelfFilter.ALL, KindFilter.All))
        assertEquals(listOf("ebook-new", "ebook-done"), ids(ShelfFilter.ALL, KindFilter.Only(BookKind.EBOOK)))
        assertEquals(listOf("audio-reading"), ids(ShelfFilter.ALL, KindFilter.Only(BookKind.AUDIOBOOK)))
        assertEquals(listOf("both-new", "both-reading"), ids(ShelfFilter.ALL, KindFilter.Only(BookKind.BOTH)))
        assertEquals(listOf("both-reading", "audio-reading"), ids(ShelfFilter.READING, KindFilter.All))
        assertEquals(listOf("ebook-done"), ids(ShelfFilter.FINISHED, KindFilter.Only(BookKind.EBOOK)))
        assertEquals(listOf("ebook-new"), ids(ShelfFilter.TO_START, KindFilter.Only(BookKind.EBOOK)))
        assertTrue("an empty result", ids(ShelfFilter.FINISHED, KindFilter.Only(BookKind.AUDIOBOOK)).isEmpty())
        // The chips' counts are for the whole library, whatever the kind filter
        assertEquals(5, LibraryModel.counts(books)[ShelfFilter.ALL])
    }

    /** Built to grow (a comic kind later): every kind gets a filter choice, and is found from its own parts. */
    @Test
    fun everyKindHasAFilterChoiceAndIsFoundFromItsParts() {
        assertEquals(listOf(KindFilter.All) + BookKind.entries.map { KindFilter.Only(it) }, KindFilter.entries)
        assertEquals(BookKind.entries.size, BookKind.entries.map { it.parts }.toSet().size) // no two kinds share their parts
        BookKind.entries.forEach { assertEquals(it, BookKind.of(it.parts)) }
        assertNull(BookKind.of(emptySet<BookPart>()))
        assertEquals(listOf("ALL", "EBOOK", "AUDIOBOOK", "BOTH", "COMIC"), KindFilter.entries.map { it.key }) // Step 48: the comic segment
    }

    @Test
    fun readingTimeIsWordsAt230AMinuteRoundedUp() {
        assertEquals(0, LibraryModel.readingMinutes(0))
        assertEquals(1, LibraryModel.readingMinutes(1))
        assertEquals(1, LibraryModel.readingMinutes(230))
        assertEquals(2, LibraryModel.readingMinutes(231))
        assertEquals(19, LibraryModel.readingMinutes(4_300)) // 18.7 → "19 MIN"
        // Time left to read: 69,000 words, a quarter read → 51,750 words → 225 min = 3:45 (speed plays no part)
        assertEquals("3:45", LibraryModel.readingLeft(69_000, 0.25f))
        assertEquals("0:00", LibraryModel.readingLeft(69_000, 1f))
    }

    private val text = TextFacts(
        listOf(
            TextChapter(SentenceId(1, 0), 300, null), // a title page: no number
            TextChapter(SentenceId(2, 0), 4_000, 1),
            TextChapter(SentenceId(2, 80), 3_000, 2), // starts inside a file (Step 41e)
            TextChapter(SentenceId(5, 0), 2_700, 14),
        ),
    )

    @Test
    fun theChapterNumberComesFromItsNameElseItsPlace() {
        assertNull(LibraryModel.textChapterNumber(text, SentenceId(0, 3)))  // before the first chapter
        assertNull(LibraryModel.textChapterNumber(text, SentenceId(1, 5))) // Step 48: the title page isn't a chapter (no number)
        assertEquals(1, LibraryModel.textChapterNumber(text, SentenceId(2, 79)))
        assertEquals(2, LibraryModel.textChapterNumber(text, SentenceId(2, 80)))
        assertEquals(14, LibraryModel.textChapterNumber(text, SentenceId(9, 0)))
    }

    @Test
    fun anEbookOnlyCardShowsChapterPercentAndReadingTime() {
        val ebook = book("e", audio = 0, progress = 0.73f, started = true).copy(bookmark = SentenceId(5, 12))
        val card = LibraryModel.describeEbook(ebook, text, inDeck = true)
        assertEquals("CH 14 · 73%", card.chapterLine)
        assertEquals("0:12", card.timeLeft) // 10,000 words × 27% left ≈ 2,700 words ÷ 230 a minute = 11.7 → 12 min
        assertTrue(card.toRead)
        // Not read yet: only the percentage, and no time
        val early = LibraryModel.describeEbook(ebook, null, inDeck = true)
        assertEquals("73%", early.chapterLine)
        assertNull(early.timeLeft)
    }

    @Test
    fun numbersAreReadFromChapterNames() {
        assertEquals(14, TextFactsLoader.numberIn("Chapter 14"))
        assertEquals(14, TextFactsLoader.numberIn("Chapter XIV"))
        assertEquals(61, TextFactsLoader.numberIn("Chapter LXI"))
        assertEquals(3, TextFactsLoader.numberIn("Stave Three: The Second of the Three Spirits"))
        assertEquals(7, TextFactsLoader.numberIn("7"))
        assertNull(TextFactsLoader.numberIn("Story of the Door"))
        assertNull(TextFactsLoader.numberIn("Prologue"))
        assertNull(TextFactsLoader.numberIn("Dr. Lanyon’s Narrative")) // "Dr" isn't a chapter label, no stray roman numeral
    }
}
