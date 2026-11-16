package com.trnzdeus.reed.epub

/**
 * One line of the chapter list.
 * @param chapterIndex the spine item it opens (the "chapter" part of a [SentenceId])
 * @param depth 0 for top-level entries, 1 for entries nested one level inside (e.g. chapters inside a part), …
 * @param anchor the place inside the file the entry links to ("chapter1.xhtml#part2" → "part2"); null = the file's start.
 *   Step 41e: several chapters can live in one file, so a chapter starts at its anchor ([Chapter.anchors]).
 */
data class TocEntry(val title: String, val chapterIndex: Int, val depth: Int = 0, val anchor: String? = null)

object TableOfContents {

    /**
     * A chapter list for books without a table of contents: one entry per spine item that has text,
     * named by its title or first heading, else "Section 1", "Section 2", …
     */
    fun fromSpine(chapters: List<Chapter>, sectionName: (number: Int) -> String = { "Section $it" }): List<TocEntry> {
        val withText = chapters.filter { chapter -> chapter.blocks.any { it.sentencesOrEmpty.isNotEmpty() } }
        return withText.mapIndexed { n, chapter ->
            val heading = chapter.blocks.firstOrNull { it is Block.Heading }?.textOrNull
            TocEntry(chapter.title ?: heading ?: sectionName(n + 1), chapter.index)
        }
    }

    /** The entry for the chapter being read: the last entry at or before [chapterIndex] (null before the first one). */
    fun current(entries: List<TocEntry>, chapterIndex: Int): TocEntry? =
        entries.lastOrNull { it.chapterIndex <= chapterIndex }
}

object BookProgress {

    /**
     * How far through the book [at] is, from 0 (the very first sentence) towards 1, counted in sentences.
     * [sentenceCounts] = number of sentences in each chapter, in spine order.
     */
    fun fraction(sentenceCounts: List<Int>, at: SentenceId): Float {
        val total = sentenceCounts.sum()
        if (total == 0) return 0f
        val before = sentenceCounts.take(at.chapter.coerceIn(0, sentenceCounts.size)).sum() + at.sentence
        return (before.toFloat() / total).coerceIn(0f, 1f)
    }
}
