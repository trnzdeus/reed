package com.trnzdeus.reed.book

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Selecting whole words: under the finger, while dragging a handle, across paragraphs. */
class SelectionMathTest {

    private val first = "Lift didn't see the self-aware storm, \"at all\"."
    private val second = "Then Rysn smiled."
    private val texts = mapOf(4 to first, 5 to second)
    private fun word(r: IntRange) = first.substring(r.first, r.last + 1)

    @Test
    fun aLongPressPicksTheWholeWordUnderTheFinger() {
        assertEquals("Lift", word(SelectionMath.wordAt(first, 2)!!))
        assertEquals("didn't", word(SelectionMath.wordAt(first, 9)!!))
        assertEquals("self-aware", word(SelectionMath.wordAt(first, 20)!!))
    }

    @Test
    fun onASpaceOrAMarkItPicksTheNearestWord() {
        assertEquals("Lift", word(SelectionMath.wordAt(first, 4)!!)) // the space just after "Lift"
        assertEquals("at", word(SelectionMath.wordAt(first, first.indexOf("\"at"))!!)) // the quote mark: "at" is nearer
        assertEquals("all", word(SelectionMath.wordAt(first, first.length - 1)!!))
        assertNull(SelectionMath.wordAt("  — ", 1))
        assertNull(SelectionMath.wordAt("", 0))
    }

    @Test
    fun draggingTheEndSnapsToTheEndOfAWordAndCanCrossIntoTheNextParagraph() {
        val s = SelectionMath.select(4, first, 1)!!
        val longer = SelectionMath.drag(s, SelectionEnd.END, TextPoint(4, first.indexOf("see") + 1), texts::get)
        assertEquals(TextPoint(4, first.indexOf("see") + 3), longer.end)
        val across = SelectionMath.drag(longer, SelectionEnd.END, TextPoint(5, 6), texts::get)
        assertEquals(TextPoint(5, 9), across.end) // "Then Rysn|"
        assertEquals(0 until 9, across.rangeIn(5, second.length))
        assertEquals(0 until first.length, across.rangeIn(4, first.length))
    }

    @Test
    fun theEndsNeverCross() {
        val s = TextSelection(TextPoint(4, first.indexOf("see")), TextPoint(4, first.indexOf("see") + 3))
        assertEquals(s, SelectionMath.drag(s, SelectionEnd.END, TextPoint(4, 1), texts::get)) // end dragged before the start
        assertEquals(s, SelectionMath.drag(s, SelectionEnd.START, TextPoint(5, 2), texts::get)) // start dragged past the end
        val earlier = SelectionMath.drag(s, SelectionEnd.START, TextPoint(4, 2), texts::get)
        assertEquals(TextPoint(4, 0), earlier.start)
    }

    @Test
    fun theSelectedPartOfEachRow() {
        val s = TextSelection(TextPoint(4, 5), TextPoint(6, 3))
        assertNull(s.rangeIn(3, 10))
        assertEquals(5 until 10, s.rangeIn(4, 10))
        assertEquals(0 until 7, s.rangeIn(5, 7))
        assertEquals(0 until 3, s.rangeIn(6, 10))
        assertNull(s.rangeIn(7, 10))
    }

    @Test
    fun defineIsOnlyForOneWord() {
        assertTrue(SelectionMath.isSingleWord(SelectionMath.select(4, first, 9)!!, texts::get))
        assertFalse(SelectionMath.isSingleWord(TextSelection(TextPoint(4, 0), TextPoint(4, 11)), texts::get))
        assertFalse(SelectionMath.isSingleWord(TextSelection(TextPoint(4, 0), TextPoint(5, 2)), texts::get))
    }
}
