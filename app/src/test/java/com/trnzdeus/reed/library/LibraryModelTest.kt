package com.trnzdeus.reed.library

import com.trnzdeus.reed.data.AudioPosition
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.BookChapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryModelTest {

    private val hour = 3_600_000L
    /** One 7-hour file, three chapters: credits, "Chapter 1" (EPUB title), and an audio title "18". */
    private val facts = AudioFacts(
        listOf(7 * hour),
        listOf(
            BookChapter("Opening Credits", 0, 60_000),
            BookChapter("1", 60_000, 3 * hour, epubChapter = 3, epubTitle = "Chapter 1"),
            BookChapter("18", 3 * hour, 7 * hour, epubChapter = 25),
        ),
    )

    private fun book(
        progress: Float = 0f,
        started: Boolean = false,
        bookmarkAt: Long? = null,
        listening: AudioPosition? = null,
        listenedAt: Long? = null,
        speed: Float = 1f,
        id: String = "b",
    ) = Book(id, "Title", "Author", progress, started = started, bookmarkAt = bookmarkAt, listening = listening,
        listenedAt = listenedAt, speed = speed, audioFileCount = 1)

    @Test
    fun theRealProgressIsWhicheverHappenedLast() {
        // The bug: read to 7%, then listened up to 80% (5.6 h of 7) → the Library must say 80%, not 7%
        val listenedLater = book(0.07f, true, bookmarkAt = 100, listening = AudioPosition(0, (5.6 * hour).toLong()), listenedAt = 200)
        assertEquals(0.8f, LibraryModel.realProgress(listenedLater, facts), 0.001f)
        // Read later than listened: the reading % wins
        val readLater = listenedLater.copy(bookmarkAt = 300)
        assertEquals(0.07f, LibraryModel.realProgress(readLater, facts), 0.001f)
        // Length unknown: fall back to the reading %
        assertEquals(0.07f, LibraryModel.realProgress(listenedLater, null), 0.001f)
        // Listened, never read
        assertEquals(0.5f, LibraryModel.realProgress(book(listening = AudioPosition(0, (3.5 * hour).toLong()), listenedAt = 5), facts), 0.001f)
    }

    @Test
    fun statusAndLabels() {
        assertEquals(BookStatus.NEW, LibraryModel.status(book(), 0f))
        assertEquals(BookStatus.READING, LibraryModel.status(book(started = true), 0f))
        assertEquals(BookStatus.READING, LibraryModel.status(book(listening = AudioPosition(0, 5)), 0f))
        assertEquals(BookStatus.FINISHED, LibraryModel.status(book(started = true), 1f))
        assertEquals("42%", LibraryModel.percent(0.429f))
        assertEquals("99%", LibraryModel.percent(0.998f)) // rounded down: only finished is 100%
        assertEquals("0%", LibraryModel.percent(0f))
    }

    @Test
    fun chapterLabelUsesTheNumberInTheName() {
        assertEquals("CH 01", LibraryModel.chapterLabel(facts.chapters, 2 * hour))
        assertEquals("CH 18", LibraryModel.chapterLabel(facts.chapters, 5 * hour))
        assertEquals("Opening Credits", LibraryModel.chapterLabel(facts.chapters, 10_000)) // Step 48: not a chapter, its name
        assertNull(LibraryModel.chapterLabel(emptyList(), 0))
    }

    @Test
    fun timeLeftIsDividedByTheSpeed() {
        // 2 h 20 min of audio left: at 1× "2:20", at 1.75× 80 min = "1:20", at 2× 70 min = "1:10"
        val total = 7 * hour
        val position = total - (2 * hour + 20 * 60_000)
        assertEquals("2:20", LibraryModel.timeLeft(total, position, 1f))
        assertEquals("1:20", LibraryModel.timeLeft(total, position, 1.75f))
        assertEquals("1:10", LibraryModel.timeLeft(total, position, 2f))
        assertEquals("0:00", LibraryModel.timeLeft(total, total, 1f))
    }

    @Test
    fun theDeckCardShowsChapterPlaceAndTimeLeft() {
        val b = book(0.07f, true, bookmarkAt = 1, listening = AudioPosition(0, 5 * hour + 51 * 60_000 + 2_000), listenedAt = 2, speed = 1.75f)
        val described = LibraryModel.describe(b, facts, inDeck = true)
        assertEquals("CH 18 · 5:51:02", described.chapterLine)
        assertEquals("0:39", described.timeLeft) // 1:08:58 left ÷ 1.75 = 39.4 min, rounded down like a countdown
        assertEquals("83%", described.percent)
        // Not in the deck: no extra lines
        assertNull(LibraryModel.describe(b, facts, inDeck = false).chapterLine)
    }

    @Test
    fun deckHoldsUpToThreeBooksInProgressMostRecentFirst() {
        fun lb(id: String, status: BookStatus, used: Long) =
            LibraryBook(book(id = id), 0.5f, status, "50%", used)
        val books = listOf(
            lb("a", BookStatus.READING, 10), lb("b", BookStatus.READING, 40), lb("c", BookStatus.NEW, 99),
            lb("d", BookStatus.READING, 30), lb("e", BookStatus.FINISHED, 50), lb("f", BookStatus.READING, 20),
        )
        assertEquals(listOf("b", "d", "f"), LibraryModel.deck(books))
        assertEquals(
            mapOf(ShelfFilter.ALL to 6, ShelfFilter.READING to 4, ShelfFilter.FINISHED to 1, ShelfFilter.TO_START to 1),
            LibraryModel.counts(books),
        )
    }

    @Test
    fun cyclingAndBringingForward() {
        val order = listOf("a", "b", "c")
        assertEquals(listOf("b", "c", "a"), LibraryModel.cycle(order))
        assertEquals(listOf("c", "a", "b"), LibraryModel.bringForward(order, "c"))
        assertEquals(order, LibraryModel.bringForward(order, "zz"))
        assertEquals(listOf("a"), LibraryModel.cycle(listOf("a")))
        // A library update keeps the user's order; a new book joins at the back, a gone one leaves
        assertEquals(listOf("c", "a", "d"), LibraryModel.keepOrder(listOf("c", "a", "b"), listOf("a", "c", "d")))
    }

    @Test
    fun whenReadingWasLastTheBookmarksPlaceInTheAudioIsUsed() {
        // Read last, at 80% of the TEXT; the sync map puts that sentence at 5:00:00 of the audio (not 80% of 7 h = 5:36)
        val b = book(0.8f, true, bookmarkAt = 300, listening = AudioPosition(0, hour), listenedAt = 200)
        val withMap = facts.copy(bookmarkMs = 5 * hour)
        assertEquals(5 * hour, LibraryModel.audioPosition(b, withMap, 0.8f))
        assertEquals("CH 18 · 5:00:00", LibraryModel.describe(b, withMap, inDeck = true).chapterLine)
        // No sync map place known: the rough estimate from the %
        assertEquals((0.8f * 7 * hour).toLong(), LibraryModel.audioPosition(b, facts, 0.8f))
    }
}
