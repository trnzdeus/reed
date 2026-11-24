package com.trnzdeus.reed.comic

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.os.Build
import android.util.Log
import java.io.File

/**
 * The sharp piece of a zoomed page (Step 48b): only the part on screen, decoded from the page's own file at full detail
 * ([PageZoom.sharpPiece] says which part and how much to shrink it), with Android's [BitmapRegionDecoder]. One page's
 * decoder is kept open while it's zoomed and closed when another page is decoded or [close] is called.
 */
class PageRegion {
    private var file: File? = null
    private var decoder: BitmapRegionDecoder? = null

    /** [piece] of [page] as a bitmap, or null if it can't be decoded (the screen-size picture stays). Call off the main thread. */
    @Synchronized
    fun decode(page: File, piece: PageZoom.Piece): Bitmap? = try {
        val started = System.nanoTime()
        val d = open(page) ?: return null
        val r = piece.rect
        val bitmap = d.decodeRegion(
            Rect(r.left, r.top, r.right, r.bottom),
            BitmapFactory.Options().apply {
                inSampleSize = piece.sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            },
        )
        Log.i(
            TAG,
            "Sharp piece of ${page.name}: ${r.right - r.left}×${r.bottom - r.top} at (${r.left}, ${r.top}), 1/${piece.sample} → " +
                "${bitmap?.width}×${bitmap?.height} in ${(System.nanoTime() - started) / 1_000_000} ms",
        )
        bitmap
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't decode a piece of ${page.name}", e)
        null
    } catch (e: OutOfMemoryError) {
        Log.w(TAG, "Out of memory decoding a piece of ${page.name}", e)
        null
    }

    @Synchronized
    fun close() {
        decoder?.recycle()
        decoder = null
        file = null
    }

    private fun open(page: File): BitmapRegionDecoder? {
        if (page == file && decoder?.isRecycled == false) return decoder
        close()
        val started = System.nanoTime()
        val d = if (Build.VERSION.SDK_INT >= 31) BitmapRegionDecoder.newInstance(page.path)
        else @Suppress("DEPRECATION") BitmapRegionDecoder.newInstance(page.path, false)
        Log.i(TAG, "Opened ${page.name} for sharp pieces in ${(System.nanoTime() - started) / 1_000_000} ms")
        decoder = d
        file = page
        return d
    }

    private companion object {
        const val TAG = "ComicPages"
    }
}
