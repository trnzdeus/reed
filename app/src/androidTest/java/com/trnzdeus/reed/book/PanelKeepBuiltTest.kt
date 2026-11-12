package com.trnzdeus.reed.book

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.ui.theme.ReedTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Step 34c: a panel kept built while hidden is built once, invisible to TalkBack, untappable, and simply shown. */
@RunWith(AndroidJUnit4::class)
class PanelKeepBuiltTest {

    @get:Rule val compose = createComposeRule()

    private var visible by mutableStateOf(false)
    private var built = 0
    private var tapped = 0

    private fun show() {
        compose.setContent {
            ReedTheme(ReadingTheme.NIGHT) {
                Box(Modifier.fillMaxSize()) {
                    Panel(visible, "Test panel", onDismiss = { visible = false }, keepBuilt = true) {
                        SideEffect { built++ }
                        Text("Inside the panel", modifier = Modifier)
                        androidx.compose.material3.TextButton(onClick = { tapped++ }) { Text("A button") }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun hiddenItIsBuiltButNotThereForTalkBack() {
        show()
        assertTrue("built before it's ever opened", built >= 1)
        compose.onNodeWithText("Inside the panel").assertDoesNotExist() // not in the accessibility tree
        compose.onNodeWithText("Test panel").assertDoesNotExist()
    }

    @Test
    fun openingShowsTheSameContentWithoutBuildingItAgain() {
        show()
        val before = built
        compose.mainClock.autoAdvance = false
        visible = true
        compose.mainClock.advanceTimeBy(700)
        compose.onNodeWithText("Inside the panel").assertExists()
        compose.onNodeWithText("A button").performClick()
        assertEquals(1, tapped)
        assertTrue("shown, not rebuilt from scratch (only small updates)", built - before <= 2)
        visible = false
        compose.mainClock.advanceTimeBy(700)
        compose.onNodeWithText("Inside the panel").assertDoesNotExist()
    }
}
