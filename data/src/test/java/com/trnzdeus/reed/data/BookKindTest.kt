package com.trnzdeus.reed.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Step 42: a book's kind follows from its files, never from a setting. */
class BookKindTest {
    @Test
    fun theKindFollowsFromWhichFilesTheBookHas() {
        assertEquals(BookKind.BOTH, BookKind.of(hasEbook = true, hasAudio = true))
        assertEquals(BookKind.EBOOK, BookKind.of(hasEbook = true, hasAudio = false))
        assertEquals(BookKind.AUDIOBOOK, BookKind.of(hasEbook = false, hasAudio = true))
        assertNull(BookKind.of(hasEbook = false, hasAudio = false))
    }

    @Test
    fun aBooksKindChangesWhenItsFilesDo() {
        val ebook = Book(id = "b", title = "T", author = "", progress = 0f, audioFileCount = 0)
        assertEquals(BookKind.EBOOK, ebook.kind)
        assertEquals(BookKind.BOTH, ebook.copy(audioFileCount = 10).kind) // its audiobook added later (Step 43)
        assertEquals(BookKind.AUDIOBOOK, ebook.copy(hasEbook = false, audioFileCount = 1).kind)
    }

    @Test
    fun aBookWithPagesIsAComicAndNothingElse() {
        assertEquals(BookKind.COMIC, BookKind.of(hasEbook = false, hasAudio = false, hasPages = true))
        assertNull(BookKind.of(hasEbook = true, hasAudio = false, hasPages = true)) // never paired (design.md "Comics")
        val comic = Book(id = "c", title = "C", author = "", progress = 0f, hasEbook = false, pageCount = 24)
        assertEquals(BookKind.COMIC, comic.kind)
        assertEquals(listOf(BookKind.EBOOK, BookKind.AUDIOBOOK, BookKind.BOTH, BookKind.COMIC), BookKind.entries) // the filter's order
    }

    @Test
    fun aComicsProgressCountsThePageYoureOn() {
        assertEquals(1f / 12, ComicProgress.of(0, 12), 1e-6f)
        assertEquals(4f / 12, ComicProgress.of(3, 12), 1e-6f) // page 4 of 12 = 33%
        assertEquals(1f, ComicProgress.of(11, 12), 1e-6f) // the last page = finished
        assertEquals(0f, ComicProgress.of(0, 0), 0f)
    }
}
