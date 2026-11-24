package com.trnzdeus.reed.comic

import android.graphics.Bitmap
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.trnzdeus.reed.data.ComicPage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The decoded pages (Step 48): only the current page and its two neighbours, so turning never waits and memory stays
 * small (three screen-sized pictures, about 21 MB on a Pixel 8). [focus] is called when a page settles: what's missing is
 * decoded on a background thread, the current page first, then the next, then the previous; pages further away are let go.
 * A page that can't be decoded is remembered as failed ("This page can't be shown").
 */
@Stable
class PageCache(private val pages: List<ComicPage>, private val scope: CoroutineScope) {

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

    /** Page [current] is the one shown: keep it and its neighbours, decode what's missing, let the rest go. */
    fun focus(current: Int) {
        if (areaW <= 0f || areaH <= 0f) return
        val keep = listOf(current, current + 1, current - 1).filter { it in pages.indices }
        (decoded.keys - keep.toSet()).forEach { decoded.remove(it) }
        (jobs.keys - keep.toSet()).forEach { jobs.remove(it)?.cancel() }
        for (i in keep) {
            if (i in decoded || failed[i] == true || jobs[i]?.isActive == true) continue
            jobs[i] = scope.launch {
                val page = pages[i]
                // at the fitted size, never more than twice the screen's area (Width / Height of a big page: the sharp
                // piece shows the detail when needed)
                val (w, h) = PageFit.decodeSize(page.width, page.height, PageFit.of(fit, page.width, page.height, areaW, areaH), 2f * areaW * areaH)
                val bitmap: Bitmap? = withContext(Dispatchers.IO) { PageDecoder.decode(page.file, w, h) }
                if (bitmap == null) failed[i] = true else decoded[i] = bitmap.asImageBitmap()
                jobs.remove(i)
            }
        }
    }

    /** How many pictures are held right now (for the memory check's log). */
    val held: Int get() = decoded.size
}
