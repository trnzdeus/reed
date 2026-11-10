package com.trnzdeus.reed.book

import org.junit.Assert.assertEquals
import org.junit.Test

/** The toast's and the Bookmarks tab's words: "Bookmarked · Ch 7 · 1:24:05". */
class BookmarkTextTest {
    @Test
    fun audioTimeReadsLikeAClock() {
        assertEquals("1:24:05", BookmarkText.clock(5_045_900))
        assertEquals("4:05", BookmarkText.clock(245_000))
        assertEquals("0:00", BookmarkText.clock(-3))
    }

    @Test
    fun unknownPartsAreLeftOut() {
        assertEquals("Bookmarked · Ch 7 · 1:24:05", BookmarkText.join("Bookmarked", "Ch 7", "1:24:05"))
        assertEquals("Bookmarked · Ch 7", BookmarkText.join("Bookmarked", "Ch 7", null))
        assertEquals("Bookmarked", BookmarkText.join("Bookmarked", null, null))
    }
}
