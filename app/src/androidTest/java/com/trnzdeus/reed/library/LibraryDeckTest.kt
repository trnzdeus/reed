package com.trnzdeus.reed.library

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.ui.theme.ReedTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Continue deck's gestures, on the phone, with made-up books (Reed's real library isn't touched: the screen is
 * shown inside the test with its own data).
 */
@RunWith(AndroidJUnit4::class)
class LibraryDeckTest {

    @get:Rule val compose = createComposeRule()

    private val titles = listOf("Salt and Starlight", "The Lantern Keeper", "A Quiet Map of Rivers")

    private fun book(i: Int, title: String, progress: Float) = LibraryBook(
        book = Book("b$i", title, "Author $i", progress, started = progress > 0f),
        progress = progress,
        status = if (progress > 0f) BookStatus.READING else BookStatus.NEW,
        percent = LibraryModel.percent(progress),
        lastUsed = 100L - i,
        chapterLine = if (progress > 0f) "CH 0$i · 1:24:05" else null,
        timeLeft = if (progress > 0f) "1:2$i" else null,
    )

    private var order by mutableStateOf(listOf("b0", "b1", "b2"))
    private val opened = mutableListOf<String>()

    private fun show() {
        // Three books in progress for the deck, plus nine new ones so the page is long enough to scroll
        val books = titles.mapIndexed { i, t -> book(i, t, 0.2f + i * 0.2f) } + (3 until 12).map { book(it, "New book $it", 0f) }
        compose.setContent {
            val byId = books.associateBy { it.id }
            val ui = LibraryUi(
                deck = order.map { byId.getValue(it) },
                deckColors = mapOf("b0" to 0, "b1" to 1, "b2" to 2),
                filter = ShelfFilter.ALL,
                counts = LibraryModel.counts(books),
                shelfRows = books.chunked(3),
                shelfCount = books.size,
                isEmpty = false,
            )
            ReedTheme(ReadingTheme.PAPER) {
                LibraryScreen(
                    ui = ui,
                    importState = ImportUiState.Idle,
                    snackbarHostState = SnackbarHostState(),
                    onImportClick = {}, onChooseAudio = {}, onCancelChooseAudio = {}, onCancelCopy = {},
                    onOpenBook = { book, _ -> opened += book.id },
                    onFilter = {},
                    onDeckBringForward = { order = LibraryModel.bringForward(order, it) },
                    onDeckSwiped = { order = LibraryModel.cycle(order) },
                )
            }
        }
    }

    private fun card(title: String) = compose.onNodeWithContentDescription("$title,", substring = true)

    @Test
    fun tappingTheFrontCardOpensTheBook() {
        show()
        card(titles[0]).performTouchInput { click(center) }
        compose.waitForIdle()
        assertEquals(listOf("b0"), opened)
    }

    @Test
    fun tappingAPeekingCardBringsItForward() {
        show()
        // The third card peeks out highest: tap the strip of it that shows above the others
        card(titles[2]).performTouchInput { click(Offset(centerX, top + 24.dp.toPx())) }
        compose.waitForIdle()
        assertEquals(listOf("b2", "b0", "b1"), order)
        assertTrue("tapping a peeking card mustn't open it", opened.isEmpty())
    }

    @Test
    fun swipingTheFrontCardSendsItToTheBack() {
        show()
        card(titles[0]).performTouchInput { swipeLeft() }
        compose.mainClock.advanceTimeBy(1_000) // the fly-out (260 ms) and the cards gliding into place
        compose.waitForIdle()
        assertEquals(listOf("b1", "b2", "b0"), order)
        assertTrue("a swipe mustn't open the book", opened.isEmpty())
    }

    @Test
    fun draggingUpOverTheDeckScrollsThePage() {
        show()
        val before = compose.onNodeWithText("Your").fetchSemanticsNode().positionInRoot.y
        card(titles[0]).performTouchInput { swipeUp(startY = bottom - 10f, endY = top - 200f) }
        compose.waitForIdle()
        val after = runCatching { compose.onNodeWithText("Your").fetchSemanticsNode().positionInRoot.y }.getOrNull()
        assertTrue("the page should have scrolled (title at $before → $after)", after == null || after < before - 50f)
        assertEquals("a vertical drag mustn't cycle the deck", listOf("b0", "b1", "b2"), order)
        assertTrue(opened.isEmpty())
    }
}
