package com.trnzdeus.reed.audio

import com.trnzdeus.reed.epub.EpubFile
import com.trnzdeus.reed.epub.sentencesOrEmpty
import com.trnzdeus.reed.epub.textOrNull
import com.trnzdeus.reed.sync.chapters.AudioChapter
import com.trnzdeus.reed.sync.chapters.AudioFileInfo
import com.trnzdeus.reed.sync.chapters.ChapterFinder
import com.trnzdeus.reed.sync.chapters.ChapterMatcher
import com.trnzdeus.reed.sync.chapters.FileSource
import com.trnzdeus.reed.sync.chapters.Mp4Chapters
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * R3 (5 Dec 2026): the material for choosing the listening check's numbers ([com.trnzdeus.reed.sync.chapters.OpeningCheck]).
 * For each local book: its audio chapters (one joined MP3 + where each chapter starts in it, or an M4B's markers), the
 * section the chapter matcher pairs each with (right for the five tuning books: RealBookChaptersTest checks it), and every
 * section's title + opening words. Writes local/r3/<book>-audio.tsv and -sections.tsv (BOOK TEXT: local only, git-ignored);
 * sync-engine's OpeningCheckRealBooksTest then hears the openings and checks the pairings. Skips without testdata.
 *
 *   ./gradlew :app:testDebugUnitTest --tests '*OpeningTuningExport*'
 */
class OpeningTuningExport {
    private val root = File(System.getProperty("user.dir")).parentFile
    private val dir = root.resolve("testdata")
    private val out = root.resolve("local/r3")

    @Test
    fun export() {
        assumeTrue("needs testdata/ (local only)", dir.resolve("jekyll-one-test.epub").exists())
        out.mkdirs()
        for ((name, epub, key) in listOf(
            Triple("jekyll", "jekyll-one-test.epub", "jekyll-joins.json"),
            Triple("cotw", "cotw-one-test.epub", "cotw-joins.json"),
            Triple("carol", "carol-one-test.epub", "carol-joins.json"),
            Triple("pp", "pp-one-test.epub", "pp-joins.json"),
        )) joined(name, dir.resolve(epub), dir.resolve(key))
        dawnshard()
        m4b("razorblade", "razorblade-tears")
        m4b("rhythm-of-war", "rhythm-of-war")
    }

    /** One joined MP3 (`<book>-one-test.mp3`) and its joins: one audio chapter per original file. */
    private fun joined(name: String, epub: File, key: File) {
        if (!epub.exists() || !key.exists()) return println("$name: missing, skipped")
        val text = key.readText()
        val joins = Regex(""""start_s":\s*([0-9.]+)""").findAll(text).map { (it.groupValues[1].toDouble() * 1000).toLong() }.toList()
        val rate = Regex(""""sample_rate":\s*(\d+)""").find(text)!!.groupValues[1].toLong()
        val total = Regex(""""total_samples":\s*(\d+)""").find(text)!!.groupValues[1].toLong() * 1000 / rate
        val titles = Regex(""""title":\s*"([^"]*)"""").findAll(text).map { it.groupValues[1] }.toList()
        val audio = titles.mapIndexed { i, t -> AudioChapter(t, joins[i], (joins.drop(1) + total)[i]) }
        write(name, epub, dir.resolve(epub.name.replace(".epub", ".mp3")), audio)
    }

    /** Dawnshard: the M4B's markers (the answer key), heard in the MP3 made from the same audio. */
    private fun dawnshard() {
        val key = dir.resolve("dawnshard-m4b-chapters.json")
        val epub = dir.resolve("dawnshard-mp3-test.epub")
        if (!key.exists() || !epub.exists()) return println("dawnshard: missing, skipped")
        val audio = Regex(""""start_time":\s*"([0-9.]+)".*?"end_time":\s*"([0-9.]+)".*?"title":\s*"([^"]*)"""", RegexOption.DOT_MATCHES_ALL)
            .findAll(key.readText()).map { AudioChapter(it.groupValues[3], (it.groupValues[1].toDouble() * 1000).toLong(), (it.groupValues[2].toDouble() * 1000).toLong()) }.toList()
        write("dawnshard", epub, dir.resolve("dawnshard-mp3-test.mp3"), audio)
    }

    /**
     * A local M4B regression book (never tuned on): its markers, as the app's import reads them. Razorblade Tears (R3)
     * and Rhythm of War (RW1, docs/plan-rhythm-of-war.md): testdata/<folder>/<folder>.epub + .m4b.
     */
    private fun m4b(name: String, folder: String) {
        val m4b = dir.resolve("$folder/$folder.m4b")
        val epub = dir.resolve("$folder/$folder.epub")
        if (!m4b.exists() || !epub.exists()) return println("$name: missing, skipped")
        val markers = FileSource(m4b).use(Mp4Chapters::read)
        val audio = ChapterFinder.find(listOf(AudioFileInfo(m4b.name, markers.maxOf { it.endMs }, markers = markers)))!!
        write(name, epub, m4b, audio)
    }

    private fun write(name: String, epub: File, audioFile: File, audio: List<AudioChapter>) {
        val (sections, byIndex) = EpubFile.open(epub).use { e ->
            val chapters = e.chapters().toList()
            BookSections.of(chapters, e.tableOfContents()) to chapters.associateBy { it.index }
        }
        val matches = ChapterMatcher.match(audio, sections.map { it.section })
        out.resolve("$name-audio.tsv").writeText(buildString {
            append("audio\ttitle\tfile\tstart_ms\tend_ms\tsection\n")
            audio.forEachIndexed { i, a -> append("$i\t${a.title}\t${audioFile.path}\t${a.startMs}\t${a.endMs}\t${matches[i].textIndex ?: ""}\n") }
        })
        out.resolve("$name-sections.tsv").writeText(buildString {
            append("section\tname\twords\topening\tlisted\twhole_files\tmatcher_title\n")
            sections.forEachIndexed { j, s ->
                val opening = s.range.pages.asSequence().mapNotNull(byIndex::get).flatMap { c -> c.blocks.asSequence() }
                    .flatMap { b -> b.sentencesOrEmpty.filter { it.id in s.range }.map { b.textOrNull.orEmpty().substring(it.start, it.end) } }
                    .joinToString(" ").split(Regex("\\s+")).filter { it.isNotEmpty() }.take(400).joinToString(" ")
                append("$j\t${s.name.replace('\t', ' ')}\t${s.section.words}\t${opening.replace('\t', ' ')}\t${s.section.listed}\t${s.section.wholeFiles}\t${s.section.title.replace('\t', ' ')}\n")
            }
        })
        println("$name: ${audio.size} audio chapters, ${sections.size} sections, ${matches.count { it.textIndex == null }} audio only")
    }
}
