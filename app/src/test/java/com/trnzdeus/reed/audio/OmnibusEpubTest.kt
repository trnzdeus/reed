package com.trnzdeus.reed.audio

import com.trnzdeus.reed.data.TextRange

import com.trnzdeus.reed.epub.SentenceId

import com.trnzdeus.reed.epub.EpubFile
import com.trnzdeus.reed.sync.chapters.AudioChapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * An omnibus EPUB (three short made-up books in one file, with a nested table of contents) and an audiobook for the
 * first book only. Built here as a real EPUB file and read with the app's own code, the way it's read on the phone.
 */
class OmnibusEpubTest {

    @get:Rule val folder = TemporaryFolder()

    private val books = listOf("The Salt Road", "The Glass Orchard", "The Quiet Harbour")

    /** Words in each chapter (book, chapter 1–3); different in every book, like real books. */
    private fun words(book: Int, chapter: Int) = 600 + 250 * chapter + 170 * book

    /** Spine: cover, contents, then for each book its title page and Chapters 1–3, then "Also by". */
    private fun writeOmnibus(): File {
        val pages = mutableListOf<Pair<String, String>>() // file name → xhtml
        fun page(name: String, title: String, wordCount: Int) {
            val sentences = (0 until wordCount / 10).joinToString(" ") { i -> "Sentence $i of $title walks on along the quiet road." }
            pages += name to """<?xml version="1.0" encoding="utf-8"?>
<html xmlns="http://www.w3.org/1999/xhtml"><head><title>$title</title></head><body><h1>$title</h1><p>$sentences</p></body></html>"""
        }
        page("cover.xhtml", "Cover", 0)
        page("contents.xhtml", "Contents", 30)
        books.forEachIndexed { b, name ->
            page("b${b}_title.xhtml", name, 10)
            for (c in 1..3) page("b${b}_c$c.xhtml", "Chapter $c", words(b, c))
        }
        page("also.xhtml", "Also by the Author", 60)

        val nav = buildString {
            append("""<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><body><nav epub:type="toc"><ol>""")
            append("""<li><a href="cover.xhtml">Cover</a></li><li><a href="contents.xhtml">Contents</a></li>""")
            books.forEachIndexed { b, name ->
                append("""<li><a href="b${b}_title.xhtml">$name</a><ol>""")
                for (c in 1..3) append("""<li><a href="b${b}_c$c.xhtml">Chapter $c</a></li>""")
                append("</ol></li>")
            }
            append("""<li><a href="also.xhtml">Also by the Author</a></li></ol></nav></body></html>""")
        }
        val manifest = pages.joinToString("") { (n, _) -> """<item id="${n.substringBefore('.')}" href="$n" media-type="application/xhtml+xml"/>""" }
        val spine = pages.joinToString("") { (n, _) -> """<itemref idref="${n.substringBefore('.')}"/>""" }
        val opf = """<?xml version="1.0" encoding="utf-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
<dc:identifier id="id">reed-omnibus-test</dc:identifier><dc:title>Reed Omnibus Test</dc:title><dc:creator>Test Author</dc:creator><dc:language>en</dc:language></metadata>
<manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>$manifest</manifest><spine>$spine</spine></package>"""
        val files = linkedMapOf(
            "META-INF/container.xml" to """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""",
            "OEBPS/content.opf" to opf,
            "OEBPS/nav.xhtml" to nav,
        )
        pages.forEach { (n, x) -> files["OEBPS/$n"] = x }

        val out = File(folder.root, "omnibus.epub")
        ZipOutputStream(out.outputStream()).use { zip ->
            val mimetype = "application/epub+zip".toByteArray()
            zip.putNextEntry(ZipEntry("mimetype").apply {
                method = ZipEntry.STORED; size = mimetype.size.toLong(); compressedSize = size; crc = CRC32().apply { update(mimetype) }.value
            })
            zip.write(mimetype)
            files.forEach { (path, text) -> zip.putNextEntry(ZipEntry(path)); zip.write(text.toByteArray()); zip.closeEntry() }
        }
        return out
    }

    /** The first book's audiobook: credits, Chapters 1–3 at about 155 words a minute, credits. */
    private fun bookOneAudio(): List<AudioChapter> {
        val lengths = listOf("Opening Credits" to 25_000L) + (1..3).map { "Chapter $it" to words(0, it) * 60_000L / 155 } +
            listOf("End Credits" to 30_000L)
        var start = 0L
        return lengths.map { (t, ms) -> AudioChapter(t, start, start + ms).also { start += ms } }
    }

    // Spine pages: 0 cover, 1 contents, then book b's title page = 2 + 4b and its Chapter c = 2 + 4b + c; 14 = Also by
    private fun pageOf(book: Int, chapter: Int) = 2 + 4 * book + chapter

    @Test
    fun onlyTheFirstBookIsMatchedAndTheRestHasNoAudio() {
        val sections = EpubFile.open(writeOmnibus()).use { BookSections.of(it.chapters().toList(), it.tableOfContents()) }
        assertEquals(15, sections.size)

        val chapters = BookSections.chapters(bookOneAudio(), sections)
        assertEquals(listOf(null, pageOf(0, 1), pageOf(0, 2), pageOf(0, 3), null), chapters.map { it.epubChapter })
        assertEquals("book 1's last chapter ends where book 2 starts", pageOf(1, 0), chapters[3].epubEnd)

        // The player's side
        assertEquals(SentenceId(pageOf(1, 0), 0), ChapterSync.audioEndsAt(chapters))
        assertTrue(ChapterSync.hasAudio(chapters, SentenceId(pageOf(0, 3), 0)))
        assertEquals(3, ChapterSync.audioChapterFor(chapters, SentenceId(pageOf(0, 3), 5)))
        for (page in pageOf(1, 0)..14) {
            assertFalse("page $page (books 2–3, Also by) has no audio", ChapterSync.hasAudio(chapters, SentenceId(page, 0)))
            assertNull(ChapterSync.audioChapterFor(chapters, SentenceId(page, 0)))
        }
        assertEquals(TextRange.ofPages(pageOf(0, 3), pageOf(1, 0)), ChapterSync.textFor(chapters, 3))
    }
}
