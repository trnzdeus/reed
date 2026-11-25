package com.trnzdeus.reed.comic

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.ComicPage
import com.trnzdeus.reed.data.comics.PdfUnits
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Step 50, on the emulator: [PdfPages] drawing a real PDF with Android's PdfRenderer: a whole page on white at the size
 * asked, and a zoomed part drawn at full detail exactly where [PdfUnits] says (a thin line lands on its pixel).
 */
@RunWith(AndroidJUnit4::class)
class PdfPagesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var file: File
    private lateinit var pages: PdfPages
    /** This one-page PDF's scale: 16,384 units on its long side (738 pt) */
    private val k = PdfUnits.scale(floatArrayOf(477f), floatArrayOf(738f))!!
    private fun u(pt: Int) = (pt * k).toInt()

    @Before
    fun setUp() {
        // a US comic page (477 × 738 pt) with one thin black line at x = 100 pt, from y = 300 to 500 pt; nothing else
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(477, 738, 1).create())
        page.canvas.drawLine(100f, 300f, 100f, 500f, Paint().apply { color = Color.BLACK; strokeWidth = 1f })
        doc.finishPage(page)
        file = File(context.cacheDir, "pdf-pages-test.pdf").also { f -> f.outputStream().use { doc.writeTo(it) } }
        doc.close()
        val (w, h) = PdfUnits.size(477f, 738f, k)
        pages = PdfPages(file, listOf(ComicPage(File("unused"), w, h)))
    }

    @After
    fun tearDown() {
        pages.close()
        file.delete()
    }

    private fun dark(b: Bitmap, x: Int, y: Int) = Color.red(b.getPixel(x, y)) < 128
    private fun white(b: Bitmap, x: Int, y: Int) = b.getPixel(x, y).let { Color.alpha(it) == 255 && Color.red(it) > 245 }

    @Test
    fun aWholePageIsDrawnOnWhiteAtTheSizeAsked() = runBlocking {
        val started = System.nanoTime()
        val b = pages.page(0, 1080, 1671)
        val ms = (System.nanoTime() - started) / 1_000_000
        assertNotNull(b)
        b!!
        assertEquals(1080, b.width)
        assertEquals(1671, b.height)
        assertTrue("a corner is opaque white", white(b, 3, 3))
        // the line at 100 pt → 100 × 1080 / 477 = 226 px, at y 400 pt → 906 px
        val x = (100f * 1080 / 477).toInt()
        val y = (400f * 1671 / 738).toInt()
        assertTrue((x - 2..x + 2).any { dark(b, it, y) })
        assertTrue(white(b, x + 40, y))
        android.util.Log.i("PdfPagesTest", "whole page 1080×1671 in $ms ms (first page: includes opening the PDF)")
        Unit
    }

    @Test
    fun aZoomedPartIsDrawnAtFullDetailExactlyWhereTheMathsSays() = runBlocking {
        // the part from x 80..130 pt, y 350..450 pt, shown 600 × 1200 px (12 px a point): the line (100 pt) is 240 px in
        val piece = PageZoom.Piece(PageZoom.PieceRect(u(80), u(350), u(130), u(450)), 1, PageFit.Box(0f, 0f, 600f, 1200f))
        pages.page(0, 540, 835) // open the PDF first, so the time below is only the part
        val started = System.nanoTime()
        val b = pages.piece(0, piece, zoom = 1f)
        val ms = (System.nanoTime() - started) / 1_000_000
        assertNotNull(b)
        b!!
        assertEquals(600f, b.width.toFloat(), 1f)
        assertEquals(1200f, b.height.toFloat(), 1f)
        // the 1 pt line is 12 px wide here: dark around x = 240, white well beside it
        assertTrue(dark(b, 240, 600))
        assertTrue(dark(b, 235, 600) || dark(b, 245, 600))
        assertTrue(white(b, 200, 600))
        assertTrue(white(b, 280, 600))
        // shown half as big (zoom 0.5): 300 × 600 and the line at 120
        val half = pages.piece(0, piece, zoom = 0.5f)!!
        assertEquals(300f, half.width.toFloat(), 1f)
        assertTrue(dark(half, 120, 300))
        android.util.Log.i("PdfPagesTest", "zoomed part 600×1200 in $ms ms")
        Unit
    }
}
