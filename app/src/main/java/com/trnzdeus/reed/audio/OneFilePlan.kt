package com.trnzdeus.reed.audio

import com.trnzdeus.reed.epub.Block
import com.trnzdeus.reed.epub.Chapter
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.epub.sentencesOrEmpty
import com.trnzdeus.reed.sync.chapters.ChapterPattern
import com.trnzdeus.reed.sync.chapters.SingleFileChapters

/**
 * Step 41i: the read-aloud sections of a book with ONE audio file and no markers, and first guesses for where they
 * start. Pure (no Android), so the Mac tests run exactly what the phone runs.
 *
 * 1. The candidates: [SingleFileChapters.narrated] (title pages, contents, copyright, "Also by"… left out, as before).
 * 2. Front and back matter among them is **optional** ([isFrontOrBackMatter]): a narrator may read it or skip it.
 * 3. With a silence map, [ChapterPattern] fits the pattern of chapter lengths to the long pauses, at the narrator's own
 *    pace, and decides which optional sections are read. Skipped ones get no audio, like any unread page.
 *    Without a silence map (not an MP3), every candidate counts, as before Step 41i.
 */
object OneFilePlan {

    /** [sections]: the read-aloud ones in order; [priors]: boundary index → first guess (ms); [skipped]: optional ones left out. */
    class Plan(
        val sections: List<BookSections.Section>,
        val priors: Map<Int, Long>,
        val skipped: List<BookSections.Section>,
        val fit: ChapterPattern.Fit?,
        val optional: List<BookSections.Section>,
    )

    fun of(chapters: List<Chapter>, all: List<BookSections.Section>, bookTitle: String?, quiet: List<LongRange>, totalMs: Long): Plan {
        val candidates = SingleFileChapters.narrated(all.map { it.section }, bookTitle).map(all::get)
        val optional = isFrontOrBackMatter(chapters, candidates)
        val fit = ChapterPattern.match(candidates.mapIndexed { k, s -> ChapterPattern.Section(s.section.words, optional[k]) }, quiet, totalMs)
            ?: return Plan(candidates, emptyMap(), emptyList(), null, candidates.filterIndexed { k, _ -> optional[k] })
        val keep = candidates.indices.filter { fit.read[it] }
        // Boundary b = where read section b starts; the last one = where the reading ends
        // Only boundaries on a pause of the silence map are firm first guesses; the rest are found as before, leaning on them
        val priors = buildMap {
            keep.forEachIndexed { b, k -> if (fit.onPause[k]) put(b, fit.starts[k]) }
            if (fit.onPause[candidates.size]) put(keep.size, fit.starts[candidates.size])
        }
        return Plan(keep.map(candidates::get), priors, candidates.filterIndexed { k, _ -> !fit.read[k] }, fit,
            candidates.filterIndexed { k, _ -> optional[k] })
    }

    /**
     * Which of [sections] are front or back matter (each: may be read or not):
     * - **by name:** its contents entry, its own name, or a heading or picture caption near its start says preface,
     *   introduction, foreword, dedication, acknowledgements, notes, appendix, afterword… (Pride and Prejudice's preface
     *   heading is a picture whose alt text is "PREFACE.");
     * - **by place:** it comes before the first section named like a chapter, or after the last one.
     */
    fun isFrontOrBackMatter(chapters: List<Chapter>, sections: List<BookSections.Section>): List<Boolean> {
        val chapterLike = sections.indices.filter { BookSections.looksLikeChapter(sections[it].entry.title) || BookSections.looksLikeChapter(sections[it].name) }
        // "By place" only in a book whose chapters are named like chapters (Jekyll's "STORY OF THE DOOR" alone isn't that)
        val first = chapterLike.firstOrNull()?.takeIf { chapterLike.size >= MIN_CHAPTER_LIKE }
        val last = chapterLike.lastOrNull()
        val byIndex = chapters.associateBy { it.index }
        return sections.mapIndexed { k, s ->
            val byPlace = first != null && (k < first || k > last!!)
            val near = firstWords(byIndex[s.range.start.chapter], s.range.start)
            byPlace || (k !in chapterLike && (FRONT_OR_BACK.containsMatchIn(s.entry.title) || FRONT_OR_BACK.containsMatchIn(s.name) ||
                near.any { FRONT_OR_BACK.containsMatchIn(it) }))
        }
    }

    /** The headings and picture captions among the first few blocks from [start]. */
    private fun firstWords(chapter: Chapter?, start: SentenceId): List<String> {
        val blocks = chapter?.blocks.orEmpty()
        var sentence = 0
        val out = ArrayList<String>()
        var seen = 0
        for (b in blocks) {
            if (sentence >= start.sentence) {
                when (b) {
                    is Block.Heading -> out += b.text
                    is Block.Image -> out += b.alt
                    else -> {}
                }
                if (++seen >= LOOK_AT_BLOCKS) break
            }
            sentence += b.sentencesOrEmpty.size
        }
        return out
    }

    private const val LOOK_AT_BLOCKS = 6
    private const val MIN_CHAPTER_LIKE = 3

    private val FRONT_OR_BACK = Regex(
        """(?i)\b(preface|introduction|foreword|dedication|acknowledg(e)?ments?|notes|appendix|afterword|glossary|""" +
            """about the author|list of illustrations|illustrations|translator'?s note|editor'?s note|bibliography|epigraph)\b""",
    )
}
