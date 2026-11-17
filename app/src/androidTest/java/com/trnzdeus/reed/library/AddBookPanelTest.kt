package com.trnzdeus.reed.library

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.ui.theme.ReedTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Step 42: the "Add a book" panel (an ebook, an audiobook, or both; audiobook alone not yet), its "Which files work" help
 * behind the "?", and the Shelf's kind filter. Made-up states shown inside the test: nothing is imported.
 */
@RunWith(AndroidJUnit4::class)
class AddBookPanelTest {

    @get:Rule val compose = createComposeRule()

    private var state by mutableStateOf<ImportUiState>(ImportUiState.Idle)
    private var kind by mutableStateOf<KindFilter>(KindFilter.All)
    private val calls = mutableListOf<String>()

    private val shelf = listOf(
        LibraryModel.describeEbook(Book("e", "An Ebook Test", "A", 0f, audioFileCount = 0), null, false),
        LibraryModel.describe(Book("b", "A Both Test", "A", 0f, audioFileCount = 1), null, false),
    )

    private fun show(adding: ImportUiState) {
        state = adding
        compose.setContent {
            ReedTheme(ReadingTheme.PAPER) {
                val books = LibraryModel.shelf(shelf, ShelfFilter.ALL, kind)
                LibraryScreen(
                    ui = LibraryUi(
                        deck = emptyList(), deckColors = emptyMap(), filter = ShelfFilter.ALL, kindFilter = kind,
                        counts = LibraryModel.counts(shelf), shelfRows = books.chunked(3), shelfCount = books.size, isEmpty = false,
                    ),
                    importState = state,
                    snackbarHostState = SnackbarHostState(),
                    onImportClick = {},
                    onCancelCopy = {},
                    onOpenBook = { _, _ -> }, onFilter = {}, onDeckBringForward = {}, onDeckSwiped = {},
                    importActions = ImportActions(
                        onChoose = { calls += "choose ${it.name}" },
                        onRemove = { calls += "remove ${it.name}" },
                        onAdd = { calls += "add" },
                        onClose = { calls += "close"; state = ImportUiState.Idle },
                        onHelpShown = { calls += "help" },
                    ),
                    onKindFilter = { kind = it },
                )
            }
        }
        compose.waitForIdle()
    }

    private val ebook = PickedEbook("jekyll-ebook-only-test.epub", "Jekyll Ebook-only Test", "Robert Louis Stevenson")
    private val audio = PickedAudio(12, "01.mp3", (6 * 60 + 12) * 60_000L)

    @Test
    fun anEmptyPanelOffersBothHalvesAndCantAddYet() {
        show(ImportUiState.Adding())
        compose.onNodeWithText("Add a book").assertExists()
        compose.onNodeWithText("EPUB").assertExists()
        compose.onNodeWithText("MP3 · M4A · M4B").assertExists()
        compose.onNodeWithText("Add one or both", substring = true).assertExists()
        compose.onNodeWithTag(IMPORT_ADD_TAG).assertIsNotEnabled()
        compose.onNodeWithContentDescription("Choose the ebook").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithContentDescription("Choose the audiobook").performClick()
        assertEquals(listOf("choose TEXT", "choose AUDIO"), calls)
    }

    @Test
    fun anEbookAloneCanBeAdded() {
        show(ImportUiState.Adding(ebook = ebook))
        compose.onNodeWithText("jekyll-ebook-only-test.epub").assertExists()
        compose.onNodeWithText("EBOOK").assertExists()
        compose.onNodeWithTag(IMPORT_ADD_TAG).assertIsEnabled().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Remove").performClick()
        assertEquals(listOf("add", "remove TEXT"), calls)
    }

    @Test
    fun anAudiobookAloneCanBeAdded() {
        show(ImportUiState.Adding(audio = audio))
        compose.onNodeWithText("12 files · 6 h 12 m").assertExists()
        compose.onNodeWithText("AUDIOBOOK").assertExists()
        compose.onNodeWithText("Audiobook-only books arrive in the next update.").assertDoesNotExist() // Step 42b
        compose.onNodeWithTag(IMPORT_ADD_TAG).assertIsEnabled().performClick()
        assertEquals(listOf("add"), calls)
    }

    @Test
    fun bothCanBeAdded() {
        show(ImportUiState.Adding(ebook = ebook, audio = audio))
        compose.onNodeWithText("BOTH").assertExists()
        compose.onNodeWithTag(IMPORT_ADD_TAG).assertIsEnabled()
    }

    @Test
    fun theHelpIsBehindTheQuestionMark() {
        show(ImportUiState.Adding())
        compose.onNodeWithText("Which files work").assertDoesNotExist()
        compose.onNodeWithTag(IMPORT_HELP_TAG).assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("same book and edition", substring = true).assertExists()
        compose.onNodeWithText("DRM-free", substring = true).assertExists()
        compose.onNodeWithText("Got it").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Add a book").assertExists()
        assertEquals(listOf("help"), calls)
    }

    @Test
    fun theKindFilterNamesItsChoicesAndFilters() {
        show(ImportUiState.Idle)
        compose.onNodeWithText("An Ebook Test").assertExists()
        compose.onNodeWithText("A Both Test").assertExists()
        compose.onNodeWithTag(KIND_FILTER_TAG + "EBOOK").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(KIND_FILTER_TAG + "EBOOK").assertIsSelected()
        compose.onNodeWithText("A Both Test").assertDoesNotExist()
        compose.onNodeWithTag(KIND_FILTER_TAG + "AUDIOBOOK").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("No audiobooks here yet.").assertExists()
        compose.onNodeWithTag(KIND_FILTER_TAG + "ALL").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("A Both Test").assertExists()
    }
}
