package com.trnzdeus.reed.comic

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.ComicDirection
import com.trnzdeus.reed.data.ComicPage
import com.trnzdeus.reed.data.ReadableComic
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.ui.ToastState
import com.trnzdeus.reed.ui.theme.ReedTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Step 48b, on the emulator: real fingers on the page reader (Compose injects the touches, two fingers for a pinch):
 * double-tap and pinch zoom, dragging a zoomed page and turning only at its edge, right to left, and the page ribbon.
 */
@RunWith(AndroidJUnit4::class)
class ComicReaderTest {

    // F2: edge to edge like Reed's own activity, so hiding the phone's bars never resizes the screen under the test
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "comic-reader-test")
    private val pages = mutableListOf<Int>()
    private val marks = mutableListOf<Pair<Int, Boolean>>()

    @Before
    fun setUp() {
        dir.deleteRecursively()
        dir.mkdirs()
        compose.runOnUiThread { compose.activity.enableEdgeToEdge() }
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun comic(count: Int, direction: ComicDirection = ComicDirection.LTR): ReadableComic {
        val list = (0 until count).map { i ->
            val f = File(dir, "%04d.png".format(i + 1))
            val b = Bitmap.createBitmap(600, 900, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(200 + i * 10, 180, 140)) }
            f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            ComicPage(f, 600, 900)
        }
        return ReadableComic("c1", "Test", list, 0, direction = direction)
    }

    private fun show(comic: ReadableComic, theme: ReadingTheme = ReadingTheme.PAPER) {
        compose.setContent {
            val scope = rememberCoroutineScope()
            val toast = remember { ToastState(scope) }
            var bookmarks by remember { mutableStateOf(emptyList<Int>()) }
            ReedTheme(theme) {
                ComicReader(
                    comic = comic,
                    book = Book("c1", "Reed Test Comic TEST F1", "", 0f, pageCount = comic.pages.size),
                    theme = theme,
                    settings = null,
                    onSettingsChange = {},
                    onBack = {},
                    onPage = { pages += it },
                    toastState = toast,
                    bookmarks = bookmarks,
                    onBookmark = { p, on ->
                        marks += p to on
                        bookmarks = if (on) (bookmarks + p).sorted() else bookmarks - p
                    },
                    onState = { reader = it },
                )
            }
        }
        compose.waitForIdle()
    }

    private fun zoomPill() = compose.onAllNodesWithTag(COMIC_ZOOM_PILL_TAG).fetchSemanticsNodes()

    private var reader: ComicReaderState? = null
    private fun view(): PageZoom.View = compose.runOnIdle { reader!!.viewOf(reader!!.page) }
    private fun viewNow(): PageZoom.View {
        var v: PageZoom.View? = null
        compose.runOnUiThread { v = reader!!.viewOf(reader!!.page) }
        return v!!
    }
    private fun glidingNow(): Boolean {
        var g = false
        compose.runOnUiThread { g = reader!!.gliding }
        return g
    }

    // ---- F3: momentum

    @Test
    fun aFlingKeepsTheZoomedPageGlidingAfterTheFingerLifts() {
        show(comic(3))
        compose.onNodeWithTag(COMIC_STAGE_TAG).performTouchInput { doubleClick(center) }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        // a quick flick up: 150 px in 30 ms (~5000 px/s)
        compose.onNodeWithTag(COMIC_STAGE_TAG).performTouchInput {
            swipeUp(startY = centerY + 75f, endY = centerY - 75f, durationMillis = 30)
        }
        compose.mainClock.advanceTimeByFrame()
        val lifted = viewNow()
        assertTrue("gliding after the lift", glidingNow())
        compose.mainClock.advanceTimeBy(200)
        val later = viewNow()
        assertTrue("moved on up after the lift (${lifted.y} → ${later.y})", later.y < lifted.y - 20f)
        compose.mainClock.advanceTimeBy(5000)
        assertTrue("stopped", !glidingNow())
        compose.mainClock.autoAdvance = true
        assertEquals(emptyList<Int>(), pages) // a fling never turns
        assertEquals(0f, compose.runOnIdle { reader!!.offset }, 0f)
    }

    @Test
    fun aSidewaysFlingStopsAtThePagesEdgeAndNeverTurns() {
        show(comic(3))
        compose.onNodeWithTag(COMIC_STAGE_TAG).performTouchInput { doubleClick(center) }
        compose.waitForIdle()
        val r = reader!!
        // a short, very fast flick left: the finger stays well inside the page; the glide carries it to the edge
        compose.onNodeWithTag(COMIC_STAGE_TAG).performTouchInput {
            swipeLeft(startX = centerX + width * 0.08f, endX = centerX - width * 0.08f, durationMillis = 20)
        }
        compose.waitForIdle()
        val v = view()
        val (mx, _) = compose.runOnIdle { PageZoom.bounds(r.boxOf(r.page), v.zoom, r.areaW, r.areaH) }
        assertEquals("at the right edge of the page, not past it", -mx, v.x, 0.5f)
        assertEquals(emptyList<Int>(), pages)
        assertEquals(0f, compose.runOnIdle { r.offset }, 0f)
        compose.onNodeWithText("2.2× · DOUBLE-TAP TO RESET").assertExists()
        // the glide's frames (virtual clock here; the real-time numbers come from ComicGlideFramesTest)
        assertTrue(compose.runOnIdle { r.lastGlide!!.frames } > 5)
    }

    @Test
    fun aTouchStopsTheGlideAtOnce() {
        show(comic(3))
        compose.onNodeWithTag(COMIC_STAGE_TAG).performTouchInput { doubleClick(center) }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag(COMIC_STAGE_TAG).performTouchInput {
            swipeUp(startY = centerY + 75f, endY = centerY - 75f, durationMillis = 30)
        }
        compose.mainClock.advanceTimeBy(80)
        assertTrue(glidingNow())
        compose.onNodeWithTag(COMIC_STAGE_TAG).performTouchInput { down(center) }
        compose.mainClock.advanceTimeByFrame()
        val held = viewNow()
        assertTrue("stopped by the touch", !glidingNow())
        compose.mainClock.advanceTimeBy(500)
        assertEquals(held, viewNow())
        compose.onNodeWithTag(COMIC_STAGE_TAG).performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(emptyList<Int>(), pages)
    }

    @Test
    fun aDoubleTapZoomGlidesInsteadOfJumping() {
        show(comic(3))
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag(COMIC_STAGE_TAG).performTouchInput { doubleClick(center) }
        compose.mainClock.advanceTimeBy(100)
        val mid = viewNow().zoom
        assertTrue("part way at 100 ms ($mid)", mid > 1.05f && mid < 2.2f)
        compose.mainClock.advanceTimeBy(400)
        assertEquals(2.2f, viewNow().zoom, 0.001f)
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun aDoubleTapZoomsAndAnotherZoomsBackOut() {
        show(comic(3))
        compose.onNodeWithTag(COMIC_STAGE_TAG).performTouchInput { doubleClick(center) }
        compose.waitForIdle()
        compose.onNodeWithText("2.2× · DOUBLE-TAP TO RESET").assertExists()
        compose.onNodeWithTag(COMIC_STAGE_TAG).performTouchInput { doubleClick(center) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(600)
        assertTrue("the pill is gone", zoomPill().isEmpty())
        assertEquals(emptyList<Int>(), pages) // a double-tap never turns
    }

    @Test
    fun twoFingersPinchToZoom() {
        show(comic(3))
        compose.onNodeWithTag(COMIC_STAGE_TAG).performTouchInput {
            val c = center
            pinch(c - Offset(40f, 0f), c - Offset(300f, 0f), c + Offset(40f, 0f), c + Offset(300f, 0f), durationMillis = 400)
        }
        compose.waitForIdle()
        // the fingers moved 80 → 600 px apart (7.5×): held at the 4× limit
        compose.onNodeWithText("4.0× · DOUBLE-TAP TO RESET").assertExists()
        assertEquals(emptyList<Int>(), pages) // a pinch never turns, even though both fingers moved sideways
    }

    @Test
    fun aZoomedPageTurnsOnlyOnceItsEdgeIsReached() {
        show(comic(3))
        compose.onNodeWithTag(COMIC_STAGE_TAG).performTouchInput { doubleClick(center) }
        compose.waitForIdle()
        // a short drag left: the zoomed page moves inside its edges, no turn
        compose.onNodeWithTag(COMIC_STAGE_TAG).performTouchInput { swipeLeft(startX = centerX + width * 0.15f, endX = centerX - width * 0.15f, durationMillis = 400) }
        compose.waitForIdle()
        assertEquals(emptyList<Int>(), pages)
        compose.onNodeWithText("2.2× · DOUBLE-TAP TO RESET").assertExists()
        // further: past the page's edge, the strip follows and the page turns (and the zoom resets on the new page)
        repeat(3) {
            compose.onNodeWithTag(COMIC_STAGE_TAG).performTouchInput { swipeLeft(startX = width * 0.9f, endX = width * 0.1f, durationMillis = 300) }
            compose.waitForIdle()
        }
        assertEquals(1, pages.firstOrNull())
        assertTrue("not zoomed on the new page", zoomPill().isEmpty())
    }

    @Test
    fun rightToLeftSwipeRightAndTheLeftEdgeGoForward() {
        show(comic(4, ComicDirection.RTL))
        compose.onNodeWithTag(COMIC_STAGE_TAG).performTouchInput { swipeRight(startX = width * 0.2f, endX = width * 0.8f, durationMillis = 300) }
        compose.waitForIdle()
        assertEquals(listOf(1), pages)
        // a tap on the left edge: the next page
        compose.onNodeWithTag(COMIC_STAGE_TAG).performTouchInput { click(Offset(width * 0.1f, centerY)) }
        compose.waitForIdle()
        assertEquals(listOf(1, 2), pages)
        // swiping left goes back
        compose.onNodeWithTag(COMIC_STAGE_TAG).performTouchInput { swipeLeft(startX = width * 0.8f, endX = width * 0.2f, durationMillis = 300) }
        compose.waitForIdle()
        assertEquals(listOf(1, 2, 1), pages)
    }

    @Test
    fun theRibbonBookmarksThePageWithUndo() {
        show(comic(3))
        compose.onNodeWithTag(COMIC_RIBBON_TAG).performClick()
        compose.waitForIdle()
        assertEquals(listOf(0 to true), marks)
        compose.onNodeWithText("Page bookmarked", substring = true).assertExists()
        compose.onNodeWithTag(COMIC_PAGE_MARK_TAG).assertExists() // the small ribbon on the page's corner
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        assertEquals(listOf(0 to true, 0 to false), marks)
        assertTrue(compose.onAllNodesWithTag(COMIC_PAGE_MARK_TAG).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun thePagesPanelOpensAPage() {
        show(comic(6))
        compose.onNodeWithTag(COMIC_PAGES_BUTTON_TAG).performClick()
        compose.waitForIdle()
        val thumbs = compose.onAllNodesWithTag(COMIC_THUMB_TAG)
        assertEquals(6, thumbs.fetchSemanticsNodes().size)
        thumbs[4].performClick()
        compose.waitForIdle()
        assertEquals(listOf(4), pages)
    }

    /**
     * F1 (Terry, 8 Dec 2026): the surround is plain black in every theme, the page keeps its own colours. A picture of each
     * theme is kept in the app's files (Android/data/com.trnzdeus.reed/files/f1-shots/) for the run report.
     */
    @Test
    fun theSurroundIsBlackInEveryTheme() {
        val shots = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "f1-shots")
        shots.mkdirs()
        // a tall, narrow page (1 : 3), so the fitted page leaves black on both sides
        val f = File(dir, "0001.png")
        Bitmap.createBitmap(300, 900, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(200, 180, 140)) }
            .let { b -> f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val comic = ReadableComic("c1", "Test", listOf(ComicPage(f, 300, 900), ComicPage(f, 300, 900)), 0)
        var theme by mutableStateOf(ReadingTheme.PAPER)
        compose.setContent {
            val scope = rememberCoroutineScope()
            val toast = remember { ToastState(scope) }
            ReedTheme(theme) {
                ComicReader(
                    comic = comic, book = Book("c1", "Reed Test Comic TEST F1", "", 0f, pageCount = 2), theme = theme,
                    settings = null, onSettingsChange = {}, onBack = {}, onPage = {}, toastState = toast,
                )
            }
        }
        for (t in ReadingTheme.entries) {
            theme = t
            compose.waitForIdle()
            fun shot() = compose.onNodeWithTag(COMIC_STAGE_TAG).captureToImage().asAndroidBitmap()
            // the page is decoded off the main thread: wait until it's drawn (its own colour in the middle)
            compose.waitUntil(5_000) { shot().let { it.getPixel(it.width / 2, it.height / 2) } == Color.rgb(200, 180, 140) }
            val image = shot()
            File(shots, "comic-${t.name.lowercase()}.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            // beside the page, halfway down: black
            assertEquals("$t: the surround is black", Color.BLACK, image.getPixel(4, image.height / 2))
            assertEquals("$t: the surround is black", Color.BLACK, image.getPixel(image.width - 5, image.height / 2))
        }
    }
}
