package com.trnzdeus.reed.library

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.ui.theme.ReedTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Removing a book from the Library: long-press → "Remove" → "Remove <title>?" → "Removed <title> · Undo". On the phone,
 * with made-up books shown inside the test (Reed's real library isn't touched, and nothing is deleted).
 */
@RunWith(AndroidJUnit4::class)
class LibraryRemoveTest {

    @get:Rule val compose = createComposeRule()

    private var ask by mutableStateOf<RemoveAsk?>(null)
    private var pending by mutableStateOf<BookRemoval.Pending?>(null)
    private val asked = mutableListOf<String>()
    private var undone = 0
    private var opened = 0

    private fun book(i: Int, title: String) = LibraryBook(
        book = Book("b$i", title, "Author $i", 0f), progress = 0f, status = BookStatus.NEW,
        percent = LibraryModel.percent(0f), lastUsed = 100L - i, chapterLine = null, timeLeft = null,
    )

    private fun show() {
        val books = listOf(book(0, "Salt and Starlight"), book(1, "The Lantern Keeper"), book(2, "A Quiet Map of Rivers"))
        compose.setContent {
            val shown = books.filter { it.id != pending?.bookId }
            val ui = LibraryUi(
                deck = emptyList(), deckColors = emptyMap(), filter = ShelfFilter.ALL, counts = LibraryModel.counts(shown),
                shelfRows = shown.chunked(3), shelfCount = shown.size, isEmpty = false,
            )
            ReedTheme(ReadingTheme.PAPER) {
                LibraryScreen(
                    ui = ui,
                    importState = ImportUiState.Idle,
                    snackbarHostState = SnackbarHostState(),
                    onImportClick = {}, onChooseAudio = {}, onCancelChooseAudio = {}, onCancelCopy = {},
                    onOpenBook = { _, _ -> opened++ },
                    onFilter = {}, onDeckBringForward = {}, onDeckSwiped = {},
                    removeAsk = ask,
                    pendingRemoval = pending,
                    onRemove = { b -> asked += b.id; ask = RemoveAsk(b.id, b.book.title, 406_000_000L) },
                    onRemoveConfirmed = { ask?.let { pending = BookRemoval.Pending(it.bookId, it.title) }; ask = null },
                    onRemoveCancelled = { ask = null },
                    onUndoRemove = { undone++; pending = null },
                )
            }
        }
        compose.waitForIdle()
    }

    private fun tile(title: String) = compose.onNodeWithContentDescription(title, substring = true)

    private fun openMenuOn(title: String) {
        tile(title).performTouchInput { longClick() }
        compose.waitForIdle()
    }

    @Test
    fun aLongPressShowsTheMenuAndATapStillOpens() {
        show()
        openMenuOn("The Lantern Keeper")
        compose.onNodeWithText("Remove").assertHeightIsAtLeast(48.dp)
        assertEquals("a long-press doesn't open the book", 0, opened)
    }

    @Test
    fun removeAsksFirstAndCancelKeepsTheBook() {
        show()
        openMenuOn("The Lantern Keeper")
        compose.onNodeWithText("Remove").performClick()
        compose.waitForIdle()
        assertEquals(listOf("b1"), asked)
        compose.onNodeWithText("Remove The Lantern Keeper?").assertExists()
        compose.onNodeWithText("406\u00A0MB", substring = true).assertExists() // a no-break space: the size never splits over two lines
        compose.onNodeWithText("Downloads", substring = true).assertExists()
        compose.onNodeWithText("Cancel").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        assertNull(ask)
        assertNull("nothing removed", pending)
        tile("The Lantern Keeper").assertExists()
    }

    @Test
    fun removedShowsUndoAndUndoBringsItBack() {
        show()
        openMenuOn("The Lantern Keeper")
        compose.onNodeWithText("Remove").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Remove").assertHeightIsAtLeast(48.dp).performClick() // the panel's button
        compose.waitForIdle()
        assertEquals("b1", pending?.bookId)
        tile("The Lantern Keeper").assertDoesNotExist()
        compose.onNodeWithText("Removed The Lantern Keeper").assertExists()
        compose.onNodeWithText("Undo").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        assertEquals(1, undone)
        tile("The Lantern Keeper").assertExists()
        assertTrue(asked == listOf("b1"))
    }
}
