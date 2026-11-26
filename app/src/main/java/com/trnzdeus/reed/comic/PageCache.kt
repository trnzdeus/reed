package com.trnzdeus.reed.comic

import android.graphics.Bitmap
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.trnzdeus.reed.data.ComicPage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The decoded pages (Step 48): only the current page and its two neighbours, so turning never waits and memory stays
 * small (three screen-sized pictures, about 21 MB on a Pixel 8). [focus] is called when a page settles: what's missing is
 * decoded on a background thread, the current page first (alone), then the next, then the previous; pages further away are let go.
 * A page that can't be decoded is remembered as failed ("This page can't be shown").
 */
@Stable
class PageCache(private val pages: List<ComicPage>, private val renderer: PageRenderer, private val scope: CoroutineScope) {

    private val decoded = mutableStateMapOf<Int, ImageBitmap>()
    private val failed = mutableStateMapOf<Int, Boolean>()
    private val jobs = HashMap<Int, Job>()
    private var areaW = 0f
    private var areaH = 0f
    private var fit = com.trnzdeus.reed.data.ComicFit.SCREEN

    /** Page [index]'s picture if it's ready (null while it's being decoded). Read while drawing: redraws when it arrives. */
    operator fun get(index: Int): ImageBitmap? = decoded[index]
    fun failed(index: Int): Boolean = failed[index] == true

    /** The reader's size or the fit changed (rotation, a fold, Page view's Fit): pages are decoded again at the new size. */
    fun resize(w: Float, h: Float, current: Int, fit: com.trnzdeus.reed.data.ComicFit = this.fit) {
        if (w == areaW && h == areaH && fit == this.fit) return
        areaW = w
        areaH = h
        this.fit = fit
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        decoded.clear()
        failed.clear()
        focus(current)
    }

    /**
     * Page [current] is the one shown: keep it and its neighbours, decode what's missing, let the rest go. The page you
     * see is decoded first and ALONE; its neighbours start only once it's on screen (fix step after the comics timing
     * session: decoding all three at once made opening's first page 3–7× slower, ~180 ms instead of ~17 ms). Only when it
     * isn't ready yet (opening, a jump from the grid): a page that's already prepared starts its neighbours at once.
     */
    fun focus(current: Int) {
        if (areaW <= 0f || areaH <= 0f) return
        val keep = listOf(current, current + 1, current - 1).filter { it in pages.indices }
        (decoded.keys - keep.toSet()).forEach { decoded.remove(it) }
        (jobs.keys - keep.toSet()).forEach { jobs.remove(it)?.cancel() }
        neighbours?.cancel()
        if (current in decoded) {
            // turning onto a page that was already prepared: nothing to wait for, prepare the next ones at once
            // (fix after the 26 Nov timing session: waiting here on every turn made fast flips wait 40–71 ms a page)
            for (i in keep.drop(1)) launchPage(i)
            return
        }
        launchPage(current)
        neighbours = scope.launch {
            jobs[current]?.join()
            if (current in decoded) awaitOnScreen()
            for (i in keep.drop(1)) launchPage(i)
        }
    }

    private var neighbours: Job? = null

    private fun launchPage(i: Int) {
        if (i !in pages.indices || i in decoded || failed[i] == true || jobs[i]?.isActive == true) return
        jobs[i] = scope.launch {
            val page = pages[i]
            // at the fitted size, never more than twice the screen's area (Width / Height of a big page: the sharp
            // piece shows the detail when needed)
            val (w, h) = PageFit.decodeSize(page.width, page.height, PageFit.of(fit, page.width, page.height, areaW, areaH), 2f * areaW * areaH)
            val bitmap: Bitmap? = renderer.page(i, w, h) // a picture decoded, or a PDF page drawn (Step 50)
            if (bitmap == null) failed[i] = true else decoded[i] = bitmap.asImageBitmap()
            jobs.remove(i)
        }
    }

    /** Two frames: the one that draws the new page, then the next (so it's really on screen). */
    private suspend fun awaitOnScreen() {
        try {
            withFrameNanos { }
            withFrameNanos { }
        } catch (e: IllegalStateException) {
            delay(32) // no frame clock (only in tests)
        }
    }

    /** How many pictures are held right now (for the memory check's log). */
    val held: Int get() = decoded.size
}
