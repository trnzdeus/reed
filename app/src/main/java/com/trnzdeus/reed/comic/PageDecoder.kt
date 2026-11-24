package com.trnzdeus.reed.comic

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import android.util.Log
import java.io.File

/**
 * Decodes one comic page at the size it's shown (Step 48): never the full-resolution picture (a 4000 × 6000 scan would be
 * 96 MB in memory; at a Pixel 8's screen it's about 7 MB).
 * - Android 9+: [ImageDecoder] with a target size (it scales while decoding).
 * - Android 8: [BitmapFactory] with the largest power-of-two shrink that stays above the target, then one scale.
 */
object PageDecoder {

    /** [file] as a bitmap [w]×[h] px (from [PageFit.decodeSize]); null if it can't be decoded ("This page can't be shown"). */
    fun decode(file: File, w: Int, h: Int): Bitmap? = try {
        val started = System.nanoTime()
        val bitmap = if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, _, _ ->
                decoder.setTargetSize(w, h)
                // software: drawn by Compose like any picture; memory is freed as soon as the page leaves the cache
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.memorySizePolicy = ImageDecoder.MEMORY_POLICY_LOW_RAM
            }
        } else {
            decodeOld(file, w, h)
        }
        Log.i(TAG, "Decoded ${file.name} at ${bitmap?.width}×${bitmap?.height} in ${(System.nanoTime() - started) / 1_000_000} ms")
        bitmap
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't decode ${file.name}", e)
        null
    } catch (e: OutOfMemoryError) {
        Log.w(TAG, "Out of memory decoding ${file.name}", e)
        null
    }

    private fun decodeOld(file: File, w: Int, h: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= w && bounds.outHeight / (sample * 2) >= h) sample *= 2
        val decoded = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        if (decoded.width == w && decoded.height == h) return decoded
        return Bitmap.createScaledBitmap(decoded, w, h, true).also { if (it !== decoded) decoded.recycle() }
    }

    private const val TAG = "ComicPages"
}
