package com.trnzdeus.reed.reader

/**
 * Which sentence of a paragraph counts as "where I am", given the first line visible at the top of the screen.
 *
 * Rule: the first sentence that STARTS on that line or below (in this paragraph). If none does (one long sentence
 * filling the screen), the sentence that line belongs to.
 *
 * Restoring scrolls the chosen sentence's first line to the top, so measuring again picks the same sentence:
 * the position never drifts when the book is closed and reopened.
 */
internal object TopSentence {

    /**
     * @param sentenceStarts where each sentence starts in the displayed text (ascending)
     * @param lineStart where the top visible line starts in the displayed text
     * @return the index of the chosen sentence in [sentenceStarts]
     */
    fun pick(sentenceStarts: IntArray, lineStart: Int): Int {
        require(sentenceStarts.isNotEmpty()) { "a paragraph without sentences has no position" }
        val firstStartingHere = sentenceStarts.indexOfFirst { it >= lineStart }
        if (firstStartingHere >= 0) return firstStartingHere
        return sentenceStarts.indexOfLast { it <= lineStart }.coerceAtLeast(0)
    }
}
