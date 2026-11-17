package com.trnzdeus.reed.book

import com.trnzdeus.reed.data.BookChapter
import org.junit.Assert.assertEquals
import org.junit.Test

/** Step 42b: the listening view's cover size, labels and toast words. */
class ListeningLayoutTest {

    private val chapters = listOf(
        BookChapter("Into the Primitive", 0, 1_506_980),
        BookChapter("The Law of Club and Fang", 1_506_980, 2_868_000),
        BookChapter("The Dominant Primordial Beast", 2_868_000, 4_000_000),
    )

    @Test
    fun theCoverTakesTheSpaceLeftBetween96And264Dp() {
        // the sheet open on a phone: little space, so the cover shrinks to what's left
        assertEquals(210f, ListeningLayout.coverHeightDp(spaceDp = 330f, textDp = 52f), 0.01f)
        // dragged down to the mini pill: lots of space, the cover stops at 264
        assertEquals(264f, ListeningLayout.coverHeightDp(spaceDp = 600f, textDp = 52f), 0.01f)
        // a tiny window: never under 96
        assertEquals(96f, ListeningLayout.coverHeightDp(spaceDp = 120f, textDp = 52f), 0.01f)
    }

    @Test
    fun theGroupIsCentredInTheSpace() {
        assertEquals(124f, ListeningLayout.groupTopDp(spaceTopDp = 100f, spaceDp = 300f, groupDp = 252f), 0.01f)
        assertEquals(100f, ListeningLayout.groupTopDp(spaceTopDp = 100f, spaceDp = 200f, groupDp = 252f), 0.01f) // never above
    }

    @Test
    fun anAudioBookmarkIsLabelledByItsChapterAndClock() {
        assertEquals("Ch 03 · 1:00:00", ListeningLayout.bookmarkLabel(chapters, 3_600_000))
        assertEquals("Ch 02 · 41:26", ListeningLayout.bookmarkLabel(chapters, 2_486_000))
        assertEquals("41:26", ListeningLayout.bookmarkLabel(emptyList(), 2_486_000))
        assertEquals("Bookmarked · Ch 2 · 41:26", ListeningLayout.bookmarkToast("Bookmarked", chapters, 2_486_000))
    }

    @Test
    fun theTopBarNamesTheChapterPlaying() {
        val numbered = { n: String -> "Chapter $n" }
        assertEquals("Chapter 2 · The Law of Club and Fang", ListeningLayout.chapterLabel(chapters, 2_000_000, numbered))
        assertEquals("Chapter 1 · Into the Primitive", ListeningLayout.chapterLabel(chapters, null, numbered)) // not played yet
        // one chapter for the whole book: just its name
        assertEquals("Call of the Wild Joined Test", ListeningLayout.chapterLabel(listOf(BookChapter("Call of the Wild Joined Test", 0, 9)), 5, numbered))
        assertEquals("", ListeningLayout.chapterLabel(emptyList(), 5, numbered))
    }
}
