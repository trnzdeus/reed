package com.trnzdeus.reed.library

import com.trnzdeus.reed.data.BookKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Step 42b: an audiobook alone without a picture gets oxblood or cream; other books keep their six colours. */
class GeneratedCoverTest {

    @Test
    fun anAudiobookChoosesBetweenTwoStylesAndAlwaysTheSameOne() {
        assertEquals(2, GeneratedCover.stylesFor(BookKind.AUDIOBOOK))
        assertEquals(6, GeneratedCover.stylesFor(BookKind.BOTH))
        assertEquals(6, GeneratedCover.stylesFor(BookKind.EBOOK))
        val ids = (1..200).map { "book-$it" }
        val picks = ids.map { GeneratedCover.styleIndex(it, BookKind.AUDIOBOOK) }
        assertTrue(picks.all { it in 0..1 })
        assertEquals(setOf(0, 1), picks.toSet()) // both are used
        assertEquals(picks, ids.map { GeneratedCover.styleIndex(it, BookKind.AUDIOBOOK) }) // same book → same cover
    }

    @Test
    fun otherBooksKeepTheColourTheyHadBefore() {
        // (the old choice was the id's hash among the six styles: unchanged, so no cover changes colour)
        for (id in listOf("a", "b", "dawnshard", "7b1c")) assertEquals(Math.floorMod(id.hashCode(), 6), GeneratedCover.styleIndex(id, BookKind.BOTH))
    }
}
