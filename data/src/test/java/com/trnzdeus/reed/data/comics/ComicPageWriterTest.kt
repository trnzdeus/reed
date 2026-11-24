package com.trnzdeus.reed.data.comics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Step 48: reading a CBZ (and a set of pictures) into Reed's page folder. */
class ComicPageWriterTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun cbz(entries: List<Pair<String, ByteArray>>): File = tmp.newFile("test.cbz").also { f ->
        ZipOutputStream(f.outputStream()).use { zip -> entries.forEach { (n, b) -> zip.putNextEntry(ZipEntry(n)); zip.write(b); zip.closeEntry() } }
    }

    @Test
    fun aCbzBecomesNumberedPagesInNaturalOrderWithTheJunkLeftOut() {
        val file = cbz(
            listOf(
                "Story/page10.png" to TestPictures.png(800, 1200),
                "Story/page2.jpg" to TestPictures.jpeg(800, 1200),
                "Story/page1.png" to TestPictures.png(4000, 6000),
                "Story/spread.webp" to TestPictures.webpExtended(2400, 1200),
                "__MACOSX/Story/._page1.png" to ByteArray(10),
                "Story/.DS_Store" to ByteArray(10),
                "Thumbs.db" to ByteArray(10),
                "notes.txt" to "hello".toByteArray(),
                "ComicInfo.xml" to "<ComicInfo/>".toByteArray(),
                "Story/fake.jpg" to "not really a picture".toByteArray(),
            ),
        )
        val dir = tmp.newFolder("book")
        val done = mutableListOf<Int>()
        val result = ComicPageWriter.writeCbz(file, dir) { n, _ -> done += n }
        assertEquals(listOf("0001.png", "0002.jpg", "0003.png", "0004.webp"), result.pages.map { it.file.name })
        assertEquals(listOf(4000 to 6000, 800 to 1200, 800 to 1200, 2400 to 1200), result.pages.map { it.width to it.height })
        assertEquals(1, result.skipped) // fake.jpg: named like a picture, isn't one
        assertTrue(File(dir, "ComicInfo.xml").exists())
        assertEquals(setOf("0001.png", "0002.jpg", "0003.png", "0004.webp"), File(dir, "pages").list()!!.toSet())
        assertEquals(listOf(1, 2, 3, 4, 5), done)
    }

    @Test
    fun namesInsideTheArchiveCantWriteOutsideTheFolder() {
        // "../" parts are skipped as hidden; an absolute name is just a name: either way nothing lands outside the folder
        val file = cbz(listOf("../../escape.png" to TestPictures.png(10, 10), "/escape2.png" to TestPictures.png(10, 10)))
        val dir = tmp.newFolder("book")
        val result = ComicPageWriter.writeCbz(file, dir)
        assertEquals(File(dir, "pages/0001.png").canonicalPath, result.pages.single().file.canonicalPath)
        assertFalse(File(tmp.root.parentFile, "escape.png").exists())
        assertFalse(File("/escape2.png").exists())
    }

    @Test(expected = NoPagesException::class)
    fun aCbzWithNoPicturesIsRefused() {
        ComicPageWriter.writeCbz(cbz(listOf("readme.txt" to "x".toByteArray())), tmp.newFolder("book"))
    }

    @Test
    fun picturesTooBigAreSkipped() {
        val huge = TestPictures.png(20_000, 20_000) // 400 megapixels
        val result = ComicPageWriter.write(
            listOf(PageSource("a.png") { huge.inputStream() }, PageSource("b.png") { TestPictures.png(10, 10).inputStream() }),
            tmp.newFolder("pages"),
        )
        assertEquals(1, result.pages.size)
        assertEquals(1, result.skipped)
    }

    @Test
    fun theFingerprintFollowsThePagesAndTheirOrder() {
        val a = TestPictures.png(10, 10, padding = 1)
        val b = TestPictures.png(10, 10, padding = 2)
        fun print(vararg p: Pair<String, ByteArray>) =
            ComicPageWriter.write(p.map { (n, bytes) -> PageSource(n) { bytes.inputStream() } }, tmp.newFolder()).sha256
        assertEquals(print("1.png" to a, "2.png" to b), print("p1.png" to a, "p2.png" to b)) // names don't matter
        assertNotEquals(print("1.png" to a, "2.png" to b), print("1.png" to b, "2.png" to a)) // order does
    }

    @Test
    fun eachPageKnowsItsPlaceAmongThePicturesBeforeSkipping() {
        // ComicInfo.xml's Image="n" counts every picture; a broken one in between must not shift the later ones
        val file = cbz(
            listOf(
                "p1.png" to TestPictures.png(100, 150),
                "p2.jpg" to "broken".toByteArray(),
                "p3.png" to TestPictures.png(100, 150),
            ),
        )
        val result = ComicPageWriter.writeCbz(file, tmp.newFolder("book"))
        assertEquals(listOf(0, 2), result.pages.map { it.sourceIndex })
    }

    @Test
    fun unpackedPagesAreMovedIntoReadingOrderWithTheSameFingerprintAsACbz() {
        // Step 49: the helper unpacks pictures in the archive's order as "00012.part"; adopt() orders and moves them
        val pictures = listOf(
            "b/p1.png" to TestPictures.png(80, 120),
            "a/p10.jpg" to TestPictures.jpeg(80, 120),
            "a/p2.png" to TestPictures.png(80, 120, padding = 7),
            "a/p1.png" to TestPictures.png(80, 120, padding = 9),
            "a/fake.png" to "no picture".toByteArray(),
        )
        val raw = tmp.newFolder("raw")
        val files = pictures.mapIndexed { i, (name, bytes) -> name to raw.resolve("%05d.part".format(i)).also { it.writeBytes(bytes) } }
        val pagesDir = tmp.newFolder("adopted")
        val adopted = ComicPageWriter.adopt(files, pagesDir)
        assertEquals(listOf("0001.png", "0002.png", "0003.jpg", "0004.png"), adopted.pages.map { it.file.name })
        assertEquals(1, adopted.skipped) // the fake one
        assertEquals(listOf(1, 2, 3, 4), adopted.pages.map { it.sourceIndex }) // a/fake.png comes first in order (skipped)
        assertTrue(raw.listFiles()!!.isEmpty()) // moved, not copied; the rest deleted
        val copied = ComicPageWriter.write(pictures.map { (n, b) -> PageSource(n) { b.inputStream() } }, tmp.newFolder("copied"))
        assertEquals(copied.sha256, adopted.sha256)
    }
}
