package com.trnzdeus.reed.library

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.PrepareMode
import com.trnzdeus.reed.data.PrepareSettings
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.ui.theme.ReedTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Step 31's Library panels with made-up state (nothing is imported or saved): the ask-once panel and Settings. */
@RunWith(AndroidJUnit4::class)
class PreparePanelsTest {

    @get:Rule val compose = createComposeRule()

    private var ask by mutableStateOf<String?>(null)
    private var settings by mutableStateOf(PrepareSettings())
    private val answers = mutableListOf<PrepareSettings>()

    private fun show() {
        compose.setContent {
            ReedTheme(ReadingTheme.PAPER) {
                LibraryScreen(
                    ui = LibraryUi(
                        deck = emptyList(), deckColors = emptyMap(), filter = ShelfFilter.ALL, counts = LibraryModel.counts(emptyList()),
                        shelfRows = emptyList(), shelfCount = 0, isEmpty = true,
                    ),
                    importState = ImportUiState.Idle,
                    snackbarHostState = SnackbarHostState(),
                    onImportClick = {}, onChooseAudio = {}, onCancelChooseAudio = {}, onCancelCopy = {},
                    onOpenBook = { _, _ -> }, onFilter = {}, onDeckBringForward = {}, onDeckSwiped = {},
                    askPrepare = ask,
                    preparing = settings,
                    onPrepareAnswered = { answers += it; ask = null },
                    onPreparingChanged = { settings = it },
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun theAskOncePanelOffersBothWaysAndTheSwitches() {
        ask = "new-book"
        show()
        compose.onNodeWithText("How should Reed prepare your books?").assertExists()
        compose.onNodeWithText("Automatically").assertExists()
        compose.onNodeWithText("Reed gets the whole book ready in the background, starting where you are").assertExists()
        compose.onNodeWithText("Reed prepares only the chapters you open or pick").assertExists()
        compose.onNodeWithText("CHANGE THIS ANY TIME IN SETTINGS").assertExists()
        compose.onNodeWithText("Only while charging").assertExists()
        compose.onNodeWithText("Pause below 20%").assertExists()
        // Choose "I'll pick chapters" (the row is big enough), turn on "Only while charging", Done
        compose.onNodeWithText("I'll pick chapters").performClick()
        compose.onNodeWithText("Only while charging").performClick()
        compose.onNodeWithText("Done").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        assertEquals(listOf(PrepareSettings(PrepareMode.PICK, onlyWhileCharging = true, pauseBelow20 = true)), answers)
        compose.onNodeWithText("How should Reed prepare your books?").assertDoesNotExist()
    }

    @Test
    fun theGlyphCircleOpensSettings() {
        show()
        compose.onNodeWithContentDescription("Settings").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("PREPARING BOOKS").assertExists()
        compose.onNodeWithText("Automatic").assertIsSelected()
        compose.onNodeWithText("For new books. Each book can change it in its Chapters panel.").assertExists()
        compose.onNodeWithText("I'll pick").performClick()
        compose.onNodeWithText("Pause below 20%").performClick()
        compose.waitForIdle()
        assertEquals(PrepareSettings(PrepareMode.PICK, onlyWhileCharging = false, pauseBelow20 = false), settings)
        compose.onNodeWithText("I'll pick").assertIsSelected()
    }
}
