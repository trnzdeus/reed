package com.trnzdeus.reed.archive

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.IOException

/** A PDF's pages as the helper found them (Step 50): each page's size in points. */
class PdfListing(val widths: FloatArray, val heights: FloatArray)

/**
 * PDF comics in the ":archive" helper process (Step 50). Android's PdfRenderer runs Android's PDF engine (C code)
 * inside whichever process calls it, so at import every page is drawn once here, at thumbnail size: if one crashes or
 * hangs the engine, only the helper ends (and the comic isn't added). Reading draws the pages in Reed itself, which is
 * safe because every page has drawn once already.
 */
object PdfJob {

    /** Thumbnails: [THUMB_WIDTH] px wide (the Pages grid shows them at ~160 px; twice that stays crisp). */
    const val THUMB_WIDTH = 320
    const val COVER_WIDTH = 600
    const val COVER_NAME = "cover.jpg"

    fun thumbName(page: Int): String = "%04d.jpg".format(page + 1)

    /** Opens [path]: a password → [ArchiveProblem.PROTECTED], anything else wrong → [ArchiveProblem.DAMAGED]. */
    private inline fun <T> open(path: String, block: (PdfRenderer) -> T): T {
        val fd = try {
            ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
        } catch (e: IOException) {
            throw ArchiveException(ArchiveProblem.DAMAGED, "Can't open the file")
        }
        val renderer = try {
            PdfRenderer(fd)
        } catch (e: SecurityException) {
            fd.close()
            throw ArchiveException(ArchiveProblem.PROTECTED, "The PDF is password-protected")
        } catch (e: IOException) {
            fd.close()
            throw ArchiveException(ArchiveProblem.DAMAGED, "Not a PDF Android can read: ${e.message}")
        }
        return try {
            block(renderer)
        } finally {
            renderer.close() // also closes fd
        }
    }

    /** The headers pass: how many pages. */
    internal fun count(path: String, maxPages: Int): Int = open(path) { r ->
        val n = r.pageCount
        if (n <= 0) throw ArchiveException(ArchiveProblem.DAMAGED, "No pages")
        if (n > maxPages) throw ArchiveException(ArchiveProblem.TOO_BIG, "$n pages")
        n
    }

    /**
     * Draws every page once at thumbnail size into [outDir] ([thumbName]), and page 1 as the cover; [onPage] is told
     * (pages done) after each. A page that can't be drawn → [ArchiveProblem.DAMAGED] (nothing is added).
     */
    internal fun render(path: String, outDir: File, maxPages: Int, onPage: (Int) -> Unit): PdfListing = open(path) { r ->
        val n = r.pageCount
        if (n <= 0) throw ArchiveException(ArchiveProblem.DAMAGED, "No pages")
        if (n > maxPages) throw ArchiveException(ArchiveProblem.TOO_BIG, "$n pages")
        outDir.mkdirs()
        val widths = FloatArray(n)
        val heights = FloatArray(n)
        for (i in 0 until n) {
            try {
                r.openPage(i).use { page ->
                    val w = page.width.toFloat()
                    val h = page.height.toFloat()
                    if (!(w > 0f && h > 0f)) throw ArchiveException(ArchiveProblem.DAMAGED, "Page ${i + 1} has no size")
                    widths[i] = w
                    heights[i] = h
                    draw(page, THUMB_WIDTH, File(outDir, thumbName(i)))
                    if (i == 0) draw(page, COVER_WIDTH, File(outDir, COVER_NAME))
                }
            } catch (e: ArchiveException) {
                throw e
            } catch (e: Exception) {
                throw ArchiveException(ArchiveProblem.DAMAGED, "Page ${i + 1} can't be drawn: $e")
            }
            onPage(i + 1)
        }
        PdfListing(widths, heights)
    }

    /** One page [width] px wide (its height from its shape, at most 4 × the width), on white, saved as a JPEG. */
    private fun draw(page: PdfRenderer.Page, width: Int, out: File) {
        val h = (width * page.height.toFloat() / page.width).toInt().coerceIn(1, width * 4)
        val bitmap = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.WHITE) // PDF pages are drawn on transparent
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            out.outputStream().use { if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it)) throw IOException("Couldn't save") }
        } finally {
            bitmap.recycle()
        }
    }
}
