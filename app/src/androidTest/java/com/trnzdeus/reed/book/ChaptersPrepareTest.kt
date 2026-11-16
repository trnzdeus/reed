package com.trnzdeus.reed.book

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.PrepareMode
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.ui.theme.DarkSurface
import com.trnzdeus.reed.ui.theme.ReedTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Chapters panel's preparing (Step 31), with made-up chapters (nothing is synced): dots, the thin line, the mode
 * switch, "Prepare…" with its chips and estimate, and "Re-sync this chapter".
 */
@RunWith(AndroidJUnit4::class)
class ChaptersPrepareTest {

    @get:Rule val compose = createComposeRule()

    private var mode by mutableStateOf(PrepareMode.AUTOMATIC)
    private val prepared = mutableListOf<List<Int>>()
    private val resynced = mutableListOf<Int>()
    private val estimated = mutableListOf<List<Long>>()
    private val retried = mutableListOf<Int>()
    private var failedChapter: Int? = null

    /** 6 chapters of 10 min (all fit on screen): 0–1 ready, 2 being prepared (40%), 3–5 not ready; current = 1. */
    private fun lines() = List(6) { i ->
        ChapterLine(
            "%02d".format(i + 1), "Chapter ${i + 1}", "10:00", 0f, current = i == 1, startMs = i * 600_000L, page = i + 1,
            audioIndex = i, ready = i < 2, preparing = if (i == 2) 0.4f else null, audioMs = 600_000, failed = i == failedChapter,
        )
    }

    private fun show() {
        compose.setContent {
            ReedTheme(ReadingTheme.NIGHT) {
                Column(Modifier.background(DarkSurface)) {
                    ChaptersPanelContent(
                        lines(),
                        ChapterPreparing(
                            mode = mode,
                            onModeChange = { mode = it },
                            estimate = { lengths -> estimated += lengths; "~${lengths.size} min" },
                            onPrepare = { prepared += it },
                            onResync = { resynced += it },
                            onRetry = { retried += it },
                        ),
                    ) {}
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun notReadyChaptersHaveADotAndTheOneBeingPreparedALine() {
        show()
        assertEquals(3, compose.onAllNodesWithTag(NOT_READY_DOT_TAG, useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodesWithTag(PREPARING_LINE_TAG, useUnmergedTree = true).fetchSemanticsNodes().size)
        compose.onNodeWithText("PREPARING · AUTOMATIC").assertExists()
    }

    /** Step 41h: a chapter whose every try failed says so (no dot) and offers Retry. */
    @Test
    fun aChapterThatCouldntBePreparedShowsItAndRetries() {
        failedChapter = 4
        show()
        compose.onNodeWithText("COULDN'T PREPARE").assertExists()
        assertEquals("chapters 3 and 5 still have their dot; 4 doesn't", 2,
            compose.onAllNodesWithTag(NOT_READY_DOT_TAG, useUnmergedTree = true).fetchSemanticsNodes().size)
        compose.onNodeWithText("Retry").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        assertEquals(listOf(4), retried)
    }

    @Test
    fun theSwitchChangesThisBooksMode() {
        show()
        compose.onNodeWithText("PREPARING · AUTOMATIC").performClick()
        compose.waitForIdle()
        assertEquals(PrepareMode.PICK, mode)
        compose.onNodeWithText("PREPARING · I'LL PICK").assertExists()
    }

    @Test
    fun prepareNextThreeShowsTheCountAndEstimate() {
        show()
        compose.onNodeWithText("Prepare…").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Choose chapters to prepare").assertIsNotEnabled()
        compose.onNodeWithText("Next 3").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        // Chapters 4, 5, 6 (not ready, after the current one; 3 is already being prepared)
        compose.onNodeWithText("Prepare 3 chapters · ~3 min").performClick()
        compose.waitForIdle()
        assertEquals(listOf(listOf(3, 4, 5)), prepared)
        assertEquals(List(3) { 600_000L }, estimated.last())
        compose.onNodeWithText("Prepare…").assertExists() // back to the list
    }

    @Test
    fun chipsAndCancel() {
        show()
        compose.onNodeWithText("Prepare…").performClick()
        compose.onNodeWithText("All").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Prepare 3 chapters · ~3 min").assertExists()
        compose.onNodeWithText("Chapter 4").performClick() // untick one
        compose.waitForIdle()
        compose.onNodeWithText("Prepare 2 chapters · ~2 min").assertExists()
        compose.onNodeWithText("Chapter 1").performClick() // a ready chapter can't be ticked
        compose.waitForIdle()
        compose.onNodeWithText("Prepare 2 chapters · ~2 min").assertExists()
        compose.onNodeWithText("From here to the end").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Prepare 3 chapters · ~3 min").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Prepare…").assertExists()
        assertEquals(emptyList<List<Int>>(), prepared)
    }

    @Test
    fun longPressAReadyChapterToResyncIt() {
        show()
        compose.onNodeWithText("Chapter 1").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Re-sync this chapter").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        assertEquals(listOf(0), resynced)
    }
}
