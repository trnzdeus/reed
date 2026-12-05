package com.trnzdeus.reed.audio

import com.trnzdeus.reed.epub.EpubFile
import com.trnzdeus.reed.epub.sentencesOrEmpty
import com.trnzdeus.reed.epub.textOrNull
import com.trnzdeus.reed.sync.chapters.AudioFileInfo
import com.trnzdeus.reed.sync.chapters.ChapterFinder
import com.trnzdeus.reed.sync.chapters.ChapterMatcher
import com.trnzdeus.reed.sync.chapters.FileSource
import com.trnzdeus.reed.sync.chapters.Mp4Chapters
import com.trnzdeus.reed.sync.chapters.SectionCheck
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * R1 (5 Dec 2026, docs/diagnosis-razorblade.md): Reed's own import-time chapter pairing ([ChapterLoader.find]'s path:
 * [Mp4Chapters] → [ChapterFinder] → [BookSections.of] → [BookSections.chapters] → [ChapterMatcher]) run on Terry's
 * Razorblade Tears (testdata/, local only; skips without it). Prints chapter numbers, times and counts only (no book text).
 * A diagnosis tool, not a check: it asserts nothing. R3 turns Razorblade into a real regression test.
 */
class RazorbladeDiagnosisTest {
    private val dir = File(System.getProperty("user.dir")).parentFile.resolve("testdata/razorblade-tears")
    private val epub = dir.resolve("razorblade-tears.epub")
    private val m4b = dir.resolve("razorblade-tears.m4b")

    @Test
    fun pairing() {
        assumeTrue("Razorblade Tears isn't in testdata/ (local only)", epub.exists() && m4b.exists())
        val markers = FileSource(m4b).use(Mp4Chapters::read)
        val duration = markers.maxOf { it.endMs }
        val audio = ChapterFinder.find(listOf(AudioFileInfo(m4b.name, duration, markers = markers)))!!
        val sections = EpubFile.open(epub).use { e -> BookSections.of(e.chapters().toList(), e.tableOfContents()) }
        val chapters = BookSections.chapters(audio, sections)
        val matches = ChapterMatcher.match(audio, sections.map { it.section })

        val out = StringBuilder()
        out.appendLine("R1 pairing: ${audio.size} audio chapters, ${sections.size} sections")
        sections.forEachIndexed { j, s -> out.appendLine("section %2d: %-28s words %5d listed %s".format(j, s.name.take(28), s.section.words, s.section.listed)) }
        out.appendLine("| # | marker | start | length | Reed pairs it with | section words | wpm | unsure |")
        audio.forEachIndexed { i, a ->
            val j = matches[i].textIndex
            val s = j?.let(sections::get)
            val check = s?.let { SectionCheck.check(it.section.words, a.durationMs) }
            out.appendLine("| %d | %s | %s | %.1f min | %s | %s | %s | %s |".format(
                i + 1, a.title, time(a.startMs), a.durationMs / 60_000.0, s?.let { "[$j] ${it.name}" } ?: "(audio only)",
                s?.section?.words ?: "-", check?.let { "%.0f".format(it.wpm) } ?: "-", check?.unsure ?: "-"))
        }
        val notRead = sections.indices - matches.mapNotNull { it.textIndex }.toSet()
        out.appendLine("sections with no audio: ${notRead.joinToString { "[$it] ${sections[it].name}" }}")
        out.appendLine("saved BookChapters: ${chapters.size}, audio only: ${chapters.count { it.isAudioOnly }}")

        // What-if (test only, no app change): marker titles that are just "Chapter <its own track number>" carry no more
        // than the order, so the same matcher is run with them removed (lengths and order decide)
        val untitled = audio.mapIndexed { i, a -> if (a.title?.trim()?.lowercase() == "chapter ${i + 1}") a.copy(title = null) else a }
        val whatIf = ChapterMatcher.match(untitled, sections.map { it.section })
        out.appendLine("what-if, track-number titles ignored: " + whatIf.joinToString(" ") { "${it.audioIndex + 1}→${it.textIndex ?: "-"}" })
        println(out)
        val local = File(System.getProperty("user.dir")).parentFile.resolve("local/razorblade-tears").apply { mkdirs() }
        local.resolve("r1-pairing.md").writeText(out.toString())

        // For the listening check (sync-engine's RazorbladeListenStudy): Reed's pairing, and every section's title and
        // opening words. BOOK TEXT: local/ only (git-ignored, refused by the copyright guard).
        local.resolve("r1-reed-pairing.tsv").writeText(buildString {
            append("audio\ttitle\tstart_ms\tend_ms\treed_section\n")
            audio.forEachIndexed { i, a -> append("${i + 1}\t${a.title}\t${a.startMs}\t${a.endMs}\t${matches[i].textIndex ?: ""}\n") }
        })
        val chaptersByIndex = EpubFile.open(epub).use { e -> e.chapters().toList() }.associateBy { it.index }
        local.resolve("r1-sections.tsv").writeText(buildString {
            append("section\tname\twords\topening\n")
            sections.forEachIndexed { j, s ->
                val opening = s.range.pages.asSequence().mapNotNull(chaptersByIndex::get).flatMap { c -> c.blocks.asSequence() }
                    .flatMap { b -> b.sentencesOrEmpty.filter { it.id in s.range }.map { b.textOrNull.orEmpty().substring(it.start, it.end) } }
                    .joinToString(" ").split(Regex("\\s+")).filter { it.isNotEmpty() }.take(120).joinToString(" ")
                append("$j\t${s.name.replace('\t', ' ')}\t${s.section.words}\t${opening.replace('\t', ' ')}\n")
            }
        })
    }

    private fun time(ms: Long) = "%d:%02d:%02d".format(ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60)
}
