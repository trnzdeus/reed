package com.trnzdeus.reed.book

/** A place in the book's text: row [row] of the page list, character [offset] of its paragraph. */
data class TextPoint(val row: Int, val offset: Int) : Comparable<TextPoint> {
    override fun compareTo(other: TextPoint): Int = compareValuesBy(this, other, TextPoint::row, TextPoint::offset)
}

/** Selected text from [start] (included) to [end] (not included); it may run over several paragraphs. */
data class TextSelection(val start: TextPoint, val end: TextPoint) {

    /** The part of row [row] that's selected (its text is [length] long), or null if none of it is. */
    fun rangeIn(row: Int, length: Int): IntRange? {
        if (row < start.row || row > end.row) return null
        val a = if (row == start.row) start.offset else 0
        val b = if (row == end.row) end.offset else length
        return if (b > a) a until b else null
    }
}

/** Which end of a selection a handle moves. */
enum class SelectionEnd { START, END }

/**
 * Selecting text by whole words (pure, so it's tested on the Mac): the word under a finger, and moving one end of a
 * selection to the word under the dragged handle without the two ends ever crossing.
 */
object SelectionMath {

    private const val JOINERS = "'’-"

    private fun isWordChar(c: Char) = c.isLetterOrDigit() || c in JOINERS

    /**
     * The word at [offset] of [text], as a range; on a space or punctuation mark, the nearest word (the one before it
     * when it's just as near). Apostrophes and hyphens join words ("don't", "self-aware") but never start or end one.
     * Null if [text] has no word at all.
     */
    fun wordAt(text: String, offset: Int): IntRange? {
        if (text.isEmpty()) return null
        var o = offset.coerceIn(0, text.length - 1)
        if (!text[o].isLetterOrDigit()) {
            val before = (o - 1 downTo 0).firstOrNull { text[it].isLetterOrDigit() }
            val after = (o + 1 until text.length).firstOrNull { text[it].isLetterOrDigit() }
            o = when {
                before == null -> after ?: return null
                after == null -> before
                o - before <= after - o -> before
                else -> after
            }
        }
        var a = o
        while (a > 0 && isWordChar(text[a - 1])) a--
        var b = o + 1
        while (b < text.length && isWordChar(text[b])) b++
        while (a < b && text[a] in JOINERS) a++
        while (b > a && text[b - 1] in JOINERS) b--
        return if (b > a) a until b else null
    }

    /** The selection made by a long-press at [offset] of row [row]: the word there. */
    fun select(row: Int, text: String, offset: Int): TextSelection? =
        wordAt(text, offset)?.let { TextSelection(TextPoint(row, it.first), TextPoint(row, it.last + 1)) }

    /**
     * [selection] with its [end] moved to the word under the finger ([finger], in a row whose text [textOf] gives).
     * The start snaps to a word's first letter, the end to a word's last; ends that would cross stay where they were.
     */
    fun drag(selection: TextSelection, end: SelectionEnd, finger: TextPoint, textOf: (Int) -> String?): TextSelection {
        val text = textOf(finger.row) ?: return selection
        val word = wordAt(text, finger.offset) ?: return selection
        return when (end) {
            SelectionEnd.START -> {
                val start = TextPoint(finger.row, word.first)
                if (start < selection.end) selection.copy(start = start) else selection
            }
            SelectionEnd.END -> {
                val stop = TextPoint(finger.row, word.last + 1)
                if (stop > selection.start) selection.copy(end = stop) else selection
            }
        }
    }

    /** True when [selection] is one word (the menu offers Define only then). */
    fun isSingleWord(selection: TextSelection, textOf: (Int) -> String?): Boolean {
        if (selection.start.row != selection.end.row) return false
        val text = textOf(selection.start.row) ?: return false
        val inside = text.substring(selection.start.offset.coerceIn(0, text.length), selection.end.offset.coerceIn(0, text.length))
        return inside.isNotEmpty() && inside.none { it.isWhitespace() }
    }
}
