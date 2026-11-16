package com.trnzdeus.reed.audio

import com.trnzdeus.reed.audio.sync.ChapterText
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.TextRange
import com.trnzdeus.reed.epub.Block
import com.trnzdeus.reed.epub.Chapter
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.epub.TableOfContents
import com.trnzdeus.reed.epub.TocEntry
import com.trnzdeus.reed.epub.sentencesOrEmpty
import com.trnzdeus.reed.epub.textOrNull
import com.trnzdeus.reed.sync.chapters.AudioChapter
import com.trnzdeus.reed.sync.chapters.ChapterMatcher
import com.trnzdeus.reed.sync.chapters.TextSection

/**
 * The book's chapters as the chapter matcher, the sync and the Chapters panel see them, and the matched chapters to save.
 * Pure (no Android), so it's tested on the Mac with real EPUB files.
 *
 * Step 41e: a chapter is a **section**: a range of sentences from one table-of-contents entry to the next. An EPUB is
 * made of files (its "spine"), and a file can hold several chapters (A Christmas Carol: staves 1–4 in one file), one
 * chapter, or part of one (a chapter split over two files). Sentence IDs don't change; a section is just a range of them.
 */
object BookSections {

    /**
     * One section with the words it covers.
     * @param range its sentences (from its start, up to where the next section starts)
     */
    class Section(val entry: TocEntry, val section: TextSection, val range: TextRange) {
        /** The first file (spine index) after its text, if it ends at a file's start; else the file it ends in. Null = the book's end. */
        val endPage: Int? get() = range.end?.chapter
    }

    /**
     * The book's sections, in reading order:
     * 1. **A table of contents:** each entry starts a section at the place it links to (its anchor inside the file, or
     *    the file's start). An entry nested under another (depth > 0) whose name doesn't look like a chapter
     *    ("MARLEY'S GHOST.", a picture caption under "STAVE ONE.") stays part of the section before it.
     * 2. **No table of contents:** a file with two or more chapter-like headings ("Chapter …", "Stave …", a number…) is
     *    split at them; every other file with text is a section of its own (named by its title or first heading).
     * 3. Pages the contents leave out but that have a name of their own (PageLabel: Dawnshard's Dedication) are sections
     *    too, so they're never mixed into another chapter's text.
     *
     * For a book whose contents link to whole files, this is exactly what it was before Step 41e (whole files).
     */
    fun of(chapters: List<Chapter>, tocEntries: List<TocEntry>): List<Section> {
        val byIndex = chapters.associateBy { it.index }
        val toc = tocEntries.ifEmpty { headingEntries(chapters) }
        fun at(entry: TocEntry): SentenceId {
            val anchor = entry.anchor?.let { a ->
                if (a.startsWith(SENTENCE_ANCHOR)) a.removePrefix(SENTENCE_ANCHOR).toIntOrNull() else byIndex[entry.chapterIndex]?.anchors?.get(a)
            } ?: 0 // unknown anchor: the file's start
            return SentenceId(entry.chapterIndex, anchor)
        }
        val listed = toc.filterIndexed { i, entry -> i == 0 || entry.depth == 0 || looksLikeChapter(entry.title) || !nestedUnderPrevious(toc, i) }
        val unlisted = ChapterText.unlistedNamedPages(chapters, toc).map { TocEntry(it.label!!, it.index) }
        val starts = (listed.map { Triple(it, at(it), true) } + unlisted.map { Triple(it, SentenceId(it.chapterIndex, 0), false) })
            .sortedBy { it.second } // stable: entries at the same place stay in their own order
        val gutenbergEnd = gutenbergEnd(chapters)
        return starts.mapIndexed { i, (entry, start, isListed) ->
            val sameAsEarlier = starts.take(i).any { it.second == start } // two entries at one place: the text goes to the first
            var end = starts.drop(i + 1).firstOrNull { it.second > start }?.second
            // No narrator reads past Project Gutenberg's "*** END OF …" line: a section running over it stops there
            if (gutenbergEnd != null && start < gutenbergEnd && (end == null || end > gutenbergEnd)) end = gutenbergEnd
            val range = if (sameAsEarlier) TextRange(start, start) else TextRange(start, end)
            Section(entry, TextSection(entry.title, if (sameAsEarlier) 0 else wordCount(chapters, range), isListed, range.wholeFiles), range)
        }
    }

    /** The first sentence of Project Gutenberg's "*** END OF THE PROJECT GUTENBERG EBOOK …" line, if the book has one. */
    private fun gutenbergEnd(chapters: List<Chapter>): SentenceId? = chapters.firstNotNullOfOrNull { chapter ->
        chapter.blocks.firstOrNull { GUTENBERG_END.containsMatchIn(it.textOrNull.orEmpty()) }?.sentencesOrEmpty?.firstOrNull()?.id
    }

    /** Is entry [i] nested under an earlier entry (a deeper level than some entry before it)? */
    private fun nestedUnderPrevious(toc: List<TocEntry>, i: Int): Boolean = toc.take(i).any { it.depth < toc[i].depth }

    /**
     * Without a table of contents: one entry per file with text (as [TableOfContents.fromSpine]), except that a file with
     * two or more chapter-like headings at its first heading's level gets one entry per such heading (Step 41e).
     */
    fun headingEntries(chapters: List<Chapter>): List<TocEntry> {
        val perFile = TableOfContents.fromSpine(chapters)
        return perFile.flatMap { entry ->
            val chapter = chapters.firstOrNull { it.index == entry.chapterIndex } ?: return@flatMap listOf(entry)
            val headings = mutableListOf<Pair<Block.Heading, Int>>() // heading, its first sentence
            var sentence = 0
            for (block in chapter.blocks) {
                if (block is Block.Heading) headings += block to sentence
                sentence += block.sentencesOrEmpty.size
            }
            val level = headings.firstOrNull()?.first?.level
            val chapterLike = headings.filter { (h, _) -> h.level == level && looksLikeChapter(h.text) }
            if (chapterLike.size < 2) return@flatMap listOf(entry)
            // Anything before the first chapter heading is a section of its own, named by its first words
            val first = chapterLike.first().second
            val leadName = chapter.blocks.firstNotNullOfOrNull { it.textOrNull }?.take(60) ?: entry.title
            val lead = if (first > 0) listOf(TocEntry(leadName, chapter.index)) else emptyList()
            lead + chapterLike.map { (h, s) -> TocEntry(h.text, chapter.index, anchor = "$SENTENCE_ANCHOR$s") }
        }
    }

    /** A heading-split entry points straight at a sentence number (no element id): "#reed-sentence-12". */
    const val SENTENCE_ANCHOR = "reed-sentence-"

    private val CHAPTER_LIKE = Regex(
        """^\s*(chapter|stave|book|part|letter|story|canto|act|volume|section|prologue|epilogue|interlude|\d+\b|[ivxlcdm]+\b[.:]?(\s|$))""",
        RegexOption.IGNORE_CASE,
    )

    /** Does [title] look like a chapter's own name ("Chapter 3", "STAVE ONE.", "12", "XIV.", "Prologue")? */
    fun looksLikeChapter(title: String): Boolean = CHAPTER_LIKE.containsMatchIn(title.trim())

    /** Matches [audio] with [sections]: one [BookChapter] per audio chapter, with the text it reads (or audio only). */
    fun chapters(audio: List<AudioChapter>, sections: List<Section>): List<BookChapter> {
        val matches = ChapterMatcher.match(audio, sections.map { it.section })
        return audio.mapIndexed { i, chapter ->
            val s = matches[i].textIndex?.let(sections::get)
            if (s == null) BookChapter(chapter.title, chapter.startMs, chapter.endMs) else bookChapter(chapter.title, chapter.startMs, chapter.endMs, s)
        }
    }

    /** The saved form of an audio chapter that reads section [s]. */
    fun bookChapter(audioTitle: String?, startMs: Long, endMs: Long, s: Section, startFound: Boolean = true) = BookChapter(
        audioTitle, startMs, endMs, s.range.start.chapter, s.entry.title, s.range.end?.chapter, startFound,
        startSentence = s.range.start.sentence, endSentence = s.range.end?.sentence?.takeIf { it != 0 },
    )

    /**
     * The words of [chapter] that can be read aloud. Project Gutenberg's own notice is left out (Step 39c): every
     * Gutenberg book puts its text between a "*** START OF THE PROJECT GUTENBERG EBOOK …" line and an "*** END OF …"
     * line, with the licence and release notes outside them, which no narrator reads. So a licence page counts 0 words
     * and a header page only its title and contents.
     */
    fun wordCount(chapter: Chapter): Int = wordCount(listOf(chapter), TextRange.ofPages(chapter.index, chapter.index + 1))

    /** The read-aloud words of the sentences in [range] (Gutenberg's notice left out, as [wordCount] for one file). */
    fun wordCount(chapters: List<Chapter>, range: TextRange): Int = chapters.filter { it.index in range.pages }.sumOf { chapter ->
        val texts = chapter.blocks.map { it.textOrNull.orEmpty() }
        val start = texts.indexOfFirst { GUTENBERG_START.containsMatchIn(it) }
        val end = texts.indexOfFirst { GUTENBERG_END.containsMatchIn(it) }.takeIf { it >= 0 } ?: texts.size
        chapter.blocks.withIndex().filter { (b, _) -> b in (start + 1) until end }.sumOf { (_, block) ->
            val text = block.textOrNull.orEmpty()
            val sentences = block.sentencesOrEmpty
            val inside = sentences.filter { it.id in range }
            // A block wholly inside: its whole text (as before Step 41e); a block cut by a section's start or end: its sentences
            if (inside.size == sentences.size) words(text) else inside.sumOf { words(text.substring(it.start, it.end)) }
        }
    }

    private fun words(text: String) = text.split(WHITESPACE).count { it.isNotEmpty() }

    private val WHITESPACE = Regex("\\s+")
    private val GUTENBERG_START = Regex("""^\s*\*{3}\s*START OF (THE|THIS) PROJECT GUTENBERG""", RegexOption.IGNORE_CASE)
    private val GUTENBERG_END = Regex("""^\s*\*{3}\s*END OF (THE|THIS) PROJECT GUTENBERG""", RegexOption.IGNORE_CASE)
}
