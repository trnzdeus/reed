package com.trnzdeus.reed.epub

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class EpubFileTest {

    private val folder: File = Files.createTempDirectory("epub-test").toFile()

    @AfterTest
    fun cleanUp() {
        folder.deleteRecursively()
    }

    private fun read(builder: TestEpubBuilder): EpubMetadata =
        EpubFile.open(builder.writeTo(folder)).use { it.metadata() }

    @Test
    fun `reads an EPUB 3 book with its OPF in a subfolder`() {
        val m = read(TestEpubBuilder.epub3())
        assertEquals("The Tiny Test Book", m.title)
        assertEquals(listOf("Ada Example"), m.authors)
        assertEquals("urn:uuid:11111111-2222-3333-4444-555555555555", m.identifier)
        assertEquals("OEBPS/images/cover.png", m.coverPath)
    }

    @Test
    fun `reads a Calibre-style EPUB 2 book and leaves out the editor`() {
        val m = read(TestEpubBuilder.epub2Calibre())
        assertEquals("Second Test: A Subtitle", m.title)
        assertEquals(listOf("Wren Writer"), m.authors) // extra spaces tidied, editor not counted
        assertEquals("aaaa-bbbb", m.identifier)         // the one named by unique-identifier, not the ISBN
        assertEquals("cover.jpeg", m.coverPath)
    }

    @Test
    fun `lists several authors in order`() {
        val m = read(
            TestEpubBuilder.epub2Calibre().file(
                "content.opf",
                """
                <package xmlns="http://www.idpf.org/2007/opf" version="2.0">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                    <dc:title>Joint Work</dc:title>
                    <dc:creator>First Author</dc:creator>
                    <dc:creator>Second Author</dc:creator>
                  </metadata>
                  <manifest/>
                </package>
                """.trimIndent(),
            ),
        )
        assertEquals(listOf("First Author", "Second Author"), m.authors) // no roles given → everyone counts
        assertNull(m.coverPath)
    }

    @Test
    fun `finds a cover whose link uses dot-dot and percent signs`() {
        val m = read(
            TestEpubBuilder()
                .container("OPS/book.opf")
                .file(
                    "OPS/book.opf",
                    """
                    <package xmlns="http://www.idpf.org/2007/opf" version="2.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:opf="http://www.idpf.org/2007/opf">
                        <dc:title>Paths</dc:title>
                        <meta name="cover" content="c"/>
                      </metadata>
                      <manifest><item id="c" href="../Images/My%20Cover.png" media-type="image/png"/></manifest>
                    </package>
                    """.trimIndent(),
                )
                .file("Images/My Cover.png", TestEpubBuilder.TINY_PNG),
        )
        assertEquals("Images/My Cover.png", m.coverPath)
    }

    @Test
    fun `finds the cover through the guide's cover page`() {
        val m = read(
            TestEpubBuilder()
                .container("content.opf")
                .file(
                    "content.opf",
                    """
                    <package xmlns="http://www.idpf.org/2007/opf" version="2.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>Guide</dc:title></metadata>
                      <manifest><item id="p" href="pages/front.xhtml" media-type="application/xhtml+xml"/></manifest>
                      <guide><reference type="cover" href="pages/front.xhtml" title="Cover"/></guide>
                    </package>
                    """.trimIndent(),
                )
                .file("pages/front.xhtml", """<html><body><img src="../art/front.png" alt="Cover"/></body></html>""")
                .file("art/front.png", TestEpubBuilder.TINY_PNG),
        )
        assertEquals("art/front.png", m.coverPath)
    }

    @Test
    fun `a book without cover or author still has its title`() {
        val m = read(TestEpubBuilder.epub3(author = "", withCover = false))
        assertEquals("The Tiny Test Book", m.title)
        assertEquals(emptyList(), m.authors)
        assertNull(m.coverPath)
    }

    @Test
    fun `copies the cover out byte for byte`() {
        val out = ByteArrayOutputStream()
        EpubFile.open(TestEpubBuilder.epub3().writeTo(folder)).use { epub ->
            epub.copyEntry(epub.metadata().coverPath!!, out)
        }
        assertContentEquals(TestEpubBuilder.TINY_PNG, out.toByteArray())
    }

    @Test
    fun `missing container file means not a valid EPUB`() {
        assertFailsWith<EpubException.Invalid> { read(TestEpubBuilder.epub3().remove("META-INF/container.xml")) }
    }

    @Test
    fun `a text file is not a valid EPUB`() {
        val fake = File(folder, "fake.epub").apply { writeText("just text") }
        assertFailsWith<EpubException.Invalid> { EpubFile.open(fake) }
    }

    @Test
    fun `DRM protected books are refused`() {
        assertFailsWith<EpubException.Protected> {
            read(TestEpubBuilder.epub3().file("META-INF/rights.xml", "<rights/>"))
        }
        val encrypted = """
            <encryption xmlns="urn:oasis:names:tc:opendocument:xmlns:container" xmlns:enc="http://www.w3.org/2001/04/xmlenc#">
              <enc:EncryptedData><enc:EncryptionMethod Algorithm="http://www.w3.org/2001/04/xmlenc#aes128-cbc"/></enc:EncryptedData>
            </encryption>
        """.trimIndent()
        assertFailsWith<EpubException.Protected> {
            read(TestEpubBuilder.epub3().file("META-INF/encryption.xml", encrypted))
        }
    }

    @Test
    fun `scrambled fonts alone are fine (not DRM)`() {
        val fontsOnly = """
            <encryption xmlns="urn:oasis:names:tc:opendocument:xmlns:container" xmlns:enc="http://www.w3.org/2001/04/xmlenc#">
              <enc:EncryptedData><enc:EncryptionMethod Algorithm="http://www.idpf.org/2008/embedding"/></enc:EncryptedData>
            </encryption>
        """.trimIndent()
        assertEquals("The Tiny Test Book", read(TestEpubBuilder.epub3().file("META-INF/encryption.xml", fontsOnly)).title)
    }

    @Test
    fun `resolves links inside the EPUB`() {
        assertEquals("Images/a b.jpg", resolve("OEBPS", "../Images/a%20b.jpg"))
        assertEquals("OEBPS/x/c+d.png", resolve("OEBPS", "./x/c+d.png"))
        assertEquals("cover.jpeg", resolve("", "cover.jpeg"))
    }
}
