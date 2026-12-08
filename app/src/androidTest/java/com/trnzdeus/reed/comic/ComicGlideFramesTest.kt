package com.trnzdeus.reed.comic

import android.graphics.Bitmap
import android.graphics.Color
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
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
            // T2 (9 Dec 2026): GitHub's emulator draws with software graphics (SwiftShader, ~60 ms a frame whatever Reed
            // does), so frame speed is judged only where the graphics are real (the Mac's emulator, phones)
            val renderer = glRenderer()
            Log.i("ReedComic", "F3 glide renderer: $renderer")
            if (renderer.contains("SwiftShader", ignoreCase = true)) return
            assertTrue("average frame $avg ms", avg <= 25f)
        }
    }

    /** The GL renderer's name, from a tiny off-screen EGL context ("" when it can't be read). */
    private fun glRenderer(): String = runCatching {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        EGL14.eglInitialize(display, IntArray(1), 0, IntArray(1), 0)
        val configs = arrayOfNulls<EGLConfig>(1)
        EGL14.eglChooseConfig(
            display,
            intArrayOf(EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE),
            0, configs, 0, 1, IntArray(1), 0,
        )
        val context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        val surface = EGL14.eglCreatePbufferSurface(display, configs[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        EGL14.eglMakeCurrent(display, surface, surface, context)
        val name = GLES20.glGetString(GLES20.GL_RENDERER).orEmpty()
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, surface)
        EGL14.eglDestroyContext(display, context)
        name
    }.getOrDefault("")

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
