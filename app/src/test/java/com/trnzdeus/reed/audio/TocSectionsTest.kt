package com.trnzdeus.reed.audio

import com.trnzdeus.reed.audio.sync.ChapterText
import com.trnzdeus.reed.data.TextRange
import com.trnzdeus.reed.epub.EpubFile
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.epub.TableOfContents
import com.trnzdeus.reed.sync.chapters.AudioChapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Step 41e: chapters are table-of-contents sections, not EPUB files. Made-up EPUBs (built here as real files and read with
 * the app's own code), and the real test books where they're on this Mac.
 */
class TocSectionsTest {

    @get:Rule val folder = TemporaryFolder()

    /** [pages]: file name → body; [nav]: the <ol> of the table of contents (null = no table of contents). */
    private fun epub(pages: List<Pair<String, String>>, nav: String?): File {
        val manifest = pages.joinToString("") { (n, _) -> """<item id="${n.substringBefore('.')}" href="$n" media-type="application/xhtml+xml"/>""" }
        val spine = pages.joinToString("") { (n, _) -> """<itemref idref="${n.substringBefore('.')}"/>""" }
        val navItem = if (nav != null) """<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>""" else ""
        val files = linkedMapOf(
            "META-INF/container.xml" to """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""",
            "OEBPS/content.opf" to """<?xml version="1.0" encoding="utf-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
<dc:identifier id="id">reed-toc-test</dc:identifier><dc:title>Toc Test</dc:title><dc:language>en</dc:language></metadata>
<manifest>$navItem$manifest</manifest><spine>$spine</spine></package>""",
        )
        if (nav != null) files["OEBPS/nav.xhtml"] =
            """<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><body><nav epub:type="toc"><ol>$nav</ol></nav></body></html>"""
        pages.forEach { (n, body) -> files["OEBPS/$n"] = """<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>x</title></head><body>$body</body></html>""" }
        val out = File(folder.root, "book${folder.root.list()!!.size}.epub")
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

    /** [n] sentences of about ten words each. */
    private fun text(name: String, n: Int) = (1..n).joinToString(" ") { "$name walks on along the quiet road, sentence number $it." }

    private fun sections(file: File) = EpubFile.open(file).use { BookSections.of(it.chapters().toList(), it.tableOfContents()) }

    private fun chapters(file: File) = EpubFile.open(file).use { it.chapters().toList() }

    /** Audio files in a row, [ms] long each. */
    private fun audio(vararg ms: Long): List<AudioChapter> {
        var start = 0L
        return ms.mapIndexed { i, len -> AudioChapter("${i + 1}", start, start + len).also { start += len } }
    }

    /** (a) Three chapters in one file (A Christmas Carol's layout), with a subtitle and a picture caption nested inside. */
    @Test
    fun severalChaptersInOneFileAreSectionsOfTheirOwn() {
        val book = epub(
            listOf(
                "front.xhtml" to "<h1>Toc Test</h1>",
                "all.xhtml" to """<h2 id="c1">CHAPTER I.</h2><h4 id="s1">The Road.</h4><p>${text("One", 30)}</p>""" +
                    """<div id="p1"><img src="p.png"/></div><p>A caption.</p><p>${text("Uno", 20)}</p>""" +
                    """<h2 id="c2">CHAPTER II.</h2><p>${text("Two", 40)}</p><h2 id="c3">CHAPTER III.</h2><p>${text("Three", 25)}</p>""",
            ),
            """<li><a href="front.xhtml">Title</a></li>
               <li><a href="all.xhtml#c1">CHAPTER I.</a><ol><li><a href="all.xhtml#s1">The Road.</a></li><li><a href="all.xhtml#p1">A caption</a></li></ol></li>
               <li><a href="all.xhtml#c2">CHAPTER II.</a></li><li><a href="all.xhtml#c3">CHAPTER III.</a></li>""",
        )
        val sections = sections(book)
        // The nested subtitle and caption stay inside Chapter I
        assertEquals(listOf("Title", "CHAPTER I.", "CHAPTER II.", "CHAPTER III."), sections.map { it.entry.title })
        // Chapter I: "CHAPTER I.", "The Road.", 30, "A caption.", 20 = sentences 0–52; II: 53 (heading) + 40; III: 94…
        assertEquals(TextRange(SentenceId(1, 0), SentenceId(1, 53)), sections[1].range)
        assertEquals(TextRange(SentenceId(1, 53), SentenceId(1, 94)), sections[2].range)
        assertEquals(TextRange(SentenceId(1, 94), null), sections[3].range)
        assertFalse(sections[2].section.wholeFiles)

        // Matched with three audio files, each chapter reads only its own sentences
        val matched = listOf(BookSections.chapters(audio(1_000), sections).first()) +
            BookSections.chapters(audio(400_000, 500_000, 320_000), sections)
        // Step 41h: saved under the chapter's own heading (with its subtitle), tidied; the matcher still saw the labels above
        assertEquals(listOf("Chapter I: The Road", "Chapter II", "Chapter III"), matched.drop(1).map { it.epubTitle })
        val two = ChapterText.sentences(chapters(book), matched[2].text!!)
        assertEquals(41, two.size)
        assertEquals("CHAPTER II.", two.first().text)
        assertTrue(two.all { it.text.startsWith("Two") || it.text == "CHAPTER II." })
        // A sentence leads to its own chapter, though all three share a file
        assertEquals(1, ChapterSync.audioChapterFor(matched, SentenceId(1, 52)))
        assertEquals(2, ChapterSync.audioChapterFor(matched, SentenceId(1, 53)))
        assertEquals(3, ChapterSync.audioChapterFor(matched, SentenceId(1, 120)))
        // The Chapters panel opens each at its own first sentence
        assertEquals(SentenceId(1, 53), matched[2].text!!.start)
    }

    /** (b) A chapter spread over two files: one that starts mid-file and runs on into the next (Carol's Stave Four). */
    @Test
    fun aChapterCanRunAcrossFiles() {
        val book = epub(
            listOf(
                "a.xhtml" to """<h2 id="c1">CHAPTER I.</h2><p>${text("One", 30)}</p><h2 id="c2">CHAPTER II.</h2><p>${text("Two", 30)}</p>""",
                "b.xhtml" to """<p>${text("More two", 15)}</p><h2 id="c3">CHAPTER III.</h2><p>${text("Three", 30)}</p>""",
                "c.xhtml" to """<p>${text("Still three", 10)}</p>""", // not in the contents: a continuation file
            ),
            """<li><a href="a.xhtml#c1">CHAPTER I.</a></li><li><a href="a.xhtml#c2">CHAPTER II.</a></li><li><a href="b.xhtml#c3">CHAPTER III.</a></li>""",
        )
        val sections = sections(book)
        assertEquals(TextRange(SentenceId(0, 31), SentenceId(1, 15)), sections[1].range) // a.xhtml's second half + b's start
        assertEquals(TextRange(SentenceId(1, 15), null), sections[2].range) // b's rest + all of c
        val two = ChapterText.sentences(chapters(book), sections[1].range)
        assertEquals(46, two.size)
        assertEquals("CHAPTER II.", two.first().text)
        assertTrue(two.last().text.startsWith("More two"))
        val three = ChapterText.sentences(chapters(book), sections[2].range)
        assertTrue(three.last().text.startsWith("Still three"))
    }

    /** (c) No table of contents: a file with several "Chapter" headings is split at them. */
    @Test
    fun withoutContentsAFileIsSplitAtItsChapterHeadings() {
        val book = epub(
            listOf(
                "title.xhtml" to "<h1>Toc Test</h1><p>By Nobody.</p>",
                "all.xhtml" to """<p>A short note first.</p><h2>Chapter 1</h2><p>${text("One", 20)}</p><h3>A scene</h3><p>${text("Scene", 5)}</p>""" +
                    """<h2>Chapter 2</h2><p>${text("Two", 20)}</p>""",
            ),
            nav = null,
        )
        val sections = sections(book)
        assertEquals(listOf("Toc Test", "A short note first.", "Chapter 1", "Chapter 2"), sections.map { it.entry.title })
        assertEquals(TextRange(SentenceId(1, 0), SentenceId(1, 1)), sections[1].range) // the note before the first chapter
        assertEquals(TextRange(SentenceId(1, 1), SentenceId(1, 28)), sections[2].range) // its h3 scene stays inside
        assertEquals(TextRange(SentenceId(1, 28), null), sections[3].range)
        // Only one chapter-like heading in a file: it isn't split (as before)
        val single = sections(epub(listOf("one.xhtml" to "<h2>Chapter 1</h2><p>${text("One", 5)}</p><h2>Notes</h2><p>Few.</p>"), nav = null))
        assertEquals(1, single.size)
        assertTrue(single.single().range.wholeFiles)
    }

    /** (d) A contents list of whole files (with or without an anchor at each file's top): exactly the old whole files. */
    @Test
    fun wholeFileContentsGiveWholeFileSections() {
        val book = epub(
            listOf(
                "one.xhtml" to """<div id="top"><h2>Chapter 1</h2><p>${text("One", 10)}</p></div>""",
                "one-b.xhtml" to "<p>${text("One more", 5)}</p>",
                "two.xhtml" to """<h2 id="t">Chapter 2</h2><p>${text("Two", 10)}</p>""",
            ),
            """<li><a href="one.xhtml#top">Chapter 1</a></li><li><a href="two.xhtml">Chapter 2</a></li>""",
        )
        val sections = sections(book)
        assertEquals(listOf(TextRange.ofPages(0, 2), TextRange.ofPages(2, null)), sections.map { it.range })
        assertTrue(sections.all { it.range.wholeFiles && it.section.wholeFiles })
    }

    /** (e) Step 52d: stories nested under a title page (Just So Stories' contents) are sections of their own. */
    @Test
    fun storiesNestedUnderATitlePageAreSections() {
        val book = epub(
            listOf(
                "title.xhtml" to """<h1 id="t">JVST SO TALES</h1><p>Illustrated by the author.</p>""" +
                    """<h2 id="w">HOW THE WHALE GOT HIS THROAT</h2><p>${text("Whale", 30)}</p>""" +
                    """<h2 id="c">HOW THE CAMEL GOT HIS HUMP</h2><p>${text("Camel", 30)}</p>""",
                "more.xhtml" to """<div><img src="x.png"/></div><h2 id="r">THE RHINOCEROS</h2><p>${text("Rhino", 30)}</p>""",
                "pages.xhtml" to """<p id="p1">1</p><p>${text("Page", 3)}</p><p id="p2">2</p><p>${text("Page", 3)}</p><p id="p3">3</p>""",
            ),
            """<li><a href="title.xhtml#t">JVST SO TALES</a><ol>
                 <li><a href="title.xhtml#w">HOW THE WHALE GOT HIS THROAT</a></li><li><a href="title.xhtml#c">HOW THE CAMEL GOT HIS HUMP</a></li>
                 <li><a href="more.xhtml">THE RHINOCEROS</a></li></ol></li>
               <li><a href="pages.xhtml">Pages</a><ol><li><a href="pages.xhtml#p1">[1]</a></li><li><a href="pages.xhtml#p2">[2]</a></li>
                 <li><a href="pages.xhtml#p3">[3]</a></li></ol></li>""",
        )
        val sections = sections(book)
        assertEquals(listOf("JVST SO TALES", "HOW THE WHALE GOT HIS THROAT", "HOW THE CAMEL GOT HIS HUMP", "THE RHINOCEROS", "Pages"),
            sections.map { it.entry.title })
        assertEquals(TextRange(SentenceId(0, 0), SentenceId(0, 2)), sections[0].range) // the title page keeps only its own text
        assertEquals(TextRange(SentenceId(0, 2), SentenceId(0, 33)), sections[1].range)
        // The rule before 52d: everything stays inside the title page
        val old = EpubFile.open(book).use { BookSections.of(it.chapters().toList(), it.tableOfContents(), nestedRuns = false) }
        assertEquals(listOf("JVST SO TALES", "Pages"), old.map { it.entry.title })
    }

    /** (f) Step 52d: picture captions nested under a chapter stay inside it, even three of them (the chapter's own text). */
    @Test
    fun captionsNestedUnderAChapterStayInsideIt() {
        val book = epub(
            listOf(
                "one.xhtml" to """<h2 id="c1">THE FIRST TALE</h2><p>${text("One", 40)}</p>""" +
                    (1..3).joinToString("") { """<div id="f$it"><img src="p$it.png"/></div><p>A caption $it.</p><p>${text("More", 5)}</p>""" },
                "two.xhtml" to """<h2>THE SECOND TALE</h2><p>${text("Two", 40)}</p>""",
                // a short part title with captions that aren't headings: not a run of chapters either
                "three.xhtml" to """<h2 id="c3">PART THREE</h2>""" +
                    (4..6).joinToString("") { """<div id="f$it"><img src="p$it.png"/></div><p>Picture $it.</p><p>${text("Three", 5)}</p>""" },
            ),
            """<li><a href="one.xhtml#c1">THE FIRST TALE</a><ol>""" +
                (1..3).joinToString("") { """<li><a href="one.xhtml#f$it">A caption $it</a></li>""" } +
                """</ol></li><li><a href="two.xhtml">THE SECOND TALE</a></li><li><a href="three.xhtml#c3">PART THREE</a><ol>""" +
                (4..6).joinToString("") { """<li><a href="three.xhtml#f$it">Picture $it</a></li>""" } + "</ol></li>",
        )
        assertEquals(listOf("THE FIRST TALE", "THE SECOND TALE", "PART THREE"), sections(book).map { it.entry.title })
    }

    /**
     * (g) RW4: interludes nested under a title page whose headings are pictures (the name only in the alt text, as in
     * Rhythm of War) are sections of their own; a picture outside a heading, or one whose alt text isn't the entry's
     * name, doesn't count. Names stay the contents labels.
     */
    @Test
    fun interludesWithPictureHeadingsAreSections() {
        fun interlude(n: Int, alt: String = "I-$n. NAME $n") =
            "i$n.xhtml" to """<h1 id="h$n"><a href="x.xhtml"><img alt="$alt" src="i$n.png"/></a></h1><p>${text("Interlude$n", 30)}</p>"""
        val book = epub(
            listOf(
                "one.xhtml" to """<h1>1. The First</h1><p>${text("One", 40)}</p>""",
                "group.xhtml" to """<h1><img alt="Interludes One" src="g.png"/></h1>""",
                interlude(1), interlude(2), interlude(3),
                "two.xhtml" to """<h1>2. The Second</h1><p>${text("Two", 40)}</p>""",
                // a group whose pictures are outside the headings, or aren't named like the entries: stays one section
                "group2.xhtml" to """<h1><img alt="Interludes Two" src="g2.png"/></h1>""",
                "j1.xhtml" to """<div><img alt="J-1. NAME" src="j1.png"/></div><p>${text("J", 30)}</p>""",
                "j2.xhtml" to """<h1><img alt="A map" src="j2.png"/></h1><p>${text("K", 30)}</p>""",
                "j3.xhtml" to """<h1><img alt="" src="j3.png"/></h1><p>${text("L", 30)}</p>""",
            ),
            """<li><a href="one.xhtml">1. The First</a></li><li><a href="group.xhtml">Interludes</a><ol>""" +
                (1..3).joinToString("") { """<li><a href="i$it.xhtml">I-$it. Name $it</a></li>""" } +
                """</ol></li><li><a href="two.xhtml">2. The Second</a></li><li><a href="group2.xhtml">Interludes</a><ol>""" +
                """<li><a href="j1.xhtml">J-1. Name</a></li><li><a href="j2.xhtml">J-2. Name</a></li><li><a href="j3.xhtml">J-3. Name</a></li></ol></li>""",
        )
        val sections = sections(book)
        assertEquals(listOf("1. The First", "Interludes", "I-1. Name 1", "I-2. Name 2", "I-3. Name 3", "2. The Second", "Interludes"),
            sections.map { it.name })
        assertEquals(0, sections[1].section.words) // the group's title page has no words of its own
        assertTrue(sections.subList(2, 5).all { it.section.words == 30 * 10 }) // 30 sentences of 10 words each
        // The rule before RW4 (finder 8): each group is one section
        val old = EpubFile.open(book).use { BookSections.of(it.chapters().toList(), it.tableOfContents(), pictureHeadings = false) }
        assertEquals(listOf("1. The First", "Interludes", "2. The Second", "Interludes"), old.map { it.name })
    }

    /**
     * Step 52d and RW4: the real books' sections are exactly what they were before the nested-runs rule and the picture
     * headings (finder 9 keeps their chapters). Just So Stories (52d) and Rhythm of War (RW4) are meant to change.
     */
    @Test
    fun theRealBooksSectionsAreUnchangedByNestedRunsAndPictureHeadings() {
        val dir = File(System.getProperty("user.dir")).parentFile.resolve("testdata")
        // Every test EPUB, also those in the books' own folders (Razorblade, TEST 51), except the two that should change
        val books = dir.walk().maxDepth(2)
            .filter { it.extension == "epub" && "just-so-stories" !in it.path && "rhythm-of-war" !in it.path }.sortedBy { it.name }.toList()
        assumeTrue("needs testdata/", books.isNotEmpty())
        for (file in books) {
            val (new, old) = EpubFile.open(file).use { e ->
                val ch = e.chapters().toList()
                val toc = e.tableOfContents()
                BookSections.of(ch, toc) to BookSections.of(ch, toc, nestedRuns = false, pictureHeadings = false)
            }
            println("${file.name}: ${new.size} sections")
            assertEquals(file.name, old.map { it.range to it.name }, new.map { it.range to it.name })
        }
    }

    /**
     * RW4 (local only, skips without Terry's copy): in Rhythm of War exactly the four interlude groups change: each group's
     * title page keeps no words and its three interludes are sections of their own (12 more sections); every other
     * section has the same text and name as under finder 8.
     */
    @Test
    fun rhythmOfWarSplitsOnlyItsInterludes() {
        val file = File(System.getProperty("user.dir")).parentFile.resolve("testdata/rhythm-of-war/rhythm-of-war.epub")
        assumeTrue("needs Terry's Rhythm of War (local only)", file.exists())
        val (new, old) = EpubFile.open(file).use { e ->
            val ch = e.chapters().toList()
            val toc = e.tableOfContents()
            BookSections.of(ch, toc) to BookSections.of(ch, toc, pictureHeadings = false)
        }
        assertEquals(old.size + 12, new.size)
        val added = new.filter { n -> old.none { it.range.start == n.range.start } }
        assertEquals(12, added.size)
        assertTrue(added.all { it.name.startsWith("I-") })
        val groups = old.filter { o -> new.none { it.range == o.range } }
        assertEquals(4, groups.size) // the four "Interludes" sections, now cut short at their first interlude
        assertTrue(groups.all { g -> new.single { it.range.start == g.range.start }.section.words == 0 })
        assertEquals(old.size - 4, old.count { o -> new.any { it.range == o.range && it.name == o.name } })
    }

    /** The old rule (before Step 41e): sections start at the contents' files (+ named unlisted pages), whole files. */
    private fun oldRanges(file: File): List<TextRange> = EpubFile.open(file).use { epub ->
        val chapters = epub.chapters().toList()
        val toc = epub.tableOfContents().ifEmpty { TableOfContents.fromSpine(chapters) }
        val starts = (toc.map { it.chapterIndex } + ChapterText.unlistedNamedPages(chapters, toc).map { it.index }).toSortedSet().toList()
        starts.mapIndexed { i, s -> TextRange.ofPages(s, starts.getOrNull(i + 1)) }
    }

    /**
     * The real books whose contents list whole files: Dawnshard's sections are exactly the old ones (so its chapters and
     * saved syncs stay as they are). In the Gutenberg books (Jekyll, The Call of the Wild) every story chapter is exactly
     * the old one; only the front page's and licence's links point a few sentences into their files now (after
     * Gutenberg's header), and the last chapter stops at Gutenberg's "*** END OF" line.
     */
    @Test
    fun theRealBooksWithWholeFileContentsAreUnchanged() {
        val dir = File(System.getProperty("user.dir")).parentFile.resolve("testdata")
        var checked = 0
        for (name in listOf("dawnshard-mp3-test.epub", "jekyll-multi-test.epub", "cotw-multi-test.epub")) {
            val file = dir.resolve(name).takeIf(File::exists) ?: continue
            val new = sections(file).filter { it.range.start != it.range.end }
            val old = oldRanges(file)
            if (name.startsWith("dawnshard")) {
                assertEquals(name, old, new.map { it.range })
            } else {
                val story = new.filter { it.section.words >= 500 }
                assertTrue(name, story.size >= 7)
                for (s in story) {
                    val o = old.single { it.start == s.range.start }
                    assertTrue("$name: ${s.entry.title} ${s.range} vs $o", s.range == o || (s.range.end!! < (o.end ?: SentenceId(Int.MAX_VALUE, 0))))
                }
            }
            println("$name: ${new.size} sections; chapters as before")
            checked++
        }
        assumeTrue("needs testdata/", checked > 0)
    }
}
