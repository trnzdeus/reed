package com.trnzdeus.reed.data.comics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Step 50: PDF comics: telling a PDF by its bytes, page sizes in units, and how a page or a zoomed part is drawn. */
class PdfUnitsTest {

    @Test
    fun aPdfIsKnownByItsFirstBytes() {
        assertEquals(ComicFormat.PDF, ComicFormat.of("scan.bin", "%PDF-1.4\n%âãÏÓ".toByteArray()))
        assertEquals(ComicFormat.PDF, ComicFormat.of("Harbour.pdf", "%PDF-2.0".toByteArray()))
        // the bytes win: a zip called .pdf is a CBZ, a PDF called .cbz is a PDF
        assertEquals(ComicFormat.CBZ, ComicFormat.of("x.pdf", byteArrayOf(0x50, 0x4B, 0x03, 0x04)))
        assertEquals(ComicFormat.PDF, ComicFormat.of("x.cbz", "%PDF-1.7".toByteArray()))
        // "%PDF" without the dash isn't a PDF header: the name decides who tries (and the engine then says if it isn't)
        assertEquals(ComicFormat.UNKNOWN, ComicFormat.of("x.txt", "%PDFX".toByteArray()))
    }

    @Test
    fun pageSizesKeepTheirShapeAndRealProportions() {
        // a US comic page (6.625 × 10.25 in) and a landscape spread twice as wide, in one PDF: the spread (the biggest
        // page) is 16,384 units wide, the single page half that
        val k = PdfUnits.scale(floatArrayOf(477f, 954f), floatArrayOf(738f, 738f))!!
        assertEquals(16_384f / 954f, k, 1e-4f)
        assertEquals(16_384 to 12_674, PdfUnits.size(954f, 738f, k))
        assertEquals(8_192 to 12_674, PdfUnits.size(477f, 738f, k))
        // a tiny scan (2 × 3 in, like the Internet Archive's Hand of Fate) still gets room for 4× on any screen
        val small = PdfUnits.scale(floatArrayOf(144f), floatArrayOf(217f))!!
        assertEquals(16_384, PdfUnits.size(144f, 217f, small).second)
        // broken sizes
        assertNull(PdfUnits.scale(floatArrayOf(0f), floatArrayOf(738f)))
        assertNull(PdfUnits.scale(floatArrayOf(Float.NaN), floatArrayOf(738f)))
        assertNull(PdfUnits.scale(floatArrayOf(477f), floatArrayOf(20_000f)))
        assertNull(PdfUnits.scale(FloatArray(0), FloatArray(0)))
    }

    @Test
    fun aZoomedPartIsDrawnSoItsCornersLandOnTheBitmapsCorners() {
        // the part from unit (1200, 2400) to (3600, 6000) of a page, at 1/2 size → a 1200 × 1800 bitmap
        val t = PdfUnits.piece(1200, 2400, 0.5f, unitsPerPoint = 12f)
        // page point (100, 200) = unit (1200, 2400): the bitmap's top-left corner
        assertEquals(0f, t.x(100f), 1e-3f)
        assertEquals(0f, t.y(200f), 1e-3f)
        // page point (300, 500) = unit (3600, 6000): the bitmap's bottom-right corner
        assertEquals(1200f, t.x(300f), 1e-3f)
        assertEquals(1800f, t.y(500f), 1e-3f)
        // a pixel a unit: as many bitmap pixels a point as units a point
        assertEquals(22.2f, PdfUnits.piece(0, 0, 1f, unitsPerPoint = 22.2f).scale, 0f)
    }

    @Test
    fun aWholePageFillsItsBitmap() {
        val t = PdfUnits.whole(477f, 738f, 1080, 1671)
        assertEquals(0f, t.x(0f), 0f)
        assertEquals(1080f, t.x(477f), 1e-2f)
        assertEquals(1671f, t.y(738f), 1e-2f)
    }
}
