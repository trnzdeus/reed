package com.trnzdeus.reed.comic

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.trnzdeus.reed.data.ComicPage
import com.trnzdeus.reed.data.comics.ComicThumbs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Small pictures of the pages for the Pages panel (Step 48b): about [WIDTH] px wide, only for the cells on screen (the
 * grid asks as it scrolls), at most two at a time, and the [KEEP] most recently asked for are kept (about 10 MB). Let go
 * with [clear] when the reader closes.
 *
 * Since the fix step after the comics timing session they come from the comic's stored thumbnails ([ComicThumbs], made
 * in the background once the comic is added); a visible cell whose thumbnail isn't made yet makes it (and keeps it), a
 * PDF's page files are thumbnails already ([makeMissing] false); a cell that scrolled away before its turn is dropped
 * ([forget]), so the cells on screen always come first.
 */
@Stable
class Thumbnails(private val pages: List<ComicPage>, private val scope: CoroutineScope, private val makeMissing: Boolean = true) {

    private val ready = mutableStateMapOf<Int, ImageBitmap>()
    private val order = ArrayDeque<Int>()
    private val jobs = HashMap<Int, Job>()
    private val failed = HashSet<Int>()
    private val lanes = Semaphore(2)

    /** Page [index]'s thumbnail, or null while it's being made (asking starts it). Read while drawing: redraws when it's ready. */
    operator fun get(index: Int): ImageBitmap? {
        ready[index]?.let { touch(index); return it }
        if (index !in pages.indices || index in failed || jobs[index]?.isActive == true) return null
        jobs[index] = scope.launch {
            val page = pages[index]
            val w = minOf(WIDTH, page.width.coerceAtLeast(1))
            val h = (page.height.toLong() * w / page.width.coerceAtLeast(1)).toInt().coerceIn(1, WIDTH * 4)
            val bitmap = lanes.withPermit {
                withContext(Dispatchers.IO) {
                    val thumb = ComicThumbs.fileFor(page.file)
                    // still missing (the background job hasn't reached it): this cell is on screen, make it now
                    if (makeMissing && !thumb.isFile) ComicThumbs.make(page.file, thumb)
                    (if (thumb.isFile) PageDecoder.decode(thumb, w, h) else null) ?: PageDecoder.decode(page.file, w, h)
                }
            }
            if (bitmap == null) failed += index else {
                ready[index] = bitmap.asImageBitmap()
                touch(index)
                while (order.size > KEEP) ready.remove(order.removeFirst())
            }
            jobs.remove(index)
        }
        return null
    }

    /** Cell [index] left the screen: if its thumbnail isn't being made yet, don't (the cells on screen go first). */
    fun forget(index: Int) {
        if (index !in ready) jobs.remove(index)?.cancel()
    }

    private fun touch(index: Int) {
        order.remove(index)
        order.addLast(index)
    }

    fun clear() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        ready.clear()
        order.clear()
    }

    companion object {
        const val WIDTH = ComicThumbs.WIDTH
        const val KEEP = 80
    }
}
