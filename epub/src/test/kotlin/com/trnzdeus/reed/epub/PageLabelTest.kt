package com.trnzdeus.reed.epub

import org.jsoup.Jsoup
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Guessing names for pages the table of contents doesn't list. */
class PageLabelTest {

    private fun body(html: String) = Jsoup.parse(html).body()

    @Test
    fun `the book's guide or landmarks name a page`() {
        assertEquals("Dedication", PageLabel.fromLandmark("dedication" to "Dedication"))
        assertEquals("Acknowledgments", PageLabel.fromLandmark("acknowledgements" to "Acknowledgements"))
        assertEquals("Map of Roshar", PageLabel.fromLandmark("other.map" to "Map of Roshar"))
        assertNull(PageLabel.fromLandmark("text" to "Text"))
    }

    @Test
    fun `the page's own epub type`() {
        assertEquals("Dedication", PageLabel.fromEpubType(body("""<body epub:type="dedication"><p>For Emily.</p></body>""")))
        assertEquals("Copyright", PageLabel.fromEpubType(body("""<body><section epub:type="frontmatter copyright-page"><p>©</p></section></body>""")))
        assertNull(PageLabel.fromEpubType(body("""<body epub:type="bodymatter"><p>Text</p></body>""")))
    }

    @Test
    fun `a short first heading names the page`() {
        val h = Block.Heading(1, "Epigraph", emptyList(), emptyList())
        val p = Block.Paragraph("The heading must come first.", emptyList(), emptyList())
        assertEquals("Epigraph", PageLabel.fromHeading(listOf(h, p)))
        assertNull(PageLabel.fromHeading(listOf(p, h)))
    }

    @Test
    fun `file names and publishers' short codes`() {
        assertEquals("Dedication", PageLabel.fromFileName("OEBPS/xhtml/dedication.xhtml"))
        assertEquals("Dedication", PageLabel.fromFileName("OEBPS/Text/Sand_9781250_ded_r1.xhtml"))
        assertEquals("Also By", PageLabel.fromFileName("OEBPS/Text/Sand_9781250_adc_r1.xhtml"))
        assertNull(PageLabel.fromFileName("OEBPS/Text/chapter007.xhtml"))
    }

    private val folder: File = Files.createTempDirectory("pagelabel-test").toFile()

    @AfterTest
    fun cleanUp() {
        folder.deleteRecursively()
    }

    @Test
    fun `a dedication page missing from the contents still gets its name`() {
        fun page(body: String) = """<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"
            xmlns:epub="http://www.idpf.org/2007/ops"><head><title>x</title></head>$body</html>"""
        val book = TestEpubBuilder()
            .container("OEBPS/content.opf")
            .file(
                "OEBPS/content.opf",
                """
                <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">x</dc:identifier><dc:title>T</dc:title></metadata>
                  <manifest>
                    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                    <item id="ded" href="text/book_ded.xhtml" media-type="application/xhtml+xml"/>
                    <item id="c1" href="text/c1.xhtml" media-type="application/xhtml+xml"/>
                    <item id="p3" href="text/part0003.html" media-type="application/xhtml+xml"/>
                  </manifest>
                  <spine><itemref idref="ded"/><itemref idref="c1"/><itemref idref="p3"/></spine>
                  <guide><reference type="dedication" href="text/part0003.html#x" title="Dedication"/></guide>
                </package>
                """.trimIndent(),
            )
            .file("OEBPS/nav.xhtml", page("""<body><nav epub:type="toc"><ol><li><a href="text/c1.xhtml">1</a></li></ol></nav></body>"""))
            .file("OEBPS/text/book_ded.xhtml", page("<body><p>For my family.</p></body>"))
            .file("OEBPS/text/c1.xhtml", page("<body><h1>1</h1><p>It began.</p></body>"))
            .file("OEBPS/text/part0003.html", page("<body><p>To everyone.</p></body>"))
        val chapters = EpubFile.open(book.writeTo(folder)).use { it.chapters().toList() }
        assertEquals(listOf(null, "1", null), chapters.map { it.title })
        assertEquals("Dedication", chapters[0].label) // from the file name
        assertEquals("Dedication", chapters[2].label) // from the book's guide, like Dawnshard (file names say nothing)
    }
}
