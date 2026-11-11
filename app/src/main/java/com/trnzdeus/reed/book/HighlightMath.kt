package com.trnzdeus.reed.book

import com.trnzdeus.reed.data.Highlight
import com.trnzdeus.reed.data.TextAnchor
import com.trnzdeus.reed.epub.Sentence
import com.trnzdeus.reed.epub.SentenceId

/** What the highlight maths needs to know about the page: each row's text and sentences, and where each sentence is. */
interface PageText {
    /** Row and sentence number in that row of sentence [id] (null if that page isn't loaded). */
    fun place(id: SentenceId): Pair<Int, Int>?
    fun sentences(row: Int): List<Sentence>?
    fun text(row: Int): String?
}

/** The part of row [row] that highlight [id] covers ([start] until [end]); [dot] = its note's dot goes after [end]. */
data class RowMark(val id: Long, val start: Int, val end: Int, val dot: Boolean)

/** A highlight to save: the selection it covers, and the highlights it swallows (they touch or overlap it). */
data class MergedHighlight(val selection: TextSelection, val replaces: List<Highlight>, val note: String?)

/**
 * Highlights on the page (pure, so it's tested on the Mac). A highlight is saved as TEXT places (a sentence and a
 * character offset in it), and only turned into a place in a row when it's drawn, so a text-size change or a re-flow
 * can't move it to other words.
 */
object HighlightMath {

    /** Where [anchor] is on the page now (row, offset in the row's text); null if its page isn't loaded. */
    fun point(anchor: TextAnchor, page: PageText): TextPoint? {
        val (row, k) = page.place(anchor.sentence) ?: return null
        val s = page.sentences(row)?.getOrNull(k) ?: return null
        val length = page.text(row)?.length ?: return null
        return TextPoint(row, (s.start + anchor.offset).coerceIn(0, length))
    }

    /** The text place of a selection's start: the sentence it falls in, and how far into it. */
    fun startAnchor(p: TextPoint, page: PageText): TextAnchor? {
        val sentences = page.sentences(p.row)?.takeIf { it.isNotEmpty() } ?: return null
        val s = sentences.lastOrNull { it.start <= p.offset } ?: sentences.first()
        return TextAnchor(s.id, (p.offset - s.start).coerceAtLeast(0))
    }

    /** The text place of a selection's end (not included): the sentence holding the last selected character. */
    fun endAnchor(p: TextPoint, page: PageText): TextAnchor? {
        val sentences = page.sentences(p.row)?.takeIf { it.isNotEmpty() } ?: return null
        val s = sentences.lastOrNull { it.start <= p.offset - 1 } ?: sentences.first()
        return TextAnchor(s.id, (p.offset - s.start).coerceAtLeast(0))
    }

    /** Where highlight [h] is on the page now, or null if either end's page isn't loaded. */
    fun selectionOf(h: Highlight, page: PageText): TextSelection? {
        val a = point(h.start, page) ?: return null
        val b = point(h.end, page) ?: return null
        return if (b > a) TextSelection(a, b) else null
    }

    /** True when only spaces and paragraph breaks lie between [a] and [b] ([a] ≤ [b]); a picture between counts as text. */
    fun onlySpaceBetween(a: TextPoint, b: TextPoint, page: PageText): Boolean {
        if (b <= a) return true
        for (row in a.row..b.row) {
            val text = page.text(row) ?: return false
            val from = if (row == a.row) a.offset else 0
            val to = if (row == b.row) b.offset else text.length
            for (i in from.coerceIn(0, text.length) until to.coerceIn(0, text.length)) if (!text[i].isWhitespace()) return false
        }
        return true
    }

    /**
     * Highlighting [selection]: it swallows every existing highlight that overlaps it or touches it (only spaces or a
     * paragraph break between), again and again as it grows. Their notes are kept, joined with a blank line.
     */
    fun merge(selection: TextSelection, existing: List<Highlight>, page: PageText): MergedHighlight {
        var range = selection
        val swallowed = mutableListOf<Highlight>()
        val left = existing.mapNotNull { h -> selectionOf(h, page)?.let { h to it } }.toMutableList()
        var grew = true
        while (grew) {
            grew = false
            val iterator = left.iterator()
            while (iterator.hasNext()) {
                val (h, s) = iterator.next()
                val touches = when {
                    s.end < range.start -> onlySpaceBetween(s.end, range.start, page)
                    range.end < s.start -> onlySpaceBetween(range.end, s.start, page)
                    else -> true // they overlap or meet
                }
                if (touches) {
                    range = TextSelection(minOf(range.start, s.start), maxOf(range.end, s.end))
                    swallowed += h
                    iterator.remove()
                    grew = true
                }
            }
        }
        val notes = swallowed.sortedBy { it.start }.mapNotNull { it.note?.takeIf(String::isNotBlank) }
        return MergedHighlight(range, swallowed.sortedBy { it.start }, notes.takeIf { it.isNotEmpty() }?.joinToString("\n\n"))
    }

    /** What each row draws: the part of it each highlight covers, and where a note's dot goes. */
    fun rowMarks(highlights: List<Highlight>, page: PageText): Map<Int, List<RowMark>> {
        val marks = HashMap<Int, MutableList<RowMark>>()
        for (h in highlights) {
            val s = selectionOf(h, page) ?: continue
            for (row in s.start.row..s.end.row) {
                val length = page.text(row)?.length ?: continue
                val range = s.rangeIn(row, length) ?: continue
                val dot = row == s.end.row && !h.note.isNullOrBlank()
                marks.getOrPut(row) { mutableListOf() } += RowMark(h.id, range.first, range.last + 1, dot)
            }
        }
        return marks
    }

    /** The highlight a tap at [offset] of row [row] lands on, if any. */
    fun hit(marks: Map<Int, List<RowMark>>, row: Int, offset: Int): Long? =
        marks[row]?.firstOrNull { offset >= it.start && offset < it.end }?.id
}
