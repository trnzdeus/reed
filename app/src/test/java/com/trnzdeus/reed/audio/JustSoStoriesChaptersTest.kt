package com.trnzdeus.reed.audio

import com.trnzdeus.reed.epub.EpubFile
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.sync.chapters.AudioChapter
import com.trnzdeus.reed.sync.chapters.FileSource
import com.trnzdeus.reed.sync.chapters.Mp3Index
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Step 52d part 1 (W7): Just So Stories (Gutenberg #32488 + Reynard T. Fox's LibriVox reading, 12 MP3s, one per story;
 * testdata/just-so-stories/, git-ignored, so this skips itself on CI). Its contents put all 12 stories one level under the
 * decorated title page ("JVST SO STORIES"); before 52d they stayed inside it and only 2 of 12 files got text.
 *
 * The answer key: `truth-files.tsv` (Whisper, the sentences heard in each file): each file must be paired with the section
 * that holds most of its heard sentences.
 */
class JustSoStoriesChaptersTest {
    private val dir = File(System.getProperty("user.dir")).parentFile.resolve("testdata/just-so-stories")
    private val epub = dir.resolve("just-so-stories-gutenberg.epub")
    private val key = dir.resolve("truth-files.tsv")

    @Test
    fun twelveFilesPairedWithTheirTwelveStories() {
        assumeTrue("needs testdata/just-so-stories", epub.exists() && key.exists())
        val (toc, sections) = EpubFile.open(epub).use { e ->
            val toc = e.tableOfContents()
            toc to BookSections.of(e.chapters().toList(), toc)
        }
        println("Contents: ${toc.size} entries, " + toc.filter { !it.title.trim().startsWith("[") }.joinToString { "${"  ".repeat(it.depth)}${it.title.take(40)}" })
        println("Sections: " + sections.joinToString { "${it.name.take(40)} (${it.section.words})" })
        val files = (1..12).map { dir.resolve("just_so_stories_%02d_kipling_reynard_64kb.mp3".format(it)) }
        assumeTrue(files.all(File::exists))
        var offset = 0L
        val audio = files.map { f ->
            val ms = FileSource(f).use { Mp3Index.build(it)!!.durationMs }
            AudioChapter(id3Title(f) ?: f.nameWithoutExtension, offset, offset + ms).also { offset += ms }
        }
        val chapters = BookSections.chapters(audio, sections)
        chapters.forEach { println("${it.audioTitle}  →  ${it.epubTitle}") }

        // Which section each file really reads: the one holding most of the sentences heard in it
        val heard = key.readLines().drop(1).map { it.split("\t") }.groupBy({ it[0].toInt() }, { row ->
            row[1].split(":").let { SentenceId(it[0].toInt(), it[1].toInt()) }
        })
        val expected = (1..12).map { file ->
            heard.getValue(file).groupingBy { id -> sections.indexOfFirst { id in it.range } }.eachCount().maxBy { it.value }.key
        }
        val right = chapters.indices.count { i -> chapters[i].epubTitle == sections.getOrNull(expected[i])?.name }
        println("Just So Stories: $right of 12 files paired with their story")
        chapters.forEachIndexed { i, c -> assertEquals("audio file ${i + 1}", sections[expected[i]].name, c.epubTitle) }
    }

    /** The ID3v2 title (TIT2) of an MP3, as Android's MediaMetadataRetriever reads it in the app. */
    private fun id3Title(f: File): String? {
        val b = f.inputStream().use { it.readNBytes(64 * 1024) }
        if (b.size < 10 || String(b, 0, 3, Charsets.ISO_8859_1) != "ID3") return null
        val version = b[3].toInt()
        val tagSize = (0..3).fold(0) { acc, k -> (acc shl 7) or (b[6 + k].toInt() and 0x7f) }
        var p = 10
        while (p + 10 <= minOf(b.size, 10 + tagSize)) {
            val id = String(b, p, 4, Charsets.ISO_8859_1)
            if (id[0] == '\u0000') break
            val size = if (version >= 4) (0..3).fold(0) { acc, k -> (acc shl 7) or (b[p + 4 + k].toInt() and 0x7f) }
            else (0..3).fold(0) { acc, k -> (acc shl 8) or (b[p + 4 + k].toInt() and 0xff) }
            if (id == "TIT2" && size > 1) {
                val enc = b[p + 10].toInt()
                val raw = b.copyOfRange(p + 11, p + 10 + size)
                val cs = when (enc) { 1 -> Charsets.UTF_16; 2 -> Charsets.UTF_16BE; 3 -> Charsets.UTF_8; else -> Charsets.ISO_8859_1 }
                return String(raw, cs).trim('\u0000', ' ')
            }
            p += 10 + size
        }
        return null
    }
}
