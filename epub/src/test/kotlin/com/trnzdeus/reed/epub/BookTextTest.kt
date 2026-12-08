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
    fun `a title drawn as a picture inside a heading knows its heading level (RW4)`() {
        val book = bookWithNav(
            """
            <h1 class="cnn"><a href="x.html"><img src="../images/title.png" alt="I-1. A NAME"/></a></h1>
            <p>The text begins. <img src="../images/map.png" alt="A map"/>And goes on.</p>
            """,
        )
        val blocks = chapters(book)[1].blocks
        assertEquals(Block.Image("OEBPS/images/title.png", "I-1. A NAME", null, null, heading = 1), blocks[0])
        assertEquals(Block.Image("OEBPS/images/map.png", "A map", null, null), blocks[2]) // outside a heading: null
        assertEquals(listOf(SentenceId(1, 0), SentenceId(1, 1)), blocks.flatMap { it.sentencesOrEmpty }.map { it.id })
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

    // ---- Step 41h: decorated first letters and captions inside headings ----

    @Test
    fun `a drop cap picture with a letter as alt text puts the letter back and is not shown again`() {
        val blocks = chapters(bookWithNav(
            """<h2>CHAPTER XXXIV.</h2><p class="nind"><span class="letra">
               <img alt="W" src="../images/i_264_b.png"/></span>HEN they were gone, Elizabeth read. It was late.</p>"""))[1].blocks
        val p = blocks.filterIsInstance<Block.Paragraph>().single()
        assertEquals("WHEN they were gone, Elizabeth read. It was late.", p.text)
        assertEquals(1, p.restored)
        assertTrue(blocks.none { it is Block.Image }, "the picture is the letter: not shown again")
        assertEquals(listOf(SentenceId(1, 1), SentenceId(1, 2)), p.sentences.map { it.id }, "sentence numbering unchanged")
    }

    @Test
    fun `a drop cap followed by a space keeps it, and an empty alt text leaves the picture`() {
        val spaced = chapters(bookWithNav("""<p><span class="letra"><img alt="A" src="../images/i_451_b.png"/></span> FEW days after.</p>"""))[1].blocks
        assertEquals("A FEW days after.", spaced.filterIsInstance<Block.Paragraph>().single().text)
        // Pride and Prejudice's one picture with alt="": its text already reads "ELIZABETH", so nothing is added
        val empty = chapters(bookWithNav("""<p><span class="letra"><img alt="" src="../images/i_300_b.png"/></span>ELIZABETH was glad.</p>"""))[1]
        assertEquals("ELIZABETH was glad.", empty.blocks.filterIsInstance<Block.Paragraph>().single().text)
        assertEquals(1, empty.blocks.count { it is Block.Image }, "no letter found: the picture stays")
        assertEquals(listOf("drop cap without a letter: OEBPS/images/i_300_b.png"), empty.notes)
    }

    @Test
    fun `a drop cap after an opening quote mark goes after the quote, and sentence breaks stay where they were`() {
        val q = chapters(bookWithNav("""<p><span class="letra">“<img alt="M" src="../images/i_486_b.png"/></span>Y dear Lizzy, I am glad.” She smiled.</p>"""))[1]
            .blocks.filterIsInstance<Block.Paragraph>().single()
        assertEquals("“MY dear Lizzy, I am glad.” She smiled.", q.text)
        // The quote mark was a sentence of its own before Step 41h (it was flushed before the picture): it stays one
        assertEquals(listOf("“", "MY dear Lizzy, I am glad.”", "She smiled."), q.sentences.map { q.text.substring(it.start, it.end) })
        assertEquals(q.sentences[1], q.restoredSentence)
        // Chapter II: the picture is "“I" and the text goes on " hope, my dear"
        val i = chapters(bookWithNav("""<p><span class="letra"><img alt="“I" src="../images/i_x_b.png"/></span>
            hope, my dear,” said Mr. Bennet.</p>"""))[1].blocks.filterIsInstance<Block.Paragraph>().single()
        assertEquals("“I hope, my dear,” said Mr. Bennet.", i.text)
        assertEquals(3, i.restored, "“, I and the space: offsets saved in the sentence before move by 3")
        // Pride and Prejudice's "RS. GARDINER’S caution…": split after "RS." before Step 41h, so after "MRS." still
        val mrs = chapters(bookWithNav("""<p><span class="letra"><img alt="M" src="../images/i_x_b.png"/></span>RS. GARDINER’S caution was kind. It came.</p>"""))[1]
            .blocks.filterIsInstance<Block.Paragraph>().single()
        assertEquals(listOf("MRS.", "GARDINER’S caution was kind.", "It came."), mrs.sentences.map { mrs.text.substring(it.start, it.end) })
    }

    @Test
    fun `a drop cap letter can come from a clear file name, and an ordinary picture stays a picture`() {
        val named = chapters(bookWithNav("""<p><img alt="" src="../images/dropcap-T.png"/>HE night was cold.</p>"""))[1].blocks
        assertEquals("THE night was cold.", named.filterIsInstance<Block.Paragraph>().single().text)
        val photo = chapters(bookWithNav("""<p><img alt="A map" src="../images/map.png"/>the map shows the coast.</p>"""))[1].blocks
        assertEquals("the map shows the coast.", photo.filterIsInstance<Block.Paragraph>().single().text)
        assertEquals(1, photo.count { it is Block.Image })
    }

    @Test
    fun `a caption inside a heading is left out of its name but kept in its text`() {
        val h = chapters(bookWithNav(
            """<h2 id="c2"><img alt="" src="../images/i_035_a.jpg"/><span class="caption">I hope Mr. Bingley will like it.</span><br/><br/>CHAPTER II.</h2><p>Mr. Bennet was among the earliest.</p>"""))[1]
            .blocks.filterIsInstance<Block.Heading>().single()
        assertEquals("I hope Mr. Bingley will like it. CHAPTER II.", h.text, "the text (and its sentences) unchanged")
        assertEquals("CHAPTER II.", h.name)
        val plain = chapters(bookWithNav())[1].blocks.filterIsInstance<Block.Heading>().single()
        assertEquals(null, plain.name)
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
