package com.trnzdeus.reed.epub

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Reading chapters, paragraphs and sentence IDs from tiny made-up EPUBs. */
class BookTextTest {

    private val folder: File = Files.createTempDirectory("booktext-test").toFile()

    @AfterTest
    fun cleanUp() {
        folder.deleteRecursively()
    }

    private fun chapters(builder: TestEpubBuilder): List<Chapter> =
        EpubFile.open(builder.writeTo(folder)).use { it.chapters().toList() }

    private fun page(body: String) =
        """<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>x</title>
           <style>p { color: red }</style></head><body>$body</body></html>"""

    /** EPUB 3 with a nav page; the spine order (two, one, pic) differs from the manifest order on purpose. */
    private fun bookWithNav(chapterOne: String = "<h1>Chapter One</h1><p>It was quiet. The kettle sang.</p>") = TestEpubBuilder()
        .container("OEBPS/content.opf")
        .file(
            "OEBPS/content.opf",
            """
            <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">x</dc:identifier><dc:title>T</dc:title></metadata>
              <manifest>
                <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                <item id="one" href="text/one.xhtml" media-type="application/xhtml+xml"/>
                <item id="two" href="text/two.xhtml" media-type="application/xhtml+xml"/>
                <item id="pic" href="text/pic.xhtml" media-type="application/xhtml+xml"/>
              </manifest>
              <spine><itemref idref="two"/><itemref idref="one"/><itemref idref="pic"/></spine>
            </package>
            """.trimIndent(),
        )
        .file(
            "OEBPS/nav.xhtml",
            page("""<nav xmlns:epub="http://www.idpf.org/2007/ops" epub:type="toc"><ol>
                    <li><a href="text/two.xhtml">Prologue</a></li><li><a href="text/one.xhtml#start">The First Part</a></li></ol></nav>"""),
        )
        .file("OEBPS/text/one.xhtml", page(chapterOne))
        .file("OEBPS/text/two.xhtml", page("<p>Before it all began.</p>"))
        .file("OEBPS/text/pic.xhtml", page("""<div><img src="../images/map.png" alt="A map"/></div>"""))

    @Test
    fun `chapters follow the spine, with titles from the nav page`() {
        val result = chapters(bookWithNav())
        assertEquals(listOf(0, 1, 2), result.map { it.index })
        assertEquals(listOf("Prologue", "The First Part", null), result.map { it.title })
        assertEquals("Before it all began.", (result[0].blocks.single() as Block.Paragraph).text)
    }

    @Test
    fun `a picture-only page is a chapter with one picture and no sentences`() {
        val pic = chapters(bookWithNav())[2]
        assertEquals(2, pic.index)
        // the link "../images/map.png" from OEBPS/text/ points to OEBPS/images/map.png; the file isn't there, so no size
        assertEquals(listOf<Block>(Block.Image("OEBPS/images/map.png", "A map", null, null)), pic.blocks)
        assertEquals(0, pic.sentenceCount)
    }

    @Test
    fun `pictures appear in place, with their size and alt text, and do not change sentence numbers`() {
        val book = bookWithNav(
            """
            <p class="icon"><img src="../images/icon.png" alt=""/></p>
            <h2>Chapter Four</h2>
            <p>Before the map. <img src="../images/map.png" alt="  A   map of the coast "/>After the map.</p>
            """,
        ).file("OEBPS/images/icon.png", TestEpubBuilder.TINY_PNG)
        val blocks = chapters(book)[1].blocks
        assertEquals(Block.Image("OEBPS/images/icon.png", "", 1, 1), blocks[0])          // size read from the PNG header
        assertEquals("Chapter Four", (blocks[1] as Block.Heading).text)
        assertEquals("Before the map.", (blocks[2] as Block.Paragraph).text)
        assertEquals(Block.Image("OEBPS/images/map.png", "A map of the coast", null, null), blocks[3])
        assertEquals("After the map.", (blocks[4] as Block.Paragraph).text)
        // Sentences are still numbered 0, 1, 2: pictures take no number
        assertEquals(listOf(SentenceId(1, 0), SentenceId(1, 1), SentenceId(1, 2)), blocks.flatMap { it.sentencesOrEmpty }.map { it.id })
    }

    @Test
    fun `an SVG-wrapped cover picture is found`() {
        val book = bookWithNav(
            """<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink"><title>Cover art</title>
               <image xlink:href="../images/cover.png" width="600" height="900"/></svg>""",
        ).file("OEBPS/images/cover.png", TestEpubBuilder.TINY_PNG)
        assertEquals(listOf<Block>(Block.Image("OEBPS/images/cover.png", "Cover art", 1, 1)), chapters(book)[1].blocks)
    }

    @Test
    fun `headings and paragraphs get consecutive sentence IDs within a chapter`() {
        val one = chapters(bookWithNav())[1]
        val heading = one.blocks[0] as Block.Heading
        val paragraph = one.blocks[1] as Block.Paragraph
        assertEquals(1, heading.level)
        assertEquals("Chapter One", heading.text)
        assertEquals(listOf(SentenceId(1, 0)), heading.sentences.map { it.id })
        assertEquals(listOf(SentenceId(1, 1), SentenceId(1, 2)), paragraph.sentences.map { it.id })
        assertEquals("The kettle sang.", paragraph.text.substring(paragraph.sentences[1].start, paragraph.sentences[1].end))
        assertEquals(3, one.sentenceCount)
    }

    @Test
    fun `reading the same book twice gives identical IDs`() {
        val file = bookWithNav().writeTo(folder, "same.epub")
        val first = EpubFile.open(file).use { epub -> epub.chapters().flatMap { c -> c.blocks.flatMap { it.sentencesOrEmpty } }.toList() }
        val second = EpubFile.open(file).use { epub -> epub.chapters().flatMap { c -> c.blocks.flatMap { it.sentencesOrEmpty } }.toList() }
        assertEquals(first, second)
        assertEquals(4, first.size)
    }

    @Test
    fun `text is tidied and only real text is kept`() {
        val blocks = chapters(
            bookWithNav(
                """
                <div class="chapter">
                  <p>Line   one<br/>line&#160;two&nbsp;and&mdash;more.</p>
                  <p>Soft&#173;hyphen and <span class="x">inline <span>spans</span></span> stay.</p>
                  <script>var hidden = "no";</script>
                  <p><img src="a.png" alt="picture"/>After the picture.</p>
                  Loose text in a div.
                </div>
                """,
            ),
        )[1].blocks.filterIsInstance<Block.Paragraph>().map { it.text }
        assertEquals(
            listOf(
                "Line one line two and—more.",
                "Softhyphen and inline spans stay.",
                "After the picture.",
                "Loose text in a div.",
            ),
            blocks,
        )
    }

    @Test
    fun `italic and bold are kept as ranges`() {
        val p = chapters(bookWithNav("<p>She thought, <i>not again</i>, and <strong>ran</strong>.</p>"))[1].blocks.single() as Block.Paragraph
        assertEquals("She thought, not again, and ran.", p.text)
        val italic = p.styles.single { it.style == TextStyle.ITALIC }
        val bold = p.styles.single { it.style == TextStyle.BOLD }
        assertEquals("not again", p.text.substring(italic.start, italic.end))
        assertEquals("ran", p.text.substring(bold.start, bold.end))
    }

    @Test
    fun `a horizontal line becomes a scene break`() {
        val blocks = chapters(bookWithNav("<p>Night fell.</p><hr/><p>Morning came.</p>"))[1].blocks
        assertEquals(3, blocks.size)
        assertEquals(Block.SceneBreak, blocks[1])
        assertEquals(SentenceId(1, 1), blocks[2].sentencesOrEmpty.single().id) // the break has no sentence
    }

    @Test
    fun `EPUB 2 chapter titles come from toc ncx`() {
        val book = TestEpubBuilder.epub2Calibre()
            .file(
                "content.opf",
                """
                <package xmlns="http://www.idpf.org/2007/opf" version="2.0">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>T</dc:title></metadata>
                  <manifest>
                    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                    <item id="p1" href="text/part0001.html" media-type="application/xhtml+xml"/>
                  </manifest>
                  <spine toc="ncx"><itemref idref="p1"/></spine>
                </package>
                """.trimIndent(),
            )
            .file(
                "toc.ncx",
                """<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/"><navMap>
                   <navPoint id="n1"><navLabel><text>  Chapter   1 </text></navLabel><content src="text/part0001.html#a"/></navPoint>
                   </navMap></ncx>""",
            )
        val result = chapters(book)
        assertEquals("Chapter 1", result.single().title)
        assertEquals(listOf("Chapter 1", "It was a quiet morning.", "The kettle sang."),
            result.single().blocks.flatMap { b -> b.sentencesOrEmpty.map { s -> b.textOrNull!!.substring(s.start, s.end) } })
    }
}
