package com.trnzdeus.reed.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.audio.PlayerState
import com.trnzdeus.reed.audio.sync.SyncStatus
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.ui.theme.ReedTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The player pill and its sheet, on the phone, with a made-up book (Reed's real library and player aren't touched). */
@RunWith(AndroidJUnit4::class)
class PlayerPillTest {

    @get:Rule val compose = createComposeRule()

    private lateinit var sheet: PlayerSheetState
    private var plays = 0
    private val speeds = mutableListOf<Float>()

    private fun show(sync: SyncStatus? = null) {
        val hour = 3_600_000L
        val chapters = listOf(BookChapter("1", 0, hour), BookChapter("2", hour, 2 * hour))
        val live = mutableStateOf(
            PlayerState(bookId = "b", title = "Salt and Starlight: A Novel", author = "Theo Brandt", positionMs = hour + 600_000,
                durationMs = 2 * hour, speed = 1f, chapters = chapters, sync = sync),
        )
        val book = PillBook(Book("b", "Salt and Starlight: A Novel", "Theo Brandt", 0.55f, audioFileCount = 1), "Ch 2", "50:00", "55%", 0.55f)
        compose.setContent {
            sheet = rememberPlayerSheetState()
            ReedTheme(ReadingTheme.PAPER) {
                Box(Modifier.fillMaxSize()) {
                    PlayerPill(
                        sheet = sheet,
                        live = live,
                        book = book,
                        loaded = true,
                        actions = PillActions(
                            onPlay = { plays++ }, onSkip = {}, onSeek = {}, onSpeed = { speeds += it },
                            onSleepFor = {}, onSleepEndOfChapter = {}, onSleepEndOfTrack = {}, onSleepOff = {}, onChapters = {},
                        ),
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
    }

    private fun settle() {
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
    }

    @Test
    fun whileTheChapterIsPreparedThePillSaysSoQuietly() {
        show(sync = SyncStatus.Syncing(0.4f))
        compose.onNodeWithText("Ch 2 · PREPARING SYNC").assertExists() // instead of the time left
        compose.onNodeWithText("Salt and Starlight").performClick()
        settle()
        compose.onNodeWithText("PREPARING SYNC · 40%").assertExists() // the sheet's line
    }

    @Test
    fun onceSyncedThePillShowsTheTimeLeftAgain() {
        show(sync = SyncStatus.Synced)
        compose.onNodeWithText("PREPARING SYNC", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Ch 2", substring = true).assertExists()
    }

    /** Step 41e: a sync whose text and audio don't fit says so, in the same quiet label (design.md "Sync unsure"). */
    @Test
    fun anUnsureSyncSaysSoQuietly() {
        show(sync = SyncStatus.Unsure("26,146 words in 36.9 min = 708 wpm (narrators: 75–320)"))
        compose.onNodeWithText("Ch 2 · SYNC UNSURE").assertExists() // instead of the time left
        compose.onNodeWithText("Salt and Starlight").performClick()
        settle()
        compose.onNodeWithText("SYNC UNSURE").assertExists() // the sheet's line
    }

    @Test
    fun theTitleIsShortenedAtTheColonAndTapOpensAndCloses() {
        show()
        compose.onNodeWithText("Salt and Starlight").assertExists() // "A Novel" isn't in the pill
        compose.onNodeWithText("Salt and Starlight").performClick()
        settle()
        assertTrue("a tap opens the sheet", sheet.isOpen)
        assertEquals(0f, sheet.offset.value, 1f)
        compose.onNodeWithContentDescription("Player").performTouchInput { click(Offset(centerX, 20.dp.toPx())) }
        settle()
        assertFalse("a second tap closes it", sheet.isOpen)
        assertEquals(SheetMath.MINI_OFFSET, sheet.offset.value, 1f)
    }

    @Test
    fun aShortDragSpringsBackALongDragOpens() {
        show()
        val pill = compose.onNodeWithContentDescription("Player")
        // 40 dp up, slowly: not past the middle → back to the pill
        pill.performTouchInput { swipe(Offset(centerX, 40.dp.toPx()), Offset(centerX, 0f), durationMillis = 800) }
        settle()
        assertFalse(sheet.isOpen)
        assertEquals(SheetMath.MINI_OFFSET, sheet.offset.value, 1f)
        // 200 dp up: past the middle → open
        pill.performTouchInput { swipe(Offset(centerX, 40.dp.toPx()), Offset(centerX, 40.dp.toPx() - 200.dp.toPx()), durationMillis = 800) }
        settle()
        assertTrue(sheet.isOpen)
        assertEquals(0f, sheet.offset.value, 1f)
    }

    @Test
    fun speedOpensItsRowInsideTheSheet() {
        show()
        compose.runOnIdle { sheet.open() }
        settle()
        compose.onNodeWithContentDescription("Speed 1×").performClick()
        settle()
        compose.onNodeWithText("1.5×").performClick()
        settle()
        assertEquals(listOf(1.5f), speeds)
    }

    @Test
    fun playWorksFromThePill() {
        show()
        compose.onAllNodesWithContentDescription("Play")[0].performClick()
        compose.waitForIdle()
        assertEquals(1, plays)
    }
}
