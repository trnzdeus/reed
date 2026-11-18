package com.trnzdeus.reed.data

import com.trnzdeus.reed.data.BookmarkConversion.Span
import com.trnzdeus.reed.epub.SentenceId
import org.junit.Assert.assertEquals
import org.junit.Test

class BookmarkConversionTest {

    // Three chapters of 10 minutes; sentences start every 10 s, numbered within their chapter
    private val spans = listOf(Span(0, 600_000, synced = true), Span(600_000, 1_200_000, synced = false), Span(1_200_000, 1_800_000, synced = true))
    private val sentenceAt: (Long) -> SentenceId? = { ms -> SentenceId((ms / 600_000).toInt(), ((ms % 600_000) / 10_000).toInt()) }

    @Test
    fun aBookmarkInASyncedChapterBecomesTheSentenceSpokenAtThatTime() {
        val mark = AudioBookmark(positionMs = 125_400, createdAt = 7)
        assertEquals(listOf(BookmarkConversion.Conversion(mark, SentenceId(0, 12))), BookmarkConversion.plan(listOf(mark), spans, sentenceAt))
    }

    @Test
    fun aBookmarkInAChapterNotSyncedYetStaysAnAudioBookmark() {
        val inTwo = AudioBookmark(700_000, 1)
        val inThree = AudioBookmark(1_500_000, 2)
        val plan = BookmarkConversion.plan(listOf(inTwo, inThree), spans, sentenceAt)
        assertEquals(listOf(inThree), plan.map { it.bookmark }) // chapter 2's stays, nothing is lost
    }

    @Test
    fun aBookmarkOutsideEveryChapterOrWithNoSentenceStays() {
        val past = AudioBookmark(2_000_000, 1)
        val unknown = AudioBookmark(10_000, 2)
        assertEquals(emptyList<BookmarkConversion.Conversion>(), BookmarkConversion.plan(listOf(past, unknown), spans) { ms -> if (ms == 10_000L) null else sentenceAt(ms) })
    }

    @Test
    fun twoBookmarksOnOneSentenceBothConvertToIt() {
        val a = AudioBookmark(120_000, 1)
        val b = AudioBookmark(125_000, 2)
        assertEquals(listOf(SentenceId(0, 12), SentenceId(0, 12)), BookmarkConversion.plan(listOf(a, b), spans, sentenceAt).map { it.sentence })
    }

    @Test
    fun aChapterIsLookedUpByItsOwnRangeEndExclusive() {
        val atBoundary = AudioBookmark(600_000, 1) // the first moment of chapter 2 (not synced)
        assertEquals(0, BookmarkConversion.plan(listOf(atBoundary), spans, sentenceAt).size)
    }
}
