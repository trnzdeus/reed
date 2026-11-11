package com.trnzdeus.reed.book

import com.trnzdeus.reed.R
import com.trnzdeus.reed.ui.SELECTION_MENU_TAG
import com.trnzdeus.reed.ui.SelectionMenu
import com.trnzdeus.reed.ui.SelectionMenuItem
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.epub.Block
import com.trnzdeus.reed.epub.Sentence
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.ui.theme.ReedTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Touching the Book page (Step 27; Step 32: the long-press selects a word and opens the one menu): a tap toggles the
 * top bar (or closes a selection), scrolling up shows it. With a made-up page of made-up paragraphs (Reed's real books
 * and player aren't touched).
 */
@RunWith(AndroidJUnit4::class)
class BookGesturesTest {

    @get:Rule val compose = createComposeRule()

    private lateinit var bar: TopBarState
    private var autoHide by mutableStateOf(false)
    private val marks = PageMarks()
    private var bookmarked = 0
    private var tappedHighlight: Long? = null
    private var pageTaps = 0
    private var played = 0
    private var firstLayout: DisplayedText? = null

    private fun paragraph(n: Int): Block.Paragraph {
        val one = "The lamp in window $n burned low all night."
        val two = " Nobody came to trim it, and the sea kept on talking."
        return Block.Paragraph(one + two, listOf(Sentence(SentenceId(0, 2 * n), 0, one.length),
            Sentence(SentenceId(0, 2 * n + 1), one.length, one.length + two.length)), emptyList())
    }

    private fun show() {
        compose.setContent {
            bar = rememberTopBarState(autoHide)
            ReedTheme(ReadingTheme.PAPER) {
                Box(Modifier.fillMaxSize()) {
                    LazyColumn(
                        Modifier
                            .fillMaxSize()
                            .testTag("page")
                            .nestedScroll(bar.scrollWatcher)
                            .pointerInput(Unit) { detectTapGestures { if (marks.selection != null) marks.selection = null else { pageTaps++; bar.toggle() } } },
                    ) {
                        items((0 until 30).toList()) { n ->
                            Box(Modifier.fillMaxWidth().testTag("row$n")) {
                                BookTextRow(
                                    block = paragraph(n), textSizeSp = 18, styleKey = 18, highlight = Highlight(), row = n,
                                    marks = marks,
                                    onDisplayed = { if (n == 0) firstLayout = it },
                                    onTap = { if (marks.selection != null) marks.selection = null else { pageTaps++; bar.toggle() } },
                                    onLongPress = { offset -> marks.selection = SelectionMath.select(n, paragraph(n).text, offset) },
                                    onPlacedText = {},
                                    onTapText = { offset -> HighlightMath.hit(marks.highlights, n, offset)?.let { tappedHighlight = it; true } ?: false },
                                )
                            }
                            Spacer(Modifier.fillMaxWidth().height(40.dp).testTag("gap$n"))
                        }
                    }
                    if (marks.selection != null) {
                        SelectionMenu(
                            anchor = Rect(100f, 600f, 300f, 650f), topLimitPx = 0f, belowGapPx = 40f,
                            top = listOf(
                                SelectionMenuItem("Define", R.drawable.ic_define, visible = false) {},
                                SelectionMenuItem("Highlight", R.drawable.ic_highlight, visible = false) {},
                                SelectionMenuItem("Note", R.drawable.ic_note, visible = false) {},
                                SelectionMenuItem("Bookmark", R.drawable.ic_bookmark) { bookmarked++ },
                            ),
                            second = listOf(
                                SelectionMenuItem("Play from here", R.drawable.ic_play) { played++ },
                                SelectionMenuItem("Narrator is here", R.drawable.ic_narrator, visible = false) {},
                            ),
                            onDone = { marks.selection = null },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun aTapOnTheWordsTogglesTheBar() {
        show()
        assertTrue("the bar shows on opening", bar.shown)
        compose.onNodeWithTag("row0").performTouchInput { click(Offset(40f, 20f)) }
        compose.waitForIdle()
        assertFalse("a tap on a word hides it", bar.shown)
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("row0").performTouchInput { click(Offset(40f, 20f)) }
        compose.waitForIdle()
        assertTrue("and the next tap shows it again", bar.shown)
        assertEquals("each tap counted once", 2, pageTaps)
        assertNull("a tap is not a long-press", marks.selection)
    }

    @Test
    fun aTapBetweenParagraphsTogglesItOnce() {
        show()
        compose.onNodeWithTag("gap0").performClick()
        compose.waitForIdle()
        assertFalse(bar.shown)
        assertEquals(1, pageTaps)
    }

    @Test
    fun scrollingUpALittleShowsTheBar() {
        show()
        compose.onNodeWithTag("page").performTouchInput { swipeUp() } // reading on, down the page
        compose.waitForIdle()
        assertFalse("reading on hides the bar", bar.shown)
        compose.onNodeWithTag("page").performTouchInput { swipeDown(startY = centerY, endY = centerY + 120f) }
        compose.waitForIdle()
        assertTrue("scrolling back up a little shows it", bar.shown)
        assertEquals("scrolling is not a tap", 0, pageTaps)
    }

    @Test
    fun aLongPressSelectsTheWordAndOpensTheMenu() {
        show()
        val layout = laidOut().layout
        // A point inside "Nobody" (the second sentence)
        val text = layout.layoutInput.text.text
        val at = text.indexOf("Nobody")
        val box = layout.getBoundingBox(at + 2)
        compose.onNodeWithTag("row0").performTouchInput { longClick(box.center) }
        compose.waitForIdle()
        assertEquals("the whole word", TextSelection(TextPoint(0, at), TextPoint(0, at + "Nobody".length)), marks.selection)
        assertTrue("a long-press doesn't toggle the bar", bar.shown)
        assertEquals(0, pageTaps)
        compose.onNodeWithTag(SELECTION_MENU_TAG).assertExists()
        // The slots that aren't ready yet stay hidden
        listOf("Define", "Highlight", "Note", "Narrator is here").forEach { compose.onAllNodesWithText(it).assertCountEquals(0) }
        compose.onNodeWithText("Bookmark").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Play from here").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        assertEquals(1, played)
        assertNull("the menu and the selection close after choosing", marks.selection)
    }

    @Test
    fun aTapElsewhereClosesTheSelectionWithoutTogglingTheBar() {
        show()
        val layout = laidOut().layout
        compose.onNodeWithTag("row0").performTouchInput { longClick(layout.getBoundingBox(2).center) }
        compose.waitForIdle()
        assertNotNull(marks.selection)
        compose.onNodeWithTag("gap3").performClick()
        compose.waitForIdle()
        assertNull("the tap closed it", marks.selection)
        assertTrue("and left the bar alone", bar.shown)
        compose.onNodeWithTag(SELECTION_MENU_TAG).assertDoesNotExist()
        assertEquals(0, bookmarked)
    }

    @Test
    fun aTapOnAHighlightOpensItsMenuInsteadOfTogglingTheBar() {
        show()
        val layout = laidOut().layout
        val text = layout.layoutInput.text.text
        val at = text.indexOf("Nobody")
        compose.runOnIdle { marks.highlights = mapOf(0 to listOf(RowMark(42, at, at + "Nobody came".length, dot = true))) }
        compose.onNodeWithTag("row0").performTouchInput { click(layout.getBoundingBox(at + 3).center) }
        compose.waitForIdle()
        assertEquals(42L, tappedHighlight)
        assertTrue("the bar stays", bar.shown)
        assertEquals(0, pageTaps)
        // Elsewhere on the same paragraph a tap still toggles the bar
        compose.onNodeWithTag("row0").performTouchInput { click(layout.getBoundingBox(2).center) }
        compose.waitForIdle()
        assertFalse(bar.shown)
        assertEquals(1, pageTaps)
    }

    @Test
    fun itHidesByItselfOnlyWhileFollowing() {
        show()
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(10_000)
        assertTrue("paused: the bar stays", bar.shown)
        autoHide = true // playing and following the narrator
        compose.mainClock.advanceTimeBy(3_500)
        assertTrue("not yet", bar.shown)
        compose.mainClock.advanceTimeBy(800)
        assertFalse("hidden 4 s after", bar.shown)
    }

    private fun laidOut(): DisplayedText {
        val shown = firstLayout
        assertNotNull("the first paragraph was laid out", shown)
        return shown!!
    }
}
