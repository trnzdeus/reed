package com.trnzdeus.reed.book

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.ui.theme.DarkSurface
import com.trnzdeus.reed.ui.theme.ReedTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Note panel (Step 33): the quote, "Add a note…", Save (an empty one too) and Remove highlight. Made-up text. */
@RunWith(AndroidJUnit4::class)
class NotePanelTest {

    @get:Rule val compose = createComposeRule()

    private val saved = mutableListOf<String>()
    private var removed = 0

    private fun show(note: String? = null) {
        compose.setContent {
            ReedTheme(ReadingTheme.NIGHT) {
                Column(Modifier.background(DarkSurface)) {
                    NotePanelContent(1, "The storm had a voice, and it was laughing.", note, onSave = { saved += it }, onRemove = { removed++ })
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun itQuotesTheHighlightAndTakesTheKeyboardStraightAway() {
        show()
        compose.onNodeWithText("“The storm had a voice, and it was laughing.”").assertExists()
        compose.onNodeWithText("Add a note…").assertExists()
        compose.onNodeWithTag(NOTE_FIELD_TAG).assertIsFocused()
    }

    @Test
    fun savingAnEmptyNoteIsAllowedAndTypingSavesTheWords() {
        show()
        compose.onNodeWithText("Save").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag(NOTE_FIELD_TAG).performTextInput("Lift would say this")
        compose.onNodeWithText("Save").performClick()
        assertEquals(listOf("", "Lift would say this"), saved)
    }

    @Test
    fun anExistingNoteIsShownAndRemoveHighlightAsksForRemoval() {
        show(note = "Remember the voice")
        compose.onNodeWithText("Remember the voice").assertExists()
        compose.onNodeWithText("Remove highlight").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, removed)
    }
}
