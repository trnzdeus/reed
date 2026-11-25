package com.trnzdeus.reed.comic

import com.trnzdeus.reed.data.ComicFit
import com.trnzdeus.reed.data.comics.PdfUnits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Step 50: a PDF comic's pages go through the same fit and zoom maths as pictures, with their size in [PdfUnits]. Checked
 * here: mixed page sizes (a landscape spread among single pages), the screen-size drawing, and that a zoomed part is
 * drawn at about one pixel per screen pixel at any zoom (sharp, never a huge bitmap).
 */
class PdfPagesMathTest {
    // a Pixel 8's page area (px)
    private val areaW = 1080f
    private val areaH = 2200f
    private val k = PdfUnits.scale(floatArrayOf(477f, 954f), floatArrayOf(738f, 738f))!!
    private val single = PdfUnits.size(477f, 738f, k)
    private val spread = PdfUnits.size(954f, 738f, k)

    @Test
    fun aSpreadFitsLikeAWidePicture() {
        val s = PageFit.of(ComicFit.SCREEN, spread.first, spread.second, areaW, areaH)
        assertEquals(areaW, s.width, 0.5f) // width-limited, centred up and down
        assertEquals(areaW * 738f / 954f, s.height, 0.5f)
        val p = PageFit.of(ComicFit.SCREEN, single.first, single.second, areaW, areaH)
        assertEquals(areaW, p.width, 0.5f)
        // Height on the spread: the full height, twice as wide as the screen-wide single page (pans sideways)
        val h = PageFit.of(ComicFit.HEIGHT, spread.first, spread.second, areaW, areaH)
        assertEquals(areaH, h.height, 0.5f)
        assertEquals(areaH * 954f / 738f, h.width, 0.5f)
        // Width on a single page: the full width, taller than the area → pans up and down
        val w = PageFit.of(ComicFit.WIDTH, single.first, single.second, areaW, areaH)
        assertEquals(areaW, w.width, 0.5f)
    }

    @Test
    fun theScreenSizeDrawingIsTheFittedSizeNeverThePagesHugeUnits() {
        val box = PageFit.of(ComicFit.SCREEN, single.first, single.second, areaW, areaH)
        val (w, h) = PageFit.decodeSize(single.first, single.second, box, 2f * areaW * areaH)
        assertEquals(1080, w)
        assertEquals(1670f, h.toFloat(), 1f)
        // Height on the spread: capped at twice the screen's area (the sharp piece takes over beyond)
        val hb = PageFit.of(ComicFit.HEIGHT, spread.first, spread.second, areaW, areaH)
        val (sw, sh) = PageFit.decodeSize(spread.first, spread.second, hb, 2f * areaW * areaH)
        assertTrue(sw.toFloat() * sh <= 2f * areaW * areaH + 4000)
    }

    @Test
    fun zoomedPartsAreDrawnAtAboutScreenResolutionAtAnyZoom() {
        val box = PageFit.of(ComicFit.SCREEN, single.first, single.second, areaW, areaH)
        val decodedW = 1080
        // not zoomed: the screen-size drawing is already sharp
        assertNull(PageZoom.sharpPiece(PageZoom.View(1f), box, single.first, single.second, decodedW, areaW, areaH))
        for (zoom in listOf(1.5f, 2.2f, 3f, 4f)) {
            val piece = assertNotNullPiece(PageZoom.sharpPiece(PageZoom.View(zoom), box, single.first, single.second, decodedW, areaW, areaH))
            val outW = (piece.rect.right - piece.rect.left) / piece.sample
            val shownW = piece.at.width * zoom // the part's width on screen
            // between 1 and 2 bitmap pixels for every screen pixel: sharp, and at most 4 × the screen's pixels in memory
            assertTrue("zoom $zoom: $outW px for $shownW on screen", outW >= shownW * 0.99f && outW <= shownW * 2.01f)
            // a PDF draws it at exactly its size on screen (PdfPages): fewer pixels than 1/sample, never fewer than shown
            val pxPerUnit = shownW / (piece.rect.right - piece.rect.left)
            val exactW = (piece.rect.right - piece.rect.left) * pxPerUnit
            assertEquals(shownW, exactW, 1f)
            assertTrue(exactW <= outW + 1)
            val e = PdfUnits.piece(piece.rect.left, piece.rect.top, pxPerUnit, k)
            assertEquals(0f, e.x(piece.rect.left / k), 0.01f)
            assertEquals(exactW, e.x(piece.rect.right / k), 1f)
        }
    }

    private fun assertNotNullPiece(p: PageZoom.Piece?): PageZoom.Piece { assertNotNull(p); return p!! }
}
