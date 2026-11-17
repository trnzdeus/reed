package com.trnzdeus.reed.ui.cover

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.Book
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opening and closing a book ("into the pill"), on the phone, with made-up screens (a shelf cover slot and a pill slot)
 * and a made-up book (Reed's real library isn't touched). The test controls the clock, so the flight can be checked.
 */
@RunWith(AndroidJUnit4::class)
class CoverTransitionTest {

    @get:Rule val compose = createComposeRule()

    private lateinit var t: CoverTransition
    private var screen by mutableStateOf("library")
    /** A book with audio (it has a pill to fly into); Step 42: one without audio fades instead, see [ebookOnly]. */
    private val book = Book("b", "Salt and Starlight", "Theo Brandt", 0.4f, started = true, audioFileCount = 1)
    private val ebookOnly = book.copy(audioFileCount = 0)
    /** Step 42b: an audiobook alone flies into the big listening cover. */
    private val audiobookOnly = book.copy(hasEbook = false)

    private fun show(reduceMotion: Boolean = false) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val scope = rememberCoroutineScope()
            t = if (reduceMotion) remember { CoverTransition(scope, reduceMotion = true) { null } } else rememberCoverTransition()
            CompositionLocalProvider(LocalCoverTransition provides t) {
                Box(Modifier.fillMaxSize()) {
                    if (screen == "library" || t.keepLibrary) {
                        Box(Modifier.offset(40.dp, 300.dp).size(100.dp, 150.dp).coverSlot(shelfSlot("b")))
                    }
                    if (screen == "book" || t.keepBook != null) {
                        Box(Modifier.align(Alignment.BottomStart).offset(24.dp, (-30).dp).size(40.dp, 60.dp).coverSlot(PILL_SLOT))
                        // the listening view's cover (it also reports where it will be with the sheet open: here, the same place)
                        Box(
                            Modifier.align(Alignment.TopCenter).offset(y = 120.dp).size(140.dp, 210.dp)
                                .onGloballyPositioned { t.reportPlanned(LISTEN_OPEN_SLOT, it.boundsInRoot()) }
                                .coverSlot(LISTEN_SLOT),
                        )
                    }
                    FlyingCover()
                }
            }
        }
        compose.mainClock.advanceTimeBy(100)
    }

    private fun advance(ms: Long) {
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    /** Steps the clock until the transition has finished; returns how long that took on the test's clock (ms). */
    private fun runToEnd(): Long {
        val start = compose.mainClock.currentTime
        while (t.running && compose.mainClock.currentTime - start < 3_000) advance(16)
        return compose.mainClock.currentTime - start
    }

    /** Starts [action] and returns the test clock's time then (to measure the whole transition from it). */
    private fun startAt(action: () -> Unit): Long {
        val at = compose.mainClock.currentTime
        compose.runOnIdle(action)
        return at
    }

    @Test
    fun openingFliesTheCoverIntoThePill() {
        show()
        val opened = startAt { t.open(book, shelfSlot("b")) { screen = "book" } }
        advance(200)
        assertEquals(Flight.IN, t.flight)
        assertEquals("book", screen)
        assertTrue("the Library is still drawn under the page while it fades", t.keepLibrary)
        assertEquals("one cover on screen: the slot and the pill's cover are hidden", setOf(shelfSlot("b"), PILL_SLOT), t.hidden)
        runToEnd()
        val took = compose.mainClock.currentTime - opened
        assertTrue("an open takes about 0.46 s (took $took ms)", took in 440L..560L)
        assertEquals(Flight.NONE, t.flight)
        assertTrue("the pill's cover shows once it has landed", t.hidden.isEmpty())
        assertFalse(t.keepLibrary)
    }

    @Test
    fun everyOpenTakesTheSameTime() {
        show()
        compose.runOnIdle { t.open(book, shelfSlot("b")) { screen = "book" } }
        val first = runToEnd()
        compose.runOnIdle { t.close("b") { screen = "library" } }
        runToEnd()
        compose.runOnIdle { t.open(book, shelfSlot("b")) { screen = "book" } }
        val second = runToEnd()
        assertTrue("same timing every time ($first vs $second ms)", kotlin.math.abs(first - second) <= 60)
    }

    @Test
    fun closingFliesTheCoverBackIntoItsSlot() {
        show()
        compose.runOnIdle { t.open(book, shelfSlot("b")) { screen = "book" } }
        runToEnd()
        val closed = startAt { t.close("b") { screen = "library" } }
        advance(150)
        assertEquals(Flight.OUT, t.flight)
        assertEquals("library", screen)
        assertEquals("the page stays drawn over the Library while it fades", "b", t.keepBook)
        assertEquals(setOf(shelfSlot("b"), PILL_SLOT), t.hidden)
        runToEnd()
        val took = compose.mainClock.currentTime - closed
        assertTrue("a close takes about 0.42 s (took $took ms)", took in 400L..520L)
        assertTrue("the cover is back in its slot", t.hidden.isEmpty())
    }

    /** Step 42b: an audiobook alone: the cover flies into the big listening cover (not the pill), and back from it. */
    @Test
    fun anAudiobookOnlyBookFliesIntoTheListeningCover() {
        show()
        val opened = startAt { t.open(audiobookOnly, shelfSlot("b")) { screen = "book" } }
        advance(200)
        assertEquals(Flight.IN, t.flight)
        assertEquals("the slot and the listening cover are hidden (not the pill's)", setOf(shelfSlot("b"), LISTEN_SLOT), t.hidden)
        assertFalse("the player shows (it's an audiobook)", t.withoutPill)
        runToEnd()
        val took = compose.mainClock.currentTime - opened
        assertTrue("an open takes about 0.54 s (took $took ms)", took in 520L..640L)
        assertTrue(t.hidden.isEmpty())
        val big = t.slots.getValue(LISTEN_SLOT)
        assertEquals("it landed on the listening cover", big, t.to)
        compose.runOnIdle { t.close("b") { screen = "library" } }
        advance(150)
        assertEquals(Flight.OUT, t.flight)
        assertEquals(setOf(shelfSlot("b"), LISTEN_SLOT), t.hidden)
        assertEquals("it flies back from the listening cover", big, t.from)
        runToEnd()
        assertTrue(t.hidden.isEmpty())
    }

    /** Step 42: an ebook alone has no pill: no cover flies, the page fades up and the Library steps back, same timing. */
    @Test
    fun anEbookOnlyBookFadesInsteadOfFlying() {
        show()
        val opened = startAt { t.open(ebookOnly, shelfSlot("b")) { screen = "book" } }
        advance(200)
        assertEquals("no cover flies", Flight.NONE, t.flight)
        assertTrue("the cover stays in its spot", t.hidden.isEmpty())
        assertEquals("book", screen)
        assertTrue(t.keepLibrary)
        assertTrue("the pill fades with the Library", t.withoutPill)
        assertTrue("the page is fading up", t.bookAlpha.value in 0.05f..0.95f && t.bookOffsetDp.value in 0.5f..21.5f)
        assertTrue("the Library steps back", t.libraryScale.value < 1f)
        runToEnd()
        val took = compose.mainClock.currentTime - opened
        assertTrue("an open takes about 0.46 s (took $took ms)", took in 440L..560L)
        assertFalse(t.withoutPill)
        val closed = startAt { t.close("b") { screen = "library" } }
        advance(150)
        assertEquals(Flight.NONE, t.flight)
        assertEquals("library", screen)
        assertEquals("b", t.keepBook)
        runToEnd()
        val tookClose = compose.mainClock.currentTime - closed
        assertTrue("a close takes about 0.42 s (took $tookClose ms)", tookClose in 400L..520L)
        assertEquals(1f, t.libraryAlpha.value)
    }

    @Test
    fun backWhileOpeningStillReturnsToTheLibrary() {
        show()
        compose.runOnIdle { t.open(book, shelfSlot("b")) { screen = "book" } }
        advance(200)
        compose.runOnIdle { t.close("b") { screen = "library" } } // Back, before the open has landed
        // The open lands, then the close starts at once
        val start = compose.mainClock.currentTime
        while (t.flight != Flight.OUT && compose.mainClock.currentTime - start < 1_000) advance(16)
        assertEquals("the reverse flight runs", Flight.OUT, t.flight)
        runToEnd()
        assertEquals("library", screen)
        assertTrue(t.hidden.isEmpty())
        assertFalse(t.running)
    }

    @Test
    fun removeAnimationsGivesAPlainCrossfade() {
        show(reduceMotion = true)
        compose.runOnIdle { t.open(book, shelfSlot("b")) { screen = "book" } }
        advance(50)
        assertEquals("no flight", Flight.NONE, t.flight)
        assertEquals("book", screen)
        advance(400)
        assertFalse(t.running)
    }
}
