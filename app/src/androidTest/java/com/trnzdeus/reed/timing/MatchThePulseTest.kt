package com.trnzdeus.reed.timing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.book.TIMING_SLIDER_TAG
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.ui.UNDO_TOAST_TAG
import com.trnzdeus.reed.ui.UndoToast
import com.trnzdeus.reed.ui.theme.DarkSurface
import com.trnzdeus.reed.ui.theme.ReedTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** "Match the pulse" (Step 37): what it says, the slider starting at the saved value, Save and Cancel. */
@RunWith(AndroidJUnit4::class)
class MatchThePulseTest {

    @get:Rule val compose = createComposeRule()

    private val saved = mutableListOf<Int>()
    private var cancelled = 0

    private fun show(startMs: Int = 120) {
        compose.setContent {
            ReedTheme(ReadingTheme.NIGHT) {
                Box(Modifier.background(DarkSurface)) {
                    MatchThePulseContent("Sim Buds A", startMs, 200, clock = { null }, running = false, reduceMotion = false,
                        onSave = { saved += it }, onCancel = { cancelled++ })
                }
            }
        }
    }

    @Test
    fun itSaysWhatToDoForWhichOutputFromTheCurrentValue() {
        show()
        compose.onNodeWithText("SIM BUDS A").assertExists()
        compose.onNodeWithText("Drag until the dot and the click happen together.").assertExists()
        compose.onNodeWithTag(PULSE_DOT_TAG, useUnmergedTree = true).assertExists()
        compose.onNodeWithText("+120 MS").assertExists()
        compose.onNodeWithText("Earlier").assertExists()
        compose.onNodeWithText("Later").assertExists()
        compose.onNodeWithTag(TIMING_SLIDER_TAG).assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Save").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Cancel").assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun saveStoresTheValueTheSliderWasMovedTo() {
        show(0)
        compose.onNodeWithTag(TIMING_SLIDER_TAG).performTouchInput { swipeRight(startX = centerX, endX = right) }
        compose.onNodeWithText("+400 MS").assertExists()
        compose.onNodeWithText("Save").performClick()
        assertEquals(listOf(400), saved)
        assertEquals(0, cancelled)
    }

    @Test
    fun cancelSavesNothing() {
        show()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(1, cancelled)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun theToastCanOfferCheckTimingInsteadOfUndo() {
        var checked = 0
        compose.setContent {
            ReedTheme(ReadingTheme.NIGHT) {
                UndoToast(text = "Using sync profile", undoLabel = "Check timing", onUndo = { checked++ }, mono = "Galaxy Buds3")
            }
        }
        compose.onNodeWithTag(UNDO_TOAST_TAG).assertExists()
        compose.onNodeWithText("GALAXY BUDS3", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Check timing", useUnmergedTree = true).performClick()
        assertEquals(1, checked)
    }
}
