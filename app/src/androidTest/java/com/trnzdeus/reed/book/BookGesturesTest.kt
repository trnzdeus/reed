package com.trnzdeus.reed.book

import com.trnzdeus.reed.ui.DarkMenu
import com.trnzdeus.reed.ui.MenuAction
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
 * Touching the Book page (Step 27): a tap toggles the top bar, scrolling up shows it, a long-press opens the sentence
 * menu. On the phone, with a made-up page of made-up paragraphs (Reed's real books and player aren't touched).
 */
@RunWith(AndroidJUnit4::class)
class BookGesturesTest {

    @get:Rule val compose = createComposeRule()

    private lateinit var bar: TopBarState
    private var autoHide by mutableStateOf(false)
    private var pressed by mutableStateOf<SentencePress?>(null)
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
                            .pointerInput(Unit) { detectTapGestures { pageTaps++; bar.toggle() } },
                    ) {
                        items((0 until 30).toList()) { n ->
                            Box(Modifier.fillMaxWidth().testTag("row$n")) {
                                BookTextRow(
                                    block = paragraph(n), textSizeSp = 18, styleKey = 18, highlight = Highlight(), row = n,
                                    onDisplayed = { if (n == 0) firstLayout = it },
                                    onTap = { pageTaps++; bar.toggle() },
                                    onLongPress = { k, at -> pressed = SentencePress(n, k, at) },
                                )
                            }
                            Spacer(Modifier.fillMaxWidth().height(40.dp).testTag("gap$n"))
                        }
                    }
                    pressed?.let { press ->
                        DarkMenu(press.at, listOf(MenuAction("Play from here") { played++ }), onDismiss = { pressed = null })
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
        assertNull("a tap is not a long-press", pressed)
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
    fun aLongPressOnASentenceOpensItsMenu() {
        show()
        val layout = laidOut().layout
        // A point inside the second sentence ("Nobody came…")
        val text = layout.layoutInput.text.text
        val box = layout.getBoundingBox(text.indexOf("Nobody") + 2)
        compose.onNodeWithTag("row0").performTouchInput { longClick(box.center) }
        compose.waitForIdle()
        assertEquals("the second sentence of the first paragraph", SentencePress(0, 1, pressed!!.at), pressed)
        assertTrue("a long-press doesn't toggle the bar", bar.shown)
        assertEquals(0, pageTaps)
        compose.onNodeWithText("Play from here").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        assertEquals(1, played)
        assertNull("the menu closes after choosing", pressed)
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
