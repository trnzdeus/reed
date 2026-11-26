package com.trnzdeus.reed.data.comics

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import java.io.File

/**
 * The Pages grid's thumbnails, made once and kept with the comic (fix step after the comics timing session, 25 Nov
 * 2026): "books/<id>/thumbs/0001.jpg", [WIDTH] px wide, beside "pages/0001.png". Before, the grid decoded every full page
 * (a 4000 × 6000 scan too) each time it opened: 0.85 s for the first 12 on the emulator, ~3.4 s on the Redmi.
 *
 * - Picture comics (CBZ, pictures, CBR, CB7, CBT) get them at import ([makeAll]); comics added before get the missing
 *   ones in the background the first time they open ([makeMissing]).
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

    /** Makes the thumbnail of every page in [pages]; returns how many were made. Stops early when [keepGoing] says so. */
    fun makeAll(pages: List<File>, keepGoing: () -> Boolean = { true }): Int {
        val started = System.nanoTime()
        var made = 0
        for (p in pages) {
            if (!keepGoing()) break
            if (make(p, fileFor(p))) made++
        }
        Log.i(TAG, "Made $made of ${pages.size} thumbnails in ${(System.nanoTime() - started) / 1_000_000} ms")
        return made
    }

    /** Like [makeAll], only for the pages that have none yet (comics added before thumbnails were kept). */
    fun makeMissing(pages: List<File>, keepGoing: () -> Boolean = { true }): Int {
        val missing = pages.filter { it.isFile && !fileFor(it).isFile }
        return if (missing.isEmpty()) 0 else makeAll(missing, keepGoing)
    }

    /**
     * One thumbnail: [page] decoded small (the largest power-of-two shrink still at least [WIDTH] wide, never at full
     * size), scaled to [WIDTH] px wide (at most 4 × as tall), saved as a JPEG through a temporary file (never half-written).
     */
    fun make(page: File, out: File): Boolean {
        var bitmap: Bitmap? = null
        var scaled: Bitmap? = null
        val tmp = File(out.parentFile, out.name + ".tmp")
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
