package com.trnzdeus.reed.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.trnzdeus.reed.comic.COMIC_STAGE_TAG
import com.trnzdeus.reed.comic.ComicReader
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.ComicPage
import com.trnzdeus.reed.data.ReadableComic
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.ui.theme.ReedTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * F2 (Terry, 8 Dec 2026), on the emulator: the phone's status and navigation bars are hidden while reading, come up for
 * 4 s when Reed's own controls are shown, hide when they hide, come back on leaving, and the page never moves.
 */
@RunWith(AndroidJUnit4::class)
class ImmersiveBarsTest {

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "immersive-test")

    @Before
    fun setUp() {
        dir.deleteRecursively()
        dir.mkdirs()
        // Reed's own activity draws edge to edge (MainActivity.enableEdgeToEdge); the test's activity does the same
        compose.runOnUiThread { compose.activity.enableEdgeToEdge() }
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    /** Records what the screen asked of the bars. */
    private class FakeBars : SystemBars {
        val calls = mutableListOf<String>()
        val shown get() = calls.lastOrNull() == "show"
        override fun show() { calls += "show" }
        override fun hide() { calls += "hide" }
    }

    private fun statusBarVisible(): Boolean {
        var visible = false
        compose.runOnUiThread {
            val decor = compose.activity.window.decorView
            visible = if (Build.VERSION.SDK_INT >= 30) {
                ViewCompat.getRootWindowInsets(decor)?.isVisible(WindowInsetsCompat.Type.statusBars()) ?: true
            } else {
                // Android 8–10: with the edge-to-edge "stable layout" flag the insets keep the status bar's size even
                // while it's hidden, so ask the window which flags the system actually applied (a swipe clears them)
                @Suppress("DEPRECATION")
                (decor.windowSystemUiVisibility and View.SYSTEM_UI_FLAG_FULLSCREEN) == 0
            }
        }
        return visible
    }

    private fun waitForStatusBar(visible: Boolean, ms: Long = 5_000) =
        compose.waitUntil("status bar visible = $visible", ms) { statusBarVisible() == visible }

    @Test
    fun theRuleWithAFakeWindow() {
        val bars = FakeBars()
        var controls by mutableStateOf(true)
        var reading by mutableStateOf(true)
        compose.mainClock.autoAdvance = false
        compose.setContent { if (reading) ImmersiveBars(controlsShown = controls, bars = bars) }
        compose.mainClock.advanceTimeBy(100)
        assertFalse("opening hides them, though the top bar shows", bars.shown)
        controls = false
        compose.mainClock.advanceTimeBy(100)
        assertFalse(bars.shown)
        controls = true // a tap that shows the top bar
        compose.mainClock.advanceTimeBy(100)
        assertTrue("they come up with the top bar", bars.shown)
        compose.mainClock.advanceTimeBy(3_500)
        assertTrue("not yet", bars.shown)
        compose.mainClock.advanceTimeBy(600)
        assertFalse("hidden 4 s later, though the top bar stays", bars.shown)
        controls = false
        compose.mainClock.advanceTimeBy(100)
        controls = true
        compose.mainClock.advanceTimeBy(100)
        assertTrue(bars.shown)
        controls = false // a tap that hides the top bar
        compose.mainClock.advanceTimeBy(100)
        assertFalse("they hide with it at once", bars.shown)
        reading = false // leaving the book
        compose.mainClock.advanceTimeBy(100)
        assertTrue("leaving shows them again", bars.shown)
    }

    @Test
    fun theRealBarsHideAndPeekAndThePageStaysPut() {
        var controls by mutableStateOf(true)
        var reading by mutableStateOf(true)
        compose.setContent {
            Box(Modifier.fillMaxSize()) {
                if (reading) ImmersiveBars(controlsShown = controls)
                Box(Modifier.padding(top = steadyStatusTop()).fillMaxWidth().height(40.dp).testTag("line"))
            }
        }
        waitForStatusBar(false)
        screen("plain-hidden")
        val top = compose.onNodeWithTag("line").getUnclippedBoundsInRoot().top
        assertTrue("room for the status bar is kept while it's hidden", top > 0.dp)
        controls = false
        compose.waitForIdle()
        controls = true
        waitForStatusBar(true)
        screen("plain-peek")
        assertEquals("the line didn't move", top, compose.onNodeWithTag("line").getUnclippedBoundsInRoot().top)
        waitForStatusBar(false, 8_000) // by itself after 4 s
        reading = false
        waitForStatusBar(true)
    }

    @Test
    fun theComicReaderHidesThemAndATapInTheMiddleBringsThemBack() {
        val f = File(dir, "0001.png")
        Bitmap.createBitmap(600, 900, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(200, 180, 140)) }
            .let { b -> f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val comic = ReadableComic("c1", "Test", listOf(ComicPage(f, 600, 900), ComicPage(f, 600, 900)), 0)
        compose.setContent {
            val scope = rememberCoroutineScope()
            val toast = remember { ToastState(scope) }
            ReedTheme(ReadingTheme.NIGHT) {
                ComicReader(
                    comic = comic, book = Book("c1", "Reed Test Comic TEST F2", "", 0f, pageCount = 2), theme = ReadingTheme.NIGHT,
                    settings = null, onSettingsChange = {}, onBack = {}, onPage = {}, toastState = toast,
                )
            }
        }
        waitForStatusBar(false)
        screen("comic-hidden")
        fun pageTop() = compose.onNodeWithContentDescription("Page 1 of 2").getUnclippedBoundsInRoot().top
        val top = pageTop()
        // the controls show on opening; the first tap in the middle hides them, the second shows them and the bars
        compose.onNodeWithTag(COMIC_STAGE_TAG).performTouchInput { click(center) }
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        assertFalse(statusBarVisible())
        compose.onNodeWithTag(COMIC_STAGE_TAG).performTouchInput { click(center) }
        compose.mainClock.advanceTimeBy(600)
        waitForStatusBar(true)
        screen("comic-peek")
        assertEquals("the page didn't move", top, pageTop())
    }

    /** The whole screen with the phone's own bars, for the run report (Android/data/com.trnzdeus.reed/files/f2-shots/). */
    private fun screen(name: String) {
        compose.waitForIdle()
        Thread.sleep(400) // the bars' own slide animation
        val shot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "f2-shots")
        dir.mkdirs()
        File(dir, "$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
