package com.trnzdeus.reed.library

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.ui.theme.ReedTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The import help ("Which files work"): it opens by itself the first time, the "?" opens it again, and "Got it" goes on
 * to choosing the audio. A made-up import shown inside the test: nothing is imported.
 */
@RunWith(AndroidJUnit4::class)
class ImportHelpTest {

    @get:Rule val compose = createComposeRule()

    private var state by mutableStateOf<ImportUiState>(ImportUiState.Idle)
    private var seen = 0
    private var cancelled = 0
    private var chose = 0

    private fun show(helpFirst: Boolean) {
        state = ImportUiState.ChooseAudio("Reed Omnibus Test", "Test Author", helpFirst)
        compose.setContent {
            ReedTheme(ReadingTheme.PAPER) {
                LibraryScreen(
                    ui = LibraryUi(
                        deck = emptyList(), deckColors = emptyMap(), filter = ShelfFilter.ALL, counts = LibraryModel.counts(emptyList()),
                        shelfRows = emptyList(), shelfCount = 0, isEmpty = true,
                    ),
                    importState = state,
                    snackbarHostState = SnackbarHostState(),
                    onImportClick = {},
                    onChooseAudio = { chose++ },
                    onCancelChooseAudio = { cancelled++; state = ImportUiState.Idle },
                    onCancelCopy = {},
                    onOpenBook = { _, _ -> }, onFilter = {}, onDeckBringForward = {}, onDeckSwiped = {},
                    onImportHelpSeen = {
                        seen++
                        (state as? ImportUiState.ChooseAudio)?.let { state = it.copy(helpFirst = false) }
                    },
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun theFirstTimeTheHelpComesFirst() {
        show(helpFirst = true)
        compose.onNodeWithText("Which files work").assertExists()
        compose.onNodeWithText("same book and edition", substring = true).assertExists()
        compose.onNodeWithText("unabridged", substring = true).assertExists()
        compose.onNodeWithText("DRM-free", substring = true).assertExists()
        compose.onNodeWithText("select all of them", substring = true).assertExists()
        compose.onNodeWithText("omnibus", substring = true).assertExists()
        compose.onNodeWithText("Got it").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        assertEquals("remembered as seen", 1, seen)
        compose.onNodeWithText("Now choose the audiobook").assertExists()
        compose.onNodeWithText("Choose audio").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, chose)
    }

    @Test
    fun laterTheQuestionMarkOpensIt() {
        show(helpFirst = false)
        compose.onNodeWithText("Now choose the audiobook").assertExists()
        compose.onNodeWithText("Which files work").assertDoesNotExist()
        compose.onNodeWithTag(IMPORT_HELP_TAG).assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Which files work").assertExists()
        compose.onNodeWithText("Got it").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Now choose the audiobook").assertExists()
        assertEquals("already seen: not marked again", 0, seen)
        compose.onNodeWithText("Cancel").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        assertEquals(1, cancelled)
    }
}
