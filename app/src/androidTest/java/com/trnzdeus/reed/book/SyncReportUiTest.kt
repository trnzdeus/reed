package com.trnzdeus.reed.book

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.audio.sync.SyncFixer
import com.trnzdeus.reed.data.PrepareMode
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.data.ReaderSettings
import com.trnzdeus.reed.data.SyncReportChoice
import com.trnzdeus.reed.library.SyncReportRow
import com.trnzdeus.reed.library.SyncReportsActions
import com.trnzdeus.reed.library.SyncReportsSection
import com.trnzdeus.reed.ui.theme.DarkSurface
import com.trnzdeus.reed.ui.theme.ReedTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** W10: the report panel, the two ways in (Aa, the Chapters long-press) and Settings → Sync reports, with made-up data. */
@RunWith(AndroidJUnit4::class)
class SyncReportUiTest {

    @get:Rule val compose = createComposeRule()

    private fun dark(content: @androidx.compose.runtime.Composable () -> Unit) = compose.setContent {
        ReedTheme(ReadingTheme.NIGHT) { Column(Modifier.background(DarkSurface)) { content() } }
    }

    @Test
    fun tryAFixWaitsForAChoiceThenSendsItWithTheNote() {
        val sent = mutableListOf<Pair<SyncReportChoice, String>>()
        dark { SyncReportPanelContent(1L, "CH 07 · 1:24:05", null, onCancel = {}, onTryFix = { c, n -> sent += c to n }) }
        compose.onNodeWithText("CH 07 · 1:24:05").assertExists()
        compose.onNodeWithTag(REPORT_TRY_TAG).assertIsNotEnabled()
        compose.onNodeWithText("The highlight is behind the voice").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag(REPORT_NOTE_TAG).performTextInput("starts late after the break")
        compose.onNodeWithTag(REPORT_TRY_TAG).assertIsEnabled().performClick()
        compose.waitForIdle()
        assertEquals(listOf(SyncReportChoice.BEHIND to "starts late after the break"), sent)
    }

    @Test
    fun whileTheFixWorksThePanelShowsItsStep() {
        var progress by mutableStateOf<SyncFixer.Progress?>(SyncFixer.Progress(9, SyncFixer.Step.LISTENING, 6))
        dark { SyncReportPanelContent(1L, "CH 07", progress, onCancel = {}, onTryFix = { _, _ -> }) }
        compose.onNodeWithText("LISTENING TO THE OPENING…").assertExists()
        progress = SyncFixer.Progress(9, SyncFixer.Step.RESYNCING, 6)
        compose.waitForIdle()
        compose.onNodeWithText("RE-SYNCING CHAPTER 7…").assertExists()
        compose.onNodeWithText("Close").assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun theChaptersLongPressReportsAChapterReadyOrNot() {
        val reported = mutableListOf<Int>()
        val resynced = mutableListOf<Int>()
        val lines = List(3) { i ->
            ChapterLine("%02d".format(i + 1), "Chapter ${i + 1}", "10:00", 0f, current = false, startMs = i * 600_000L, page = i + 1,
                audioIndex = i, ready = i == 0, audioMs = 600_000)
        }
        dark {
            ChaptersPanelContent(lines, ChapterPreparing(PrepareMode.AUTOMATIC, {}, { "" }, {}, onResync = { resynced += it }, onReport = { reported += it })) {}
        }
        compose.onNodeWithText("Chapter 1").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Re-sync this chapter").assertExists()
        compose.onNodeWithText("Report a sync problem").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        // a chapter that isn't ready: only the report (nothing to re-sync yet)
        compose.onNodeWithText("Chapter 3").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Re-sync this chapter").assertDoesNotExist()
        compose.onNodeWithText("Report a sync problem").performClick()
        compose.waitForIdle()
        assertEquals(listOf(0, 2), reported)
        assertEquals(emptyList<Int>(), resynced)
    }

    @Test
    fun aaHasSyncLooksWrongNextToCheckTiming() {
        var opened = 0
        dark {
            AaPanelContent(
                ReaderSettings(), ReadingTheme.NIGHT, {}, {}, {}, timing = AaTiming(0, "Phone speaker"),
                onCheckTiming = {}, onSyncLooksWrong = { opened++ },
            )
        }
        compose.onNodeWithTag(SYNC_LOOKS_WRONG_TAG).assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        assertEquals(1, opened)
    }

    @Test
    fun settingsListsReportsAndTheirMenu() {
        val fixed = mutableListOf<Pair<Long, Boolean>>()
        val logging = mutableListOf<Pair<Long, Boolean>>()
        var exported = 0
        val rows = listOf(
            SyncReportRow(2, "b1", "A Test Book TEST W10", "CH 07 · 6 DEC · HIGHLIGHT AHEAD", "STILL WRONG", false, "LOGGING ON · UNTIL 20 DEC"),
            SyncReportRow(1, "b1", "A Test Book TEST W10", "CH 03 · 5 DEC · WRONG TEXT", "FIXED ON PHONE", true, null),
        )
        dark {
            SyncReportsSection(rows, null, SyncReportsActions(
                onFixed = { r, f -> fixed += r.id to f }, onLogging = { r, on -> logging += r.id to on }, onExport = { exported++ },
            ))
        }
        compose.onNodeWithText("CH 07 · 6 DEC · HIGHLIGHT AHEAD").assertExists()
        compose.onNodeWithText("LOGGING ON · UNTIL 20 DEC").assertExists()
        compose.onNodeWithText("FIXED ON PHONE").assertExists()
        compose.onNodeWithText("CH 07 · 6 DEC · HIGHLIGHT AHEAD").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Mark as fixed").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("CH 07 · 6 DEC · HIGHLIGHT AHEAD").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Detailed logging: On").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("CH 03 · 5 DEC · WRONG TEXT").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Still wrong").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Export reports").performClick()
        compose.waitForIdle()
        assertEquals(listOf(2L to true, 1L to false), fixed)
        assertEquals(listOf(2L to false), logging)
        assertEquals(1, exported)
        compose.onNodeWithText("ONE FILE TO DOWNLOADS · NO BOOK TEXT").assertExists()
    }

    @Test
    fun noReportsSaysWhereToStart() {
        dark { SyncReportsSection(emptyList(), null, SyncReportsActions()) }
        compose.onNodeWithText("No sync reports. If the highlight and the voice ever disagree, use Aa › Sync looks wrong?").assertExists()
    }
}
