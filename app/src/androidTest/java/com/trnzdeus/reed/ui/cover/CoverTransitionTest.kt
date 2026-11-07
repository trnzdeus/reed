package com.trnzdeus.reed.ui.cover

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.Book
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The open/close transition's timeline, on the phone, with made-up screens (a shelf cover slot and a pill slot) and a
 * made-up book (Reed's real library isn't touched). The test controls the clock, so every stage can be checked.
 */
@RunWith(AndroidJUnit4::class)
class CoverTransitionTest {

    @get:Rule val compose = createComposeRule()

    private lateinit var t: CoverTransition
    private var screen by mutableStateOf("library")
    private val book = Book("b", "Salt and Starlight", "Theo Brandt", 0.4f, started = true)
    private val labels = HeroLabels("CHAPTER_07", "THE LIGHTHOUSE LEDGER", "1:24:05 · SYNCED", "42%", "OPENING_WHERE_YOU_LEFT_OFF…")

    private fun show(reduceMotion: Boolean = false) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val scope = rememberCoroutineScope()
            t = if (reduceMotion) androidx.compose.runtime.remember { CoverTransition(scope, reduceMotion = true) { null } }
            else rememberCoverTransition()
            CompositionLocalProvider(LocalCoverTransition provides t) {
                Box(Modifier.fillMaxSize().onSizeChanged { t.screen = it.toSize() }) {
                    if (screen == "library" || t.keepLibrary) {
                        Box(Modifier.offset(40.dp, 300.dp).size(100.dp, 150.dp).coverSlot(shelfSlot("b")))
                    }
                    if (screen == "book" || t.keepBook != null) {
                        Box(Modifier.align(Alignment.BottomStart).offset(24.dp, (-30).dp).size(40.dp, 60.dp).coverSlot(PILL_SLOT))
                    }
                    HeroLayer()
                }
            }
        }
        compose.mainClock.advanceTimeBy(100)
    }

    private fun advance(ms: Long) {
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    private fun openAndFinish() {
        compose.runOnIdle { t.open(book, shelfSlot("b"), labels) { screen = "book" } }
        advance(2_500)
    }

    @Test
    fun theFirstOpenGrowsHoldsWithLabelsThenTucksIntoThePill() {
        show()
        compose.runOnIdle { t.open(book, shelfSlot("b"), labels) { screen = "book" } }
        advance(300)
        assertEquals(HeroStage.OPEN_GROW, t.stage)
        assertEquals("the cover in its slot is hidden while the window shows it", shelfSlot("b"), t.hiddenSlot)
        assertNotNull("the first open shows the labels", t.labels)
        assertEquals("library", screen)
        advance(900) // ~1.2 s: the Book screen is there, the Library still drawn under it
        assertEquals(HeroStage.OPEN_TUCK, t.stage)
        assertEquals("book", screen)
        assertTrue(t.keepLibrary)
        advance(1_200)
        assertEquals(HeroStage.NONE, t.stage)
        assertFalse(t.running)
        assertNull(t.hiddenSlot)
        assertFalse(t.keepLibrary)
    }

    @Test
    fun laterOpensSkipTheLabelHold() {
        show()
        openAndFinish()
        compose.runOnIdle { t.close("b") { screen = "library" } }
        advance(2_000)
        compose.runOnIdle { t.open(book, shelfSlot("b"), labels) { screen = "book" } }
        advance(150)
        assertNull("no labels after the first open", t.labels)
        var elapsed = 150L
        while (t.running && elapsed < 3_000) { advance(50); elapsed += 50 }
        // 450 + 450 ms of animation; the test only sees the clock in 50 ms steps from an approximate start (measured ~0.8 s)
        assertTrue("a later open takes about 0.9 s (took $elapsed ms)", elapsed in 750L..1_000L)
        assertEquals("book", screen)
    }

    @Test
    fun closingGrowsOutOfThePillThenShrinksIntoItsSlot() {
        show()
        openAndFinish()
        compose.runOnIdle { t.close("b") { screen = "library" } }
        advance(250)
        assertEquals(HeroStage.CLOSE_GROW, t.stage)
        assertEquals("library", screen)
        assertEquals("the Book screen stays drawn over the Library while it fades", "b", t.keepBook)
        assertEquals(shelfSlot("b"), t.hiddenSlot)
        advance(500)
        assertEquals(HeroStage.CLOSE_SHRINK, t.stage)
        assertNull(t.keepBook)
        advance(1_000)
        assertEquals(HeroStage.NONE, t.stage)
        assertNull("the cover is back in its slot", t.hiddenSlot)
    }

    @Test
    fun removeAnimationsGivesAPlainCrossfade() {
        show(reduceMotion = true)
        compose.runOnIdle { t.open(book, shelfSlot("b"), labels) { screen = "book" } }
        advance(50)
        assertEquals("no window", HeroStage.NONE, t.stage)
        assertEquals("book", screen)
        advance(400)
        assertFalse(t.running)
    }
}
