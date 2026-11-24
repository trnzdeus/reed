package com.trnzdeus.reed.comic

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.trnzdeus.reed.data.ComicPage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Small pictures of the pages for the Pages panel (Step 48b): decoded about [WIDTH] px wide (never a full page), only for
 * the cells on screen (the grid asks as it scrolls), at most two at a time, and the [KEEP] most recently asked for are
 * kept (about 10 MB). Let go with [clear] when the reader closes.
 */
@Stable
class Thumbnails(private val pages: List<ComicPage>, private val scope: CoroutineScope) {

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
            val bitmap = lanes.withPermit { withContext(Dispatchers.IO) { PageDecoder.decode(page.file, w, h) } }
            if (bitmap == null) failed += index else {
                ready[index] = bitmap.asImageBitmap()
                touch(index)
                while (order.size > KEEP) ready.remove(order.removeFirst())
            }
            jobs.remove(index)
        }
        return null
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
        const val WIDTH = 160
        const val KEEP = 80
    }
}
