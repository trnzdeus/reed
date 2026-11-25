package com.trnzdeus.reed.comic

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Log
import com.trnzdeus.reed.data.ComicPage
import com.trnzdeus.reed.data.ReadableComic
import com.trnzdeus.reed.data.comics.PdfUnits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/**
 * Where a comic's page pictures come from (Step 50): [PicturePages] decodes picture files (Steps 48, 48b), [PdfPages]
 * draws a PDF's pages live. The reader asks for a page at the size it's shown ([page]) and, while zoomed, for the part
 * on screen at full detail ([piece], from [PageZoom.sharpPiece]); both run off the main thread.
 */
interface PageRenderer {
    /** Page [index] as a [w] × [h] bitmap; null if it can't be drawn ("This page can't be shown"). */
    suspend fun page(index: Int, w: Int, h: Int): Bitmap?

    /**
     * The part [piece] of page [index] (its rect in the page's own size), shown at [zoom]: a picture decodes it at
     * 1/sample; a PDF draws it at exactly its size on screen. Null if it can't be drawn.
     */
    suspend fun piece(index: Int, piece: PageZoom.Piece, zoom: Float): Bitmap?

    /** The reader closed: let go of open files. */
    fun close()

    companion object {
        fun of(comic: ReadableComic): PageRenderer = comic.pdf?.let { PdfPages(it, comic.pages) } ?: PicturePages(comic.pages)
    }
}

/** A comic made of pictures: decoded at screen size ([PageDecoder]), zoomed parts with [PageRegion]. */
class PicturePages(private val pages: List<ComicPage>) : PageRenderer {
    private val region = PageRegion()

    override suspend fun page(index: Int, w: Int, h: Int): Bitmap? = withContext(Dispatchers.IO) { PageDecoder.decode(pages[index].file, w, h) }

    override suspend fun piece(index: Int, piece: PageZoom.Piece, zoom: Float): Bitmap? = withContext(Dispatchers.IO) { region.decode(pages[index].file, piece) }

    override fun close() = region.close()
}

/**
 * A PDF comic (Step 50): its pages are drawing instructions, so Android's [PdfRenderer] draws each one live at exactly
 * the size needed, and a zoomed part is drawn again at the zoom's size (sharp at any zoom). PdfRenderer allows one open
 * page at a time and isn't thread-safe, so every drawing happens on this comic's own thread, one after another; a
 * request whose page was turned away is dropped before it starts (its coroutine is cancelled while it waits). Pages are
 * drawn on white (a PDF page is transparent). Every page drew once already at import, in the helper process.
 */
class PdfPages(private val file: File, private val pages: List<ComicPage>) : PageRenderer {
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "pdf-pages") }
    private val thread = executor.asCoroutineDispatcher()
    private var fd: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    @Volatile private var closed = false

    override suspend fun page(index: Int, w: Int, h: Int): Bitmap? = withContext(thread) {
        ensureActive()
        draw(index, w, h, "page") { pw, ph -> PdfUnits.whole(pw, ph, w, h) }
    }

    override suspend fun piece(index: Int, piece: PageZoom.Piece, zoom: Float): Bitmap? = withContext(thread) {
        ensureActive()
        val r = piece.rect
        val rectW = (r.right - r.left).coerceAtLeast(1)
        // exactly its size on screen (a picture can only shrink by powers of two; a PDF draws at any size): a third of
        // the memory of 1/sample, and still a pixel for every screen pixel
        val pxPerUnit = ((piece.at.width * zoom) / rectW).coerceAtLeast(1e-4f)
        val w = (rectW * pxPerUnit).toInt().coerceIn(1, MAX_SIDE)
        val h = ((r.bottom - r.top) * pxPerUnit).toInt().coerceIn(1, MAX_SIDE)
        // the PDF's own scale, read back from this page's size in units and in points
        draw(index, w, h, "sharp piece") { pw, _ -> PdfUnits.piece(r.left, r.top, pxPerUnit, pages[index].width / pw) }
    }

    /** On this comic's thread: page [index] into a white [w] × [h] bitmap, page points mapped by [transform]. */
    private fun draw(index: Int, w: Int, h: Int, what: String, transform: (Float, Float) -> PdfUnits.Transform): Bitmap? {
        if (closed || index !in pages.indices) return null
        val started = System.nanoTime()
        var bitmap: Bitmap? = null
        return try {
            val r = open() ?: return null
            r.openPage(index).use { page ->
                val t = transform(page.width.toFloat(), page.height.toFloat())
                val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bitmap = it }
                b.eraseColor(Color.WHITE)
                val m = Matrix().apply { setScale(t.scale, t.scaleY); postTranslate(t.dx, t.dy) }
                page.render(b, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            }
            Log.i(TAG, "Drew PDF $what ${index + 1} at $w×$h in ${(System.nanoTime() - started) / 1_000_000} ms")
            bitmap
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't draw PDF page ${index + 1}", e)
            bitmap?.recycle()
            null
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "Out of memory drawing PDF page ${index + 1}", e)
            bitmap?.recycle()
            null
        }
    }

    private fun open(): PdfRenderer? {
        renderer?.let { return it }
        val started = System.nanoTime()
        val d = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        return try {
            PdfRenderer(d).also {
                fd = d
                renderer = it
                Log.i(TAG, "Opened ${file.name} (${it.pageCount} pages) in ${(System.nanoTime() - started) / 1_000_000} ms")
            }
        } catch (e: Exception) {
            d.close()
            throw e
        }
    }

    /** Closes the PDF on its own thread, after anything still drawing; then the thread ends. */
    override fun close() {
        closed = true
        executor.execute {
            runCatching { renderer?.close() }
            runCatching { fd?.close() }
            renderer = null
            fd = null
        }
        executor.shutdown()
    }

    private companion object {
        const val TAG = "ComicPages"
        /** A sharp piece is about the screen's size; never a bitmap wider or taller than this. */
        const val MAX_SIDE = 4096
    }
}
