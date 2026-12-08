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
    class Section(
        val entry: TocEntry,
        val section: TextSection,
        val range: TextRange,
        /** Step 41h: the name shown (Chapters panel, top bar): from the chapter's own heading, see [nameOf]. */
        val name: String = entry.title,
    ) {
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
     * 4. Step 52d: **a run of chapters nested under a title page** (Just So Stories: all 12 stories one level under the
     *    decorated title page "JVST SO STORIES") are sections of their own, see [nestedRuns]. [nestedRuns] = false gives
     *    the rule before 52d (only used to tell whether a saved book's sections changed).
     *
     * 5. RW4: **a title drawn as a picture** (`<h1><img alt="I-1. …"/></h1>`, Rhythm of War's interludes) counts as a
     *    heading named by its alt text in [nestedRuns], wherever no heading of text opens the entry (names unchanged).
     *    [pictureHeadings] = false gives the rule before RW4 (finder 8; only used to tell whether a saved book's sections
     *    changed).
     *
     * For a book whose contents link to whole files, this is exactly what it was before Step 41e (whole files).
     */
    fun of(chapters: List<Chapter>, tocEntries: List<TocEntry>, nestedRuns: Boolean = true, pictureHeadings: Boolean = true): List<Section> {
        val byIndex = chapters.associateBy { it.index }
        val toc = tocEntries.ifEmpty { headingEntries(chapters) }
        fun at(entry: TocEntry): SentenceId {
            val anchor = entry.anchor?.let { a ->
                if (a.startsWith(SENTENCE_ANCHOR)) a.removePrefix(SENTENCE_ANCHOR).toIntOrNull() else byIndex[entry.chapterIndex]?.anchors?.get(a)
            } ?: 0 // unknown anchor: the file's start
            return SentenceId(entry.chapterIndex, anchor)
        }
        val promoted = if (nestedRuns) nestedRuns(chapters, toc, ::at, pictureHeadings) else emptySet()
        val listed = toc.filterIndexed { i, entry ->
            i in promoted || !(nestedRuns && pageNumber(entry.title)) &&
                (i == 0 || entry.depth == 0 || looksLikeChapter(entry.title) || !nestedUnderPrevious(toc, i))
        }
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
            // The matcher keeps the contents label as it is (its title rules were judged on it); only the shown name changes
            Section(entry, TextSection(entry.title, if (sameAsEarlier) 0 else wordCount(chapters, range), isListed, range.wholeFiles), range,
                nameOf(byIndex[start.chapter], start, entry.title))
        }
    }

    /**
     * Step 41h: a section's name from its own heading, not from the contents link's text (which can carry a picture
     * caption that only sits next to it: "I hope Mr. Bingley will like it. CHAPTER II." → "Chapter II").
     * - The first heading at the section's start (pictures before it don't matter), without its captions, plus a
     *   subtitle heading straight after it ("STAVE ONE." + "MARLEY'S GHOST." → "Stave One: Marley's Ghost").
     * - Tidied by [tidyName]. No heading where the section starts: the contents label, tidied the same way.
     * - RW4: a title drawn as a picture is NOT used for the name (only for which entries are sections, [nestedRuns]):
     *   its alt text is often in capitals ("3. THE FOURTH BRIDGE") and tidied worse than the contents label, which
     *   already holds the same words wherever the picture would count.
     */
    fun nameOf(chapter: Chapter?, start: SentenceId, label: String): String {
        val blocks = chapter?.blocks.orEmpty()
        val after = blocks.drop(firstTextAt(blocks, start)).filter { it !is Block.Image && it != Block.SceneBreak }
        val heading = after.firstOrNull() as? Block.Heading ?: return tidyName(label)
        val base = (heading.name ?: heading.text).trim()
        // Only a heading the contents label is made of (the label = the heading plus text next to it, like a caption);
        // otherwise the label stays (Dawnshard's "Title Page" isn't renamed after the book title on that page)
        if (letters(base).isEmpty() || letters(base) !in letters(label)) return tidyName(label)
        // A subtitle only after a chapter's own label ("STAVE ONE." + "MARLEY'S GHOST."), never on a title page
        val sub = (after.getOrNull(1) as? Block.Heading)
            ?.takeIf { looksLikeChapter(base) && base.split(' ').size <= 4 && it.level >= heading.level }
            ?.let { (it.name ?: it.text).trim() }
            ?.takeIf { !looksLikeChapter(it) && it.length <= 80 }
        return if (sub != null) "${tidyName(base)}: ${tidyName(sub)}" else tidyName(base)
    }

    /** Just the letters and digits, in lower case: "“On the Stairs.” CHAPTERXXVII." → "onthestairschapterxxvii". */
    private fun letters(text: String) = text.filter(Char::isLetterOrDigit).lowercase()

    private val LABELS = setOf("chapter", "stave", "book", "part", "letter", "volume", "act", "canto", "section")
    private val SMALL = setOf("a", "an", "and", "as", "at", "by", "for", "in", "of", "on", "or", "the", "to", "with")
    private val ROMAN = Regex("^M{0,3}(CM|CD|D?C{0,3})(XC|XL|L?X{0,3})(IX|IV|V?I{0,3})$")

    /**
     * A name as shown: one line, no full stop at the end, a label stuck to its number split ("CHAPTERXXVII" →
     * "CHAPTER XXVII"), and ALL CAPITALS in title case ("STORY OF THE DOOR" → "Story of the Door"), keeping a roman
     * numeral after a label ("Chapter XIV"). Names in mixed case are kept as the book has them.
     */
    fun tidyName(raw: String): String {
        var t = raw.replace(Regex("\\s+"), " ").trim().trimEnd('.', ' ')
        t = t.replace(Regex("(?i)^(${LABELS.joinToString("|")})(?=[ivxlcdm]+$|\\d)"), "$1 ")
        val letters = t.filter(Char::isLetter)
        if (letters.length < 2 || letters.any(Char::isLowerCase)) return t
        val words = t.split(' ')
        return words.mapIndexed { i, w ->
            val bare = w.trim { !it.isLetterOrDigit() }
            val afterLabel = i > 0 && words[i - 1].trim { !it.isLetter() }.lowercase() in LABELS
            when {
                bare.isEmpty() -> w
                (afterLabel || words.size == 1) && ROMAN.matches(bare) -> w
                i > 0 && bare.lowercase() in SMALL && !words[i - 1].endsWith(":") -> w.lowercase()
                else -> {
                    val lower = w.lowercase()
                    val k = lower.indexOfFirst(Char::isLetter)
                    if (k < 0) lower else lower.substring(0, k) + lower[k].uppercaseChar() + lower.substring(k + 1)
                }
            }
        }.joinToString(" ")
    }

    /** The first sentence of Project Gutenberg's "*** END OF THE PROJECT GUTENBERG EBOOK …" line, if the book has one. */
    private fun gutenbergEnd(chapters: List<Chapter>): SentenceId? = chapters.firstNotNullOfOrNull { chapter ->
        chapter.blocks.firstOrNull { GUTENBERG_END.containsMatchIn(it.textOrNull.orEmpty()) }?.sentencesOrEmpty?.firstOrNull()?.id
    }

    /**
     * Step 52d: the contents entries (by index in [toc]) that are nested under another entry but are chapters all the
     * same. A run of entries one level under the same parent counts when:
     * - at least [MIN_RUN] of them start at a heading of their own (the heading's words are the entry's label, as
     *   [nameOf] checks), not counting page numbers ("[12]", "p. 12", "Page 12": a "Pages" list is never chapters);
     * - and the parent's own text, before its first nested entry, is short (at most [MAX_PARENT_WORDS] read-aloud words:
     *   a title page or a part title, not a chapter).
     * Only the entries that start at their own heading become sections. Captions and subtitles nested under a chapter
     * stay inside it: they don't start at a heading named like them (a caption) or come alone (a stave's subtitle), and a
     * chapter has more than a few hundred words before its first picture.
     */
    private fun nestedRuns(chapters: List<Chapter>, toc: List<TocEntry>, at: (TocEntry) -> SentenceId, pictureHeadings: Boolean): Set<Int> {
        val byIndex = chapters.associateBy { it.index }
        val parentOf = toc.indices.associateWith { i -> (i - 1 downTo 0).firstOrNull { toc[it].depth < toc[i].depth } }
        val out = mutableSetOf<Int>()
        for ((parent, run) in toc.indices.filter { parentOf[it] != null }.groupBy { parentOf.getValue(it)!! }) {
            val sameLevel = run.filter { toc[it].depth == toc[parent].depth + 1 }
            val headed = sameLevel.filter { i ->
                val start = at(toc[i])
                !pageNumber(toc[i].title) && headingNamed(byIndex[start.chapter], start, toc[i].title, pictureHeadings)
            }
            if (headed.size < MIN_RUN) continue
            val parentStart = at(toc[parent])
            val firstChild = at(toc[sameLevel.first()])
            val own = if (firstChild <= parentStart) 0 else wordCount(chapters, TextRange(parentStart, firstChild))
            if (own <= MAX_PARENT_WORDS) out += headed
        }
        return out
    }

    /** Step 52d: a run needs this many nested chapters (two could be a chapter's pair of subtitles). */
    private const val MIN_RUN = 3

    /** Step 52d: the most read-aloud words a parent may have before its nested chapters (a title page, a part title). */
    private const val MAX_PARENT_WORDS = 300

    private val PAGE_NUMBER = Regex("""^\s*(\[\s*\d+\s*]|(p\.|page)\s*\d+)\s*$""", RegexOption.IGNORE_CASE)

    /** Step 52d: a contents entry that is only a printed page number ("[12]", "p. 12", "Page 12"). */
    fun pageNumber(title: String): Boolean = PAGE_NUMBER.matches(title)

    /**
     * Does [chapter]'s text at [start] open with a heading whose words are [label]'s (pictures before it don't matter)?
     * RW4: with no heading of text there, a title drawn as a picture just before the text counts by its alt text.
     */
    private fun headingNamed(chapter: Chapter?, start: SentenceId, label: String, pictureHeadings: Boolean): Boolean {
        val blocks = chapter?.blocks.orEmpty()
        val heading = headingAt(blocks, start)
        val name = when {
            heading != null -> heading.name ?: heading.text
            pictureHeadings -> pictureHeadingAt(blocks, start) ?: return false
            else -> return false
        }
        val base = letters(name)
        return base.isNotEmpty() && base in letters(label)
    }

    /** The index of the first block with text at or after [start] (blocks.size if none). */
    private fun firstTextAt(blocks: List<Block>, start: SentenceId): Int {
        var sentence = 0
        for ((i, b) in blocks.withIndex()) {
            if (sentence >= start.sentence && b.sentencesOrEmpty.isNotEmpty()) return i
            sentence += b.sentencesOrEmpty.size
        }
        return blocks.size
    }

    /** The first heading at [start], when nothing but pictures and scene breaks comes before it. */
    private fun headingAt(blocks: List<Block>, start: SentenceId): Block.Heading? =
        blocks.drop(firstTextAt(blocks, start)).firstOrNull { it !is Block.Image && it != Block.SceneBreak } as? Block.Heading

    /**
     * RW4: the alt text of a title drawn as a picture (a picture inside a heading, with letters in its alt text) between
     * the text before [start] and the text at it; the last such picture if there are several. Null if there's none.
     */
    private fun pictureHeadingAt(blocks: List<Block>, start: SentenceId): String? {
        val first = firstTextAt(blocks, start)
        val before = (first - 1 downTo 0).firstOrNull { blocks[it].sentencesOrEmpty.isNotEmpty() } ?: -1
        return blocks.subList(before + 1, first).filterIsInstance<Block.Image>()
            .lastOrNull { it.heading != null && letters(it.alt).isNotEmpty() }?.alt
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
    fun chapters(
        audio: List<AudioChapter>,
        sections: List<Section>,
        /** R3: what the listening check heard at each audio chapter's opening (empty = not heard yet). */
        heard: List<com.trnzdeus.reed.sync.chapters.OpeningCheck.Verdict?> = emptyList(),
    ): List<BookChapter> {
        val matches = ChapterMatcher.match(audio, sections.map { it.section }, heard)
        return audio.mapIndexed { i, chapter ->
            val s = matches[i].textIndex?.let(sections::get)
            if (s == null) BookChapter(chapter.title, chapter.startMs, chapter.endMs) else bookChapter(chapter.title, chapter.startMs, chapter.endMs, s)
        }
    }

    /** The saved form of an audio chapter that reads section [s]. */
    fun bookChapter(audioTitle: String?, startMs: Long, endMs: Long, s: Section, startFound: Boolean = true) = BookChapter(
        audioTitle, startMs, endMs, s.range.start.chapter, s.name, s.range.end?.chapter, startFound,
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
