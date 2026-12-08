package com.trnzdeus.reed.comic

import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Offset
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.ComicPage
import com.trnzdeus.reed.data.ReadableComic
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.ui.ToastState
import com.trnzdeus.reed.ui.theme.ReedTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * F3, on the emulator with the real screen clock (not the test's virtual one): a zoomed page's glide after a fling, its
 * frames counted as they're drawn. The numbers go to the log ("ReedComic glide …") for the run report; the test fails only
 * when the glide is far from smooth (average frame over 25 ms, i.e. under 40 fps), as the emulator swings.
 */
@RunWith(AndroidJUnit4::class)
class ComicGlideFramesTest {
    private val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "comic-glide-test")

    @Before
    fun setUp() {
        dir.deleteRecursively()
        dir.mkdirs()
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun aGlideRunsSmoothly() {
        // a big page (like a real scan), so the sharp piece's decoding is part of what's measured
        val f = File(dir, "0001.png")
        Bitmap.createBitmap(2400, 3600, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(210, 180, 140)) }
            .let { b -> f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val comic = ReadableComic("g1", "Test", listOf(ComicPage(f, 2400, 3600), ComicPage(f, 2400, 3600)), 0)
        var reader: ComicReaderState? = null
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { a ->
                a.enableEdgeToEdge()
                a.setContent {
                    val scope = rememberCoroutineScope()
                    val toast = remember { ToastState(scope) }
                    ReedTheme(ReadingTheme.PAPER) {
                        ComicReader(
                            comic = comic, book = Book("g1", "Reed Test Comic TEST F3", "", 0f, pageCount = 2),
                            theme = ReadingTheme.PAPER, settings = null, onSettingsChange = {}, onBack = {}, onPage = {},
                            toastState = toast, onState = { reader = it },
                        )
                    }
                }
            }
            waitFor { reader != null && reader!!.areaW > 10f }
            SystemClock.sleep(1500) // the opening settles
            val results = mutableListOf<ComicReaderState.GlideStats>()
            repeat(3) { i ->
                scenario.onActivity { reader!!.doubleTap(Offset(reader!!.areaW / 2, reader!!.areaH / 2)) }
                SystemClock.sleep(800)
                scenario.onActivity { a ->
                    val d = a.resources.displayMetrics.density
                    // up, then down, then up again: a brisk flick each time
                    reader!!.fling(0f, if (i % 2 == 0) -3000f * d else 3000f * d, d)
                }
                waitFor(10_000) { !reader!!.gliding }
                results += reader!!.lastGlide!!
                scenario.onActivity { reader!!.doubleTap(Offset(reader!!.areaW / 2, reader!!.areaH / 2)) } // back out
                SystemClock.sleep(800)
            }
            results.forEach { Log.i("ReedComic", "F3 glide frames: $it, average ${"%.1f".format(it.ms.toFloat() / it.frames)} ms") }
            val frames = results.sumOf { it.frames }
            val ms = results.sumOf { it.ms }
            val avg = ms.toFloat() / frames
            Log.i("ReedComic", "F3 glide total: $frames frames in $ms ms, average ${"%.1f".format(avg)} ms, worst ${results.maxOf { it.worstFrameMs }} ms")
            assertTrue("glides ran (${results})", frames > 20)
            assertTrue("average frame $avg ms", avg <= 25f)
        }
    }

    private fun waitFor(ms: Long = 5000, ok: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < until) {
            var done = false
            InstrumentationRegistry.getInstrumentation().runOnMainSync { done = runCatching(ok).getOrDefault(false) }
            if (done) return
            SystemClock.sleep(50)
        }
        throw AssertionError("timed out")
    }
}
