package com.trnzdeus.reed.audio

import com.trnzdeus.reed.audio.sync.ChapterText
import com.trnzdeus.reed.epub.EpubFile
import com.trnzdeus.reed.sync.chapters.AudioFileInfo
import com.trnzdeus.reed.sync.chapters.ChapterFinder
import com.trnzdeus.reed.sync.chapters.FileSource
import com.trnzdeus.reed.sync.chapters.Mp4Chapters
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * RW1 (8 Dec 2026, docs/plan-rhythm-of-war.md): two sample chapters of Rhythm of War (Terry's copy, testdata/, local
 * only; skips without it), one from each pace group of the first look (most likely one per narrator), exported the way
 * the app's chapter sync reads them ([BookSections.chapters] → [ChapterText.sentences] → [ChapterText.spoken]), so
 * sync-engine's RhythmOfWarSyncTiming can time a full sync of them on the Mac.
 * Writes local/rhythm-of-war/sample-<audio>.tsv: BOOK TEXT, local only (git-ignored, refused by the copyright guard).
 *
 *   ./gradlew :app:testDebugUnitTest --tests '*RhythmOfWarSampleExport*'
 */
class RhythmOfWarSampleExport {
    private val root = File(System.getProperty("user.dir")).parentFile
    private val dir = root.resolve("testdata/rhythm-of-war")

    @Test
    fun export() {
        val epub = dir.resolve("rhythm-of-war.epub")
        val m4b = dir.resolve("rhythm-of-war.m4b")
        assumeTrue("Rhythm of War isn't in testdata/ (local only)", epub.exists() && m4b.exists())
        val markers = FileSource(m4b).use(Mp4Chapters::read)
        val audio = ChapterFinder.find(listOf(AudioFileInfo(m4b.name, markers.maxOf { it.endMs }, markers = markers)))!!
        val (sections, chapters) = EpubFile.open(epub).use { e ->
            val c = e.chapters().toList()
            BookSections.of(c, e.tableOfContents()) to c
        }
        val book = BookSections.chapters(audio, sections)
        val out = root.resolve("local/rhythm-of-war").apply { mkdirs() }
        // REED_RW1_ALL=1: every audio chapter with text, into local/rhythm-of-war/all/ (RhythmOfWarSyncTiming.everyChapter)
        val all = System.getenv("REED_RW1_ALL") == "1"
        for (n in if (all) book.indices.map { it + 1 } else SAMPLES) {
            val i = n - 1
            val chapter = book[i]
            val range = chapter.text ?: if (all) continue else error("audio chapter $n has no text")
            val sentences = ChapterText.sentences(chapters, range)
            if (sentences.isEmpty()) continue
            val file = if (all) out.resolve("all").apply { mkdirs() }.resolve("a%03d.tsv".format(n)) else out.resolve("sample-$n.tsv")
            file.writeText(buildString {
                append("#${chapter.startMs}\t${chapter.endMs}\t${ChapterText.firstStartWindowMs(book, i)}\t${m4b.path}\n")
                for (s in sentences) append("${s.id.chapter}:${s.id.sentence}\t${s.endsParagraph}\t${s.isHeading}\t${ChapterText.spoken(s).replace('\t', ' ')}\n")
            })
            println("audio chapter $n: ${sentences.size} sentences, ${ChapterText.words(sentences)} words, %.1f min".format((chapter.endMs - chapter.startMs) / 60_000.0))
        }
    }

    companion object {
        /** Audio chapters 5 (pace group B, ~146 wpm) and 12 (group A, ~128 wpm): both ~45 min, paired right (RW1 key). */
        val SAMPLES = listOf(5, 12)
    }
}
