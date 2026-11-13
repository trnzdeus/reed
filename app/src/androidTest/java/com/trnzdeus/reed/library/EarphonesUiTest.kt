package com.trnzdeus.reed.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.NearbyDevicesQuestion
import com.trnzdeus.reed.data.OutputProfile
import com.trnzdeus.reed.data.PrepareSettings
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.ui.theme.DarkSurface
import com.trnzdeus.reed.ui.theme.ReedTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Settings → Earphones (Step 36), and the "Nearby devices" explainer. */
@RunWith(AndroidJUnit4::class)
class EarphonesUiTest {

    @get:Rule val compose = createComposeRule()

    @Test
    fun eachProfileIsARowAndOnlyTheOthersHaveRemove() {
        val removed = mutableListOf<String>()
        val rows = earphoneRows(listOf(OutputProfile("bt:A", "Sim Buds A", 200, 1_762_905_600_000), OutputProfile("speaker", "Phone speaker", 0, 0)))
        compose.setContent {
            ReedTheme(ReadingTheme.NIGHT) {
                Box(Modifier.fillMaxSize()) {
                    SettingsPanel(true, PrepareSettings(), {}, {}, earphones = rows, onRemoveEarphones = { removed += it })
                }
            }
        }
        compose.onNodeWithText("Sim Buds A").assertExists()
        compose.onNodeWithText("+200 MS").assertExists()
        compose.onNodeWithText("Wired").assertExists()
        compose.onAllNodesWithTag(EARPHONE_ROW_TAG, useUnmergedTree = true).assertCountEquals(3)
        compose.onAllNodesWithTag(EARPHONE_REMOVE_TAG, useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithTag(EARPHONE_ROW_TAG, useUnmergedTree = true)[0].assertHeightIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("Remove Sim Buds A").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("bt:A"), removed)
    }

    @Test
    fun theExplainerSaysWhyAndOffersBothAnswers() {
        val answers = mutableListOf<String>()
        compose.setContent {
            ReedTheme(ReadingTheme.NIGHT) {
                Box(Modifier.background(DarkSurface)) { NearbyDevicesQuestion({ answers += "continue" }, { answers += "not now" }) }
            }
        }
        compose.onNodeWithText("Reed uses your earphones' name to remember their timing. Nothing leaves your phone.").assertExists()
        compose.onNodeWithText("Not now").performClick()
        compose.onNodeWithText("Continue").performClick()
        assertEquals(listOf("not now", "continue"), answers)
    }
}
