package com.trnzdeus.reed.book

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.ReaderSettings
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.ui.theme.DarkSurface
import com.trnzdeus.reed.ui.theme.ReedTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Aa panel's Timing row (Step 35): the value, the output, live changes while dragging, saving, double-tap reset. */
@RunWith(AndroidJUnit4::class)
class AaTimingTest {

    @get:Rule val compose = createComposeRule()

    private var timing by mutableStateOf(AaTiming(40, "Galaxy Buds3"))
    private val live = mutableListOf<Int>()
    private val saved = mutableListOf<Int>()
    private var checks = 0

    private fun show() {
        compose.setContent {
            ReedTheme(ReadingTheme.NIGHT) {
                Column(Modifier.background(DarkSurface)) {
                    AaPanelContent(ReaderSettings(), ReadingTheme.NIGHT, {}, {}, {}, timing, onTimingChange = { live += it }, onTimingDone = { saved += it },
                        onCheckTiming = { checks++ })
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun itShowsTheValueAndTheOutput() {
        show()
        compose.onNodeWithText("TIMING").assertExists()
        compose.onNodeWithText("Earlier").assertExists()
        compose.onNodeWithText("Later").assertExists()
        compose.onNodeWithText("+40 MS").assertExists()
        compose.onNodeWithText("GALAXY BUDS3").assertExists()
        compose.onNodeWithTag(TIMING_SLIDER_TAG).assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag(TIMING_VALUE_TAG).assertHeightIsAtLeast(48.dp)
        timing = AaTiming(-120, "Phone speaker")
        compose.onNodeWithText("−120 MS").assertExists()
        compose.onNodeWithText("PHONE SPEAKER").assertExists()
    }

    @Test
    fun draggingMovesItLiveAndSavesWhenLetGo() {
        show()
        compose.onNodeWithTag(TIMING_SLIDER_TAG).performTouchInput { swipeRight(startX = centerX, endX = right) }
        compose.waitForIdle()
        assertTrue("live values while dragging", live.isNotEmpty())
        assertTrue("all in 10 ms steps", live.all { it % 10 == 0 && it in -400..400 })
        assertEquals("saved once, at the end", 1, saved.size)
        assertEquals(400, saved.single())
    }

    @Test
    fun aDoubleTapPutsItBackToZero() {
        show()
        compose.onNodeWithTag(TIMING_VALUE_TAG).performTouchInput { doubleClick() }
        compose.waitForIdle()
        assertEquals(listOf(0), saved)
        compose.onNodeWithTag(TIMING_VALUE_TAG).performSemanticsAction(SemanticsActions.OnClick) // TalkBack's way
        assertEquals(listOf(0, 0), saved)
    }

    @Test
    fun checkTimingOpensMatchThePulse() {
        show()
        compose.onNodeWithTag(CHECK_TIMING_TAG).assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Check timing…").performClick()
        assertEquals(1, checks)
    }
}
