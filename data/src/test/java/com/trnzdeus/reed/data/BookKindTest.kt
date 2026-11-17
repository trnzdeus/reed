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
}
