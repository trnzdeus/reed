package com.trnzdeus.reed.data.comics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Step 48: a comic's pages, in natural order, with the junk skipped. */
class ComicPagesTest {

    @Test
    fun numbersInNamesCountAsNumbers() {
        val names = listOf("page10.jpg", "page2.jpg", "page1.jpg", "Page11.png", "page02b.jpg", "page3.webp")
        assertEquals(listOf("page1.jpg", "page2.jpg", "page02b.jpg", "page3.webp", "page10.jpg", "Page11.png"), ComicPages.order(names))
    }

    @Test
    fun foldersComeInOrderOneLevelAtATime() {
        val names = listOf("Chapter 10/p1.jpg", "Chapter 2/p10.jpg", "Chapter 2/p9.jpg", "Chapter 1/p2.jpg", "cover.jpg", "Chapter 1/p1.jpg")
        assertEquals(
            listOf("Chapter 1/p1.jpg", "Chapter 1/p2.jpg", "Chapter 2/p9.jpg", "Chapter 2/p10.jpg", "Chapter 10/p1.jpg", "cover.jpg"),
            ComicPages.order(names),
        )
    }

    @Test
    fun junkIsSkipped() {
        val junk = listOf(
            "__MACOSX/page1.jpg", "__MACOSX/._page1.jpg", "._page1.jpg", ".DS_Store", "pages/.DS_Store", "Thumbs.db",
            "desktop.ini", "notes.txt", "ComicInfo.xml", "folder/", ".hidden/page1.jpg", "page1.gif",
        )
        junk.forEach { assertTrue(it, ComicPages.isJunk(it)) }
        listOf("page1.jpg", "a/b/PAGE2.JPEG", "x.png", "y.webp").forEach { assertFalse(it, ComicPages.isJunk(it)) }
        assertEquals(listOf("page1.jpg"), ComicPages.order(junk + "page1.jpg"))
    }

    /** Fix step (timing session, 25 Nov): `tar -cf x.cbt .` stores "./a/p1.png"; Windows tools "a\\p1.png"; some "a//p1.png". */
    @Test
    fun namesAreTidiedBeforeAnyCheck() {
        val odd = listOf("./", "./ComicInfo.xml", "./notes.txt", "./.hidden.png", "./__MACOSX/a/._p1.png", "./a/Thumbs.db",
            "./a/p10.png", "./a//p2.png", ".\\b\\p1.png", "./a/p1.png")
        assertEquals(listOf("./a/p1.png", "./a//p2.png", "./a/p10.png", ".\\b\\p1.png"), ComicPages.order(odd))
        // the same layout without the odd parts gives the same order
        assertEquals(listOf("a/p1.png", "a/p2.png", "a/p10.png", "b/p1.png"), ComicPages.order(listOf("b/p1.png", "a/p10.png", "a/p2.png", "a/p1.png")))
        assertTrue(ComicPages.isJunk("./.hidden/page1.jpg"))
        assertTrue(ComicPages.isJunk("./"))
        assertFalse(ComicPages.isJunk("./page1.jpg"))
    }

    @Test
    fun onlyJunkGivesNoPages() {
        assertEquals(emptyList<String>(), ComicPages.order(listOf("./", "./Thumbs.db", "./notes.txt", "./.hidden.png", "./__MACOSX/._p1.png")))
    }

    @Test
    fun theFormatComesFromTheFirstBytesThenTheName() {
        val zip = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0, 0)
        assertEquals(ComicFormat.CBZ, ComicFormat.of("my comic.cbz", zip))
        assertEquals(ComicFormat.CBZ, ComicFormat.of("download.bin", zip)) // a .cbz a file manager renamed
        assertEquals(ComicFormat.CBR, ComicFormat.of("x.cbz", "Rar!\u001a\u0007\u0000".toByteArray()))
        assertEquals(ComicFormat.PDF, ComicFormat.of("x", "%PDF-1.7".toByteArray()))
        assertEquals(ComicFormat.CB7, ComicFormat.of("x.cb7", byteArrayOf(0x37, 0x7A, 0xBC.toByte(), 0xAF.toByte(), 0x27, 0x1C)))
        assertEquals(ComicFormat.CBT, ComicFormat.of("x.cbt", ByteArray(10)))
        assertEquals(ComicFormat.PICTURE, ComicFormat.of("p.jpg", TestPictures.png(10, 20)))
        assertEquals(ComicFormat.UNKNOWN, ComicFormat.of("x.txt", "hello".toByteArray()))
        assertTrue(ComicFormat.CBR.supported) // Step 49
        assertTrue(ComicFormat.CBZ.supported)
    }

    @Test
    fun titlesComeFromTheNames() {
        assertEquals("Harbour Lights 01", ComicTitle.fromName("Harbour_Lights-01.cbz"))
        assertEquals("Reed Test Comic", ComicTitle.fromName("Reed Test Comic"))
        assertEquals("Harbour", ComicTitle.fromPictures(listOf("harbour-01.jpg", "harbour-02.jpg", "harbour-10.jpg")))
        assertEquals("Comic", ComicTitle.fromPictures(listOf("page1.jpg", "page2.jpg")))
        assertEquals("Comic", ComicTitle.fromPictures(listOf("a.jpg", "b.jpg")))
    }

    @Test
    fun picturesSizesComeFromTheirHeaders() {
        assertEquals(ImageSize(4000, 6000, "png"), ImageSize.of(TestPictures.png(4000, 6000)))
        assertEquals(ImageSize(1200, 1800, "jpeg"), ImageSize.of(TestPictures.jpeg(1200, 1800)))
        assertEquals(ImageSize(640, 480, "webp"), ImageSize.of(TestPictures.webpLossless(640, 480)))
        assertEquals(ImageSize(3000, 2000, "webp"), ImageSize.of(TestPictures.webpExtended(3000, 2000)))
        assertNull(ImageSize.of("not a picture".toByteArray()))
        assertNull(ImageSize.of(TestPictures.png(10, 10).copyOf(12))) // cut short
    }
}
