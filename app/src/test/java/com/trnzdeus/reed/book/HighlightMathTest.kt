package com.trnzdeus.reed.book

import com.trnzdeus.reed.data.Highlight
import com.trnzdeus.reed.data.TextAnchor
import com.trnzdeus.reed.epub.Sentence
import com.trnzdeus.reed.epub.SentenceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Highlights as text places: where they are on the page, merging, what each row draws, taps. */
class HighlightMathTest {

    // Row 4: two sentences; row 5: one; row 6: a picture (no text); row 7: one sentence
    private val one = "Lift ate the pancake. "
    private val two = "Then she ate another."
    private val three = "Rysn smiled at that."
    private val four = "The storm laughed."
    private val rows = mapOf(
        4 to (one + two to listOf(Sentence(SentenceId(9, 0), 0, one.length), Sentence(SentenceId(9, 1), one.length, one.length + two.length))),
        5 to (three to listOf(Sentence(SentenceId(9, 2), 0, three.length))),
        7 to (four to listOf(Sentence(SentenceId(9, 3), 0, four.length))),
    )
    private val page = object : PageText {
        override fun place(id: SentenceId): Pair<Int, Int>? =
            rows.entries.firstNotNullOfOrNull { (row, v) -> v.second.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { row to it } }
        override fun sentences(row: Int) = rows[row]?.second
        override fun text(row: Int) = rows[row]?.first
    }

    private fun sel(r1: Int, o1: Int, r2: Int, o2: Int) = TextSelection(TextPoint(r1, o1), TextPoint(r2, o2))
    private fun saved(id: Long, s: TextSelection, note: String? = null) = Highlight(
        id, HighlightMath.startAnchor(s.start, page)!!, HighlightMath.endAnchor(s.end, page)!!, note, 1, 1,
    )

    @Test
    fun aSelectionBecomesTextPlacesAndBackExactly() {
        val s = sel(4, one.length + 5, 5, 4) // "she ate another." + "Rysn"
        val start = HighlightMath.startAnchor(s.start, page)!!
        val end = HighlightMath.endAnchor(s.end, page)!!
        assertEquals(TextAnchor(SentenceId(9, 1), 5), start)
        assertEquals(TextAnchor(SentenceId(9, 2), 4), end)
        assertEquals(s, HighlightMath.selectionOf(Highlight(1, start, end, null, 1, 1), page))
    }

    @Test
    fun anEndAtASentencesLastLetterStaysInThatSentence() {
        // "pancake." ends sentence 0; the end place is 0's length, not the start of sentence 1
        assertEquals(TextAnchor(SentenceId(9, 0), "Lift ate the pancake.".length),
            HighlightMath.endAnchor(TextPoint(4, "Lift ate the pancake.".length), page))
    }

    @Test
    fun touchingAndOverlappingHighlightsMergeAndKeepTheirNotes() {
        val a = saved(1, sel(4, 0, 4, 4), note = "Lift!") // "Lift"
        val b = saved(2, sel(4, 9, 4, 12)) // "the"
        val c = saved(3, sel(5, 0, 5, 4), note = "Rysn") // another paragraph
        // "ate" sits between "Lift" and "the" with only spaces around it: all three join; c is not touched
        val m = HighlightMath.merge(sel(4, 5, 4, 8), listOf(a, b, c), page)
        assertEquals(sel(4, 0, 4, 12), m.selection)
        assertEquals(listOf(1L, 2L), m.replaces.map { it.id })
        assertEquals("Lift!", m.note)
    }

    @Test
    fun acrossAParagraphBreakTheyTouchButNotOverOtherWordsOrAPicture() {
        val end = saved(1, sel(4, one.length, 4, one.length + two.length)) // the last sentence of row 4
        val start = saved(2, sel(5, 0, 5, 4)) // the first word of row 5
        val m = HighlightMath.merge(sel(5, 5, 5, 11), listOf(end, start), page) // "smiled"
        assertEquals("both: only a paragraph break between", sel(4, one.length, 5, 11), m.selection)
        assertTrue(HighlightMath.onlySpaceBetween(TextPoint(4, (one + two).length), TextPoint(5, 0), page))
        assertFalse("a picture between is not a space", HighlightMath.onlySpaceBetween(TextPoint(5, three.length), TextPoint(7, 0), page))
        val far = saved(3, sel(4, 0, 4, 4))
        assertEquals(emptyList<Highlight>(), HighlightMath.merge(sel(4, 9, 4, 12), listOf(far), page).replaces) // "ate" between
    }

    @Test
    fun eachRowDrawsItsPartAndTheDotGoesAtTheEnd() {
        val h = saved(7, sel(4, one.length, 5, 4), note = "two paragraphs")
        val marks = HighlightMath.rowMarks(listOf(h), page)
        assertEquals(listOf(RowMark(7, one.length, (one + two).length, dot = false)), marks[4])
        assertEquals(listOf(RowMark(7, 0, 4, dot = true)), marks[5])
        assertEquals(7L, HighlightMath.hit(marks, 5, 2))
        assertNull(HighlightMath.hit(marks, 5, 4))
        assertNull(HighlightMath.hit(marks, 4, 2))
    }

    @Test
    fun aHighlightWhosePageIsntLoadedIsSimplyNotDrawn() {
        val elsewhere = Highlight(1, TextAnchor(SentenceId(30, 0), 0), TextAnchor(SentenceId(30, 0), 5), null, 1, 1)
        assertNull(HighlightMath.selectionOf(elsewhere, page))
        assertEquals(emptyMap<Int, List<RowMark>>(), HighlightMath.rowMarks(listOf(elsewhere), page))
    }
}
