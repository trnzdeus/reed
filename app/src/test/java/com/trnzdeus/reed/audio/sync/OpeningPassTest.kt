package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.audio.BookSections
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.TextRange
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.epub.TocEntry
import com.trnzdeus.reed.sync.chapters.OpeningCheck
import com.trnzdeus.reed.sync.chapters.TextSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** R3: where the listening check goes in the plan, and which chapters it doubts. */
class OpeningPassTest {

    private val book = List(4) { i -> BookChapter("Part $i", i * 60_000L, (i + 1) * 60_000L, i, "Chapter $i") }

    @Test
    fun theCheckComesRightAfterWhatYouAreWaitingForAndBeforeTheRest() {
        val picks = SyncPlan.order(SyncPlan.BookState("b", book, upToDate = emptySet(), playing = 1, needsOpening = true))
        assertEquals(listOf(1, 2), picks.takeWhile { it.kind == SyncPlan.Kind.NOW }.map { it.audioChapter })
        val opening = picks[2]
        assertTrue(opening.opening)
        assertEquals(SyncPlan.Kind.AHEAD, opening.kind)
        // and only once, only when needed
        assertEquals(1, picks.count { it.opening })
        assertTrue(SyncPlan.order(SyncPlan.BookState("b", book, upToDate = emptySet())).none { it.opening })
    }

    @Test
    fun aFailedCheckIsNotPickedAgainButTheChaptersStillAre() {
        val state = SyncPlan.BookState("b", book, upToDate = emptySet(), needsOpening = true)
        assertTrue(SyncPlan.next(listOf(state), ahead = true)!!.opening)
        val next = SyncPlan.next(listOf(state), ahead = true, skipOpenings = setOf("b"))!!
        assertEquals(false, next.opening)
        assertEquals(0, next.audioChapter)
    }

    private fun section(i: Int, words: Int) = BookSections.Section(
        TocEntry("Chapter $i", i),
        TextSection("Chapter $i", words),
        TextRange(SentenceId(i, 0), SentenceId(i + 1, 0)),
        "Chapter $i",
    )

    @Test
    fun aChapterIsDoubtedOnlyWhenItsOpeningSoundsLikeOtherText() {
        val sections = List(4) { section(it, 2_000) }
        val chapters = sections.mapIndexed { i, s -> BookSections.bookChapter("Part $i", i * 60_000L, (i + 1) * 60_000L, s) }
        fun v(kind: OpeningCheck.Kind, best: Int?) = OpeningCheck.Verdict(kind, best, 0.5, null, 0.1, 100)
        val verdicts = mapOf(
            0L to v(OpeningCheck.Kind.CLEAR, 0), // agrees
            60_000L to v(OpeningCheck.Kind.UNSURE, 3), // heard as other text: doubted
            120_000L to v(OpeningCheck.Kind.NOT_HEARD, null), // nothing heard: no say
            // (chapter 3: never heard)
        )
        val doubts = OpeningPass.doubtsOf(chapters, sections, verdicts)
        assertEquals(setOf(OpeningDoubts.Key.of(chapters[1])), doubts.keys)

        OpeningDoubts.set("b", doubts)
        assertTrue(OpeningDoubts.apply("b", chapters[1], SyncStatus.Synced) is SyncStatus.Unsure)
        assertEquals(SyncStatus.Synced, OpeningDoubts.apply("b", chapters[0], SyncStatus.Synced))
        assertNull(OpeningDoubts.reason("other", chapters[1]))
        // the same audio paired with other text is judged afresh (not doubted by the old key)
        assertNull(OpeningDoubts.reason("b", chapters[1].copy(epubChapter = 3, epubEnd = 4)))
        OpeningDoubts.set("b", emptyMap())

        // saved and read back (after a restart, the doubts come from the book's file, nothing heard again)
        val text = OpeningPass.format(verdicts, doubts)
        assertEquals(verdicts.keys, OpeningPass.readVerdicts(text).keys)
        assertEquals(verdicts.getValue(60_000L).copy(bestScore = 0.5), OpeningPass.readVerdicts(text).getValue(60_000L))
        assertEquals(doubts, OpeningPass.readDoubts(text))
        // made with another rule: ignored (heard again)
        assertTrue(OpeningPass.readVerdicts(text.replaceFirst(Regex("rule \\d+"), "rule 0")).isEmpty())
        // read lazily the first time a book is asked about
        OpeningDoubts.saved = { id -> if (id == "c") OpeningPass.readDoubts(text) else emptyMap() }
        assertTrue(OpeningDoubts.reason("c", chapters[1]) != null)
        OpeningDoubts.saved = null
    }
}
