package com.trnzdeus.reed.data.comics

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * The Pages grid's thumbnails, made once and kept with the comic (fix step after the comics timing session, 25 Nov
 * 2026): "books/<id>/thumbs/0001.jpg", [WIDTH] px wide, beside "pages/0001.png". Before, the grid decoded every full page
 * (a 4000 × 6000 scan too) each time it opened: 0.85 s for the first 12 on the emulator, ~3.4 s on the Redmi.
 *
 * - Picture comics (CBZ, pictures, CBR, CB7, CBT) get them in the background right after they're added (2 at a time;
 *   after the 26 Nov timing session: making them before adding slowed archive imports by 24–49%); comics added before
 *   get the missing ones in the background the first time they open; the grid makes a missing one itself when its cell
 *   is on screen ([make]). All of them skip a page whose thumbnail exists by the time its turn comes ([makeMissing]).
 * - PDF comics need none: their page files already ARE 320 px thumbnails drawn at import (Step 50).
 * - A missing or broken thumbnail is never a problem: the grid falls back to the page itself.
 */
object ComicThumbs {
    /** The grid's thumbnail width in pixels (the app's Thumbnails.WIDTH decodes them at this size). */
    const val WIDTH = 160
    const val FOLDER = "thumbs"
    private const val TAG = "ComicThumbs"

    /** The thumbnail of the page file [page] ("…/pages/0001.png" → "…/thumbs/0001.jpg"). */
    fun fileFor(page: File): File = File(File(page.parentFile?.parentFile, FOLDER), page.nameWithoutExtension + ".jpg")

    /**
     * Makes the missing thumbnails of [pages], [lanes] at a time, on background threads; returns how many were made. A
     * page whose thumbnail appeared meanwhile (the grid made it) is skipped. Stops when its coroutine is cancelled.
     */
    suspend fun makeMissing(pages: List<File>, lanes: Int = 2): Int {
        val started = System.nanoTime()
        val next = AtomicInteger(0)
        val made = AtomicInteger(0)
        coroutineScope { // returns once every lane is done
            repeat(lanes.coerceAtLeast(1)) {
                launch(Dispatchers.IO) {
                    while (isActive) {
                        val i = next.getAndIncrement()
                        if (i >= pages.size) break
                        val p = pages[i]
                        val out = fileFor(p)
                        if (p.isFile && !out.isFile && make(p, out)) made.incrementAndGet()
                    }
                }
            }
        }
        if (made.get() > 0) Log.i(TAG, "Made ${made.get()} of ${pages.size} thumbnails in ${(System.nanoTime() - started) / 1_000_000} ms ($lanes at a time)")
        return made.get()
    }

    /**
     * One thumbnail: [page] decoded small (the largest power-of-two shrink still at least [WIDTH] wide, never at full
     * size), scaled to [WIDTH] px wide (at most 4 × as tall), saved as a JPEG through a temporary file (never half-written).
     */
    fun make(page: File, out: File): Boolean {
        var bitmap: Bitmap? = null
        var scaled: Bitmap? = null
        // its own temporary name: the grid and the background job may make the same one at the same moment
        val tmp = File(out.parentFile, "${out.name}.${Thread.currentThread().id}.tmp")
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(page.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= WIDTH) sample *= 2
            bitmap = BitmapFactory.decodeFile(page.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return false
            val w = minOf(WIDTH, bitmap.width)
            val h = (bitmap.height.toLong() * w / bitmap.width).toInt().coerceIn(1, WIDTH * 4)
            scaled = if (w == bitmap.width && h == bitmap.height) bitmap else Bitmap.createScaledBitmap(bitmap, w, h, true)
            // the comic was removed meanwhile: don't bring its folder back
            if (out.parentFile?.parentFile?.isDirectory != true) return false
            out.parentFile?.mkdirs()
            tmp.outputStream().use { if (!scaled.compress(Bitmap.CompressFormat.JPEG, 85, it)) return false }
            tmp.renameTo(out)
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't make the thumbnail of ${page.name}", e)
            false
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "Out of memory making the thumbnail of ${page.name}", e)
            false
        } finally {
            if (scaled !== bitmap) scaled?.recycle()
            bitmap?.recycle()
            tmp.delete()
        }
    }
}
