package com.trnzdeus.reed.epub

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Chapter list and progress maths, with tiny made-up books. */
class NavigationTest {

    private val folder: File = Files.createTempDirectory("nav-test").toFile()

    @AfterTest
    fun cleanUp() {
        folder.deleteRecursively()
    }

    private fun page(body: String) =
        """<html xmlns="http://www.w3.org/1999/xhtml"><head><title>x</title></head><body>$body</body></html>"""

    /** Spine: cover(0), part(1), one(2), two(3). The nav nests the chapters inside a part and links to an #anchor. */
    private fun book(nav: String?) = TestEpubBuilder()
        .container("OEBPS/content.opf")
        .file(
            "OEBPS/content.opf",
            """
            <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>T</dc:title></metadata>
              <manifest>
                ${if (nav != null) """<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>""" else ""}
                <item id="cover" href="cover.xhtml" media-type="application/xhtml+xml"/>
                <item id="part" href="part.xhtml" media-type="application/xhtml+xml"/>
                <item id="one" href="one.xhtml" media-type="application/xhtml+xml"/>
                <item id="two" href="two.xhtml" media-type="application/xhtml+xml"/>
              </manifest>
              <spine><itemref idref="cover"/><itemref idref="part"/><itemref idref="one"/><itemref idref="two"/></spine>
            </package>
            """.trimIndent(),
        )
        .apply { if (nav != null) file("OEBPS/nav.xhtml", page(nav)) }
        .file("OEBPS/cover.xhtml", page("""<img src="c.png"/>"""))
        .file("OEBPS/part.xhtml", page("<h1>Part One</h1>"))
        .file("OEBPS/one.xhtml", page("<h2>The Road</h2><p>It was long. It was dusty.</p>"))
        .file("OEBPS/two.xhtml", page("<p>No heading here. Just text.</p>"))
        .writeTo(folder)

    private val nestedNav = """<nav xmlns:epub="http://www.idpf.org/2007/ops" epub:type="toc"><ol>
        <li><a href="part.xhtml">Part One</a><ol>
            <li><a href="one.xhtml">1. The Road</a></li>
            <li><a href="one.xhtml#later">A Later Bit</a></li>
            <li><a href="two.xhtml">2. The Town</a></li></ol></li>
        <li><a href="missing.xhtml">Not In The Spine</a></li></ol></nav>"""

    @Test
    fun `table of contents keeps order and nesting, and points at spine positions`() {
        val toc = EpubFile.open(book(nestedNav)).use { it.tableOfContents() }
        assertEquals(
            listOf(
                TocEntry("Part One", 1, 0),
                TocEntry("1. The Road", 2, 1),
                TocEntry("A Later Bit", 2, 1), // a link to a place inside a chapter opens that chapter
                TocEntry("2. The Town", 3, 1),
            ),
            toc, // "Not In The Spine" is dropped
        )
    }

    @Test
    fun `without a table of contents the spine is used`() {
        val epub = book(nav = null)
        val toc = EpubFile.open(epub).use { it.tableOfContents() }
        assertEquals(emptyList(), toc)
        val chapters = EpubFile.open(epub).use { it.chapters().toList() }
        assertEquals(
            listOf(TocEntry("Part One", 1), TocEntry("The Road", 2), TocEntry("Section 3", 3)), // cover has no text: skipped
            TableOfContents.fromSpine(chapters),
        )
    }

    @Test
    fun `current entry is the last one at or before the chapter`() {
        val toc = listOf(TocEntry("Part One", 1), TocEntry("The Road", 2), TocEntry("The Town", 3))
        assertNull(TableOfContents.current(toc, 0))
        assertEquals("The Road", TableOfContents.current(toc, 2)?.title)
        assertEquals("The Town", TableOfContents.current(toc, 7)?.title)
    }

    @Test
    fun `progress counts sentences`() {
        val counts = listOf(0, 10, 30, 60) // 100 sentences; chapter 0 (a cover) has none
        assertEquals(0f, BookProgress.fraction(counts, SentenceId(0, 0)))
        assertEquals(0f, BookProgress.fraction(counts, SentenceId(1, 0)))
        assertEquals(0.25f, BookProgress.fraction(counts, SentenceId(2, 15)))
        assertEquals(0.99f, BookProgress.fraction(counts, SentenceId(3, 59)))
        assertEquals(0f, BookProgress.fraction(emptyList(), SentenceId(0, 0)))
    }
}
