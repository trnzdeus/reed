package com.trnzdeus.reed

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * W9d: Reed as a person gets it, shrunk by R8 exactly like the release, opens and works. Run against the R8 build with
 *   tools/device-test.sh :app:connectedBenchmarkAndroidTest -Preed.testBuildType=benchmark -Preed.r8Strict=true \
 *     -Pandroid.testInstrumentationRunnerArguments.class=com.trnzdeus.reed.R8SmokeTest
 * ("Reed Bench", com.trnzdeus.reed.bench, its own empty library; the real Reed is never touched). It only uses what's on
 * the screen (texts and labels) and MainActivity's name, never Reed's own functions: in the strict build R8 has renamed
 * or removed those, which is the point. Also passes in the normal debug run (the same screens).
 */
@RunWith(AndroidJUnit4::class)
class R8SmokeTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    /** Start-up ran (the Application: database, workers, player connection) and the Library is on screen. */
    private fun libraryShown() {
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescriptionCount("Settings") > 0 }
        val pkg = InstrumentationRegistry.getInstrumentation().targetContext.packageName
        assertTrue(pkg.startsWith("com.trnzdeus.reed"))
    }

    @Test
    fun theGlyphOpensSettings() {
        libraryShown()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("PREPARING BOOKS").assertExists()
    }

    @Test
    fun importOpensAddABook() {
        libraryShown()
        // an empty library shows two (the pill and the empty shelf's button): either opens the panel
        compose.onAllNodesWithText("Import")[0].performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Add a book").assertExists()
    }

    private fun androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>.onAllNodesWithContentDescriptionCount(
        label: String,
    ): Int = onAllNodes(androidx.compose.ui.test.hasContentDescription(label)).fetchSemanticsNodes().size
}
