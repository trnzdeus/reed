package com.trnzdeus.reed.audio

import com.trnzdeus.reed.audio.sync.ChapterText
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.epub.Chapter
import com.trnzdeus.reed.epub.TableOfContents
import com.trnzdeus.reed.epub.TocEntry
import com.trnzdeus.reed.epub.textOrNull
import com.trnzdeus.reed.sync.chapters.AudioChapter
import com.trnzdeus.reed.sync.chapters.ChapterMatcher
import com.trnzdeus.reed.sync.chapters.TextSection

/**
 * The book's table of contents as the chapter matcher sees it, and the matched chapters to save. Pure (no Android), so
 * it's tested on the Mac with real EPUB files.
 */
object BookSections {

    /**
     * One table-of-contents entry with the words it covers.
     * @param endPage the first page (spine index) after its text: where the next entry starts; null = the book's end
     */
    class Section(val entry: TocEntry, val section: TextSection, val endPage: Int?)

    /**
     * The table of contents (or the spine, without one), each entry with the number of words it covers (until the next
     * entry), plus pages the contents leave out but that have a name of their own (see PageLabel), like Dawnshard's
     * Dedication.
     */
    fun of(chapters: List<Chapter>, tocEntries: List<TocEntry>): List<Section> {
        val toc = tocEntries.ifEmpty { TableOfContents.fromSpine(chapters) }
        val unlisted = ChapterText.unlistedNamedPages(chapters, toc) // the same rule the sync uses for a chapter's pages
        val starts = (toc.map { it to true } + unlisted.map { TocEntry(it.label!!, it.index) to false })
            .sortedBy { it.first.chapterIndex } // stable: listed entries stay in their own order
        val words = chapters.associate { it.index to wordCount(it) }
        return starts.mapIndexed { i, (entry, listed) ->
            val until = starts.drop(i + 1).firstOrNull { it.first.chapterIndex > entry.chapterIndex }?.first?.chapterIndex
            val first = starts.indexOfFirst { it.first.chapterIndex == entry.chapterIndex } == i // two entries in one file: words go to the first
            val count = if (!first) 0 else words.filterKeys { it >= entry.chapterIndex && it < (until ?: Int.MAX_VALUE) }.values.sum()
            Section(entry, TextSection(entry.title, count, listed), until)
        }
    }

    /** Matches [audio] with [sections]: one [BookChapter] per audio chapter, with the pages it reads (or audio only). */
    fun chapters(audio: List<AudioChapter>, sections: List<Section>): List<BookChapter> {
        val matches = ChapterMatcher.match(audio, sections.map { it.section })
        return audio.mapIndexed { i, chapter ->
            val s = matches[i].textIndex?.let(sections::get)
            BookChapter(chapter.title, chapter.startMs, chapter.endMs, s?.entry?.chapterIndex, s?.entry?.title, s?.endPage)
        }
    }

    fun wordCount(chapter: Chapter): Int =
        chapter.blocks.sumOf { block -> block.textOrNull?.split(WHITESPACE)?.count { it.isNotEmpty() } ?: 0 }

    private val WHITESPACE = Regex("\\s+")
}
