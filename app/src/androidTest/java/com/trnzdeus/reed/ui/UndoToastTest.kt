package com.trnzdeus.reed.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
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

/** The toast (Step 32): shows for about 2.8 s, Undo runs once and hides it, a new message replaces the old one. */
@RunWith(AndroidJUnit4::class)
class UndoToastTest {

    @get:Rule val compose = createComposeRule()

    private lateinit var toast: ToastState
    private var undone = 0

    private fun show() {
        compose.setContent {
            val scope = rememberCoroutineScope()
            toast = androidx.compose.runtime.remember { ToastState(scope) }
            ReedTheme(ReadingTheme.PAPER) {
                Box(Modifier.fillMaxSize()) {
                    UndoToast(toast.current?.text, "Undo", toast.current?.onUndo?.let { { toast.undo() } }, Modifier.align(Alignment.BottomCenter))
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun itGoesAwayByItselfAfterAboutThreeSeconds() {
        show()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { toast.show("Bookmarked · Ch 7 · 1:24:05") { undone++ } }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("Bookmarked · Ch 7 · 1:24:05").assertExists()
        compose.mainClock.advanceTimeBy(2_000)
        compose.onNodeWithText("Bookmarked · Ch 7 · 1:24:05").assertExists()
        compose.mainClock.advanceTimeBy(1_500)
        compose.onNodeWithTag(UNDO_TOAST_TAG).assertDoesNotExist()
        assertEquals(0, undone)
    }

    @Test
    fun undoRunsOnceAndANewMessageReplacesTheOld() {
        show()
        compose.runOnIdle { toast.show("Bookmarked") { undone++ } }
        compose.waitForIdle()
        compose.runOnIdle { toast.show("Bookmark removed") { undone += 10 } }
        compose.waitForIdle()
        compose.onNodeWithText("Bookmark removed").assertExists()
        compose.onNodeWithText("Undo").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        assertEquals("only the latest message's Undo", 10, undone)
        assertEquals(null, toast.current)
    }
}
