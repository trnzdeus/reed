package com.trnzdeus.reed.library

import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.BookKind
import com.trnzdeus.reed.data.BookPart
import com.trnzdeus.reed.R
import com.trnzdeus.reed.data.ComicProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Step 48: comics in the Library (progress, the Continue card, the filter) and in the "Add a book" panel. */
class ComicLibraryTest {

    private fun comic(page: Int?, pages: Int = 12) = Book(
        "c", "Tidewatch", "", progress = page?.let { ComicProgress.of(it, pages) } ?: 0f, started = page != null,
        hasEbook = false, pageCount = pages, comicPage = page, comicAt = page?.let { 5L },
    )

    @Test
    fun aComicsProgressIsItsShareOfPagesAndItsCardCountsPagesLeft() {
        val reading = LibraryModel.describeComic(comic(page = 3), inDeck = true)
        assertEquals(BookStatus.READING, reading.status)
        assertEquals("33%", reading.percent)
        assertEquals("PAGE 4 OF 12", reading.chapterLine)
        assertEquals("8", reading.timeLeft)
        assertTrue(reading.pagesLeft)
        assertEquals(5L, reading.lastUsed) // the deck orders it by when it was read
        assertEquals(BookStatus.NEW, LibraryModel.describeComic(comic(page = null), inDeck = false).status)
        assertEquals(BookStatus.FINISHED, LibraryModel.describeComic(comic(page = 11), inDeck = false).status)
    }

    @Test
    fun theFilterHasAComicSegment() {
        assertEquals(listOf("ALL", "EBOOK", "AUDIOBOOK", "BOTH", "COMIC"), KindFilter.entries.map { it.key })
        val books = listOf(
            LibraryModel.describeComic(comic(page = 2), false),
            LibraryModel.describeEbook(Book("e", "E", "A", 0f, audioFileCount = 0), null, false),
        )
        assertEquals(listOf("c"), LibraryModel.shelf(books, ShelfFilter.ALL, KindFilter.Only(BookKind.COMIC)).map { it.id })
        assertEquals(R.string.shelf_empty_comic, KindWords.of(BookKind.COMIC).emptyShelf)
    }

    @Test
    fun aComicIsAddedOnItsOwn() {
        val comic = ImportUiState.Adding(comic = PickedComic("harbour.cbz", "Harbour", 24))
        assertEquals(BookKind.COMIC, comic.kind)
        assertTrue(comic.canAdd)
        assertTrue(comic.dimmed(BookPart.TEXT))
        assertTrue(comic.dimmed(BookPart.AUDIO))
        assertFalse(comic.dimmed(BookPart.PAGES))
        val ebook = ImportUiState.Adding(ebook = PickedEbook("a.epub", "A", ""))
        assertTrue(ebook.dimmed(BookPart.PAGES))
        assertFalse(ebook.dimmed(BookPart.TEXT))
        assertFalse(ImportUiState.Adding(readingComic = true).canAdd)
    }
}
