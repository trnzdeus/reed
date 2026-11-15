package com.trnzdeus.reed.sync.align

/**
 * Where a sentence's clauses start (Step 40c): after a semicolon or a colon followed by a space. Many narrators pause there
 * almost as long as at a full stop, so the aligner places each clause as a piece of its own ([SentenceToAlign.pieces]).
 * Commas and dashes don't count (their pauses are short or missing). "10:30" isn't split (no space after the colon).
 */
object Clauses {
    private val BREAK = Regex("[;:]\\s+(?=\\S)")

    /** Character offsets where clauses after the first begin (empty: one clause). */
    fun starts(text: String): List<Int> = BREAK.findAll(text).map { it.range.last + 1 }.toList()

    /**
     * The sentence's pieces with their lengths ([unitsOf] a piece's text), or null when it has only one clause. Each piece's
     * text runs to the next piece's start (so its semicolon and the pause it brings count with it).
     */
    fun pieces(text: String, unitsOf: (String) -> Double): List<Piece>? {
        val starts = starts(text)
        if (starts.isEmpty()) return null
        val bounds = listOf(0) + starts + text.length
        return bounds.zipWithNext { a, b -> Piece(a, unitsOf(text.substring(a, b))) }
    }
}
