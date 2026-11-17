package com.trnzdeus.reed.book

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.ui.theme.DarkSurface
import com.trnzdeus.reed.ui.theme.ReedTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Chapters panel's tabs (Step 32): Chapters · Bookmarks · Highlights, with made-up bookmarks. */
@RunWith(AndroidJUnit4::class)
class ChaptersTabsTest {

    @get:Rule val compose = createComposeRule()

    private var tab by mutableStateOf(ChaptersTab.CHAPTERS)
    private var bookmarks by mutableStateOf(
        listOf(
            BookmarkLine(SentenceId(7, 3), "The storm had a voice, and it was laughing.", "Ch 07 · 1:24:05", 5_045_000),
            BookmarkLine(SentenceId(9, 0), "Lift ate the pancake.", "Ch 09", null),
        ),
    )
    private val opened = mutableListOf<SentenceId>()
    private var highlights by mutableStateOf(
        listOf(
            HighlightLine(1, "Lift ate the pancake.", "Hungry again", "Ch 02 · 42:06", SentenceId(9, 2), 2_526_000),
            HighlightLine(2, "The storm laughed.", null, "Ch 03", SentenceId(12, 0), null),
        ),
    )

    private fun show() {
        compose.setContent {
            ReedTheme(ReadingTheme.NIGHT) {
                Column(Modifier.background(DarkSurface)) {
                    ChaptersTabsContent(
                        tab = tab,
                        onTab = { tab = it },
                        bookmarks = bookmarks,
                        onOpenBookmark = { it.id?.let(opened::add) },
                        onRemoveBookmark = { line -> bookmarks = bookmarks - line },
                        highlights = highlights,
                        onOpenHighlight = { opened += it.start },
                        onRemoveHighlight = { line -> highlights = highlights - line },
                    ) { Text("the chapter list") }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun itOpensOnChaptersAndTheTabsSwitch() {
        show()
        compose.onNodeWithText("the chapter list").assertExists()
        compose.onNodeWithText("Bookmarks").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        assertEquals(ChaptersTab.BOOKMARKS, tab)
        compose.onAllNodesWithTag(BOOKMARK_ROW_TAG).assertCountEquals(2)
        compose.onNodeWithText("CH 07 · 1:24:05").assertExists() // the mono label, in capitals
    }

    @Test
    fun aRowJumpsThereAndTheCrossRemovesIt() {
        tab = ChaptersTab.BOOKMARKS
        show()
        compose.onNodeWithText("Lift ate the pancake.").performClick()
        compose.waitForIdle()
        assertEquals(listOf(SentenceId(9, 0)), opened)
        compose.onAllNodesWithTag(BOOKMARK_ROW_TAG).assertCountEquals(2)
        compose.onNodeWithContentDescriptionFirst("Remove bookmark") // the first row's ×
        compose.waitForIdle()
        compose.onAllNodesWithTag(BOOKMARK_ROW_TAG).assertCountEquals(1)
        compose.onNodeWithText("Lift ate the pancake.").assertExists()
    }

    @Test
    fun highlightRowsShowThePassageTheirNoteAndJumpOrGo() {
        tab = ChaptersTab.HIGHLIGHTS
        show()
        compose.onAllNodesWithTag(HIGHLIGHT_ROW_TAG).assertCountEquals(2)
        compose.onNodeWithText("NOTE · Hungry again").assertExists() // the mono prefix, then the note
        compose.onNodeWithText("CH 02 · 42:06").assertExists()
        compose.onNodeWithText("The storm laughed.").performClick()
        compose.waitForIdle()
        assertEquals(listOf(SentenceId(12, 0)), opened)
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Remove highlight"))[0].assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        compose.onAllNodesWithTag(HIGHLIGHT_ROW_TAG).assertCountEquals(1)
    }

    @Test
    fun emptyTabsSayHowToAddOne() {
        bookmarks = emptyList()
        highlights = emptyList()
        tab = ChaptersTab.BOOKMARKS
        show()
        compose.onNodeWithText("Long-press a sentence and choose Bookmark, or tap the ribbon in the player.").assertExists()
        compose.onNodeWithText("Highlights").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(EMPTY_TAB_TAG).assertExists()
        compose.onNodeWithText("Long-press a passage and choose Highlight to keep it here.").assertExists()
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onNodeWithContentDescriptionFirst(description: String) {
        onAllNodes(androidx.compose.ui.test.hasContentDescription(description))[0].assertHeightIsAtLeast(48.dp).performClick()
    }
}
