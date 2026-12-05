package com.trnzdeus.reed.sync.chapters

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Step 52d part 2: finding a chapter's spoken title round a one-file book's break ([TitleBreak]). Made-up words only. */
class TitleBreakTest {

    /** Words one after another, 400 ms apart, from [startMs]. */
    private fun words(text: String, startMs: Long) = text.split(" ").mapIndexed { i, w -> w to startMs + i * 400L }

    @Test
    fun theTitleIsFoundAndTheBreakGoesJustBeforeIt() {
        val heard = words("and so she went home that night", 100_000) + words("chapter five a song for the harbour the boats came in", 110_000)
        val h = TitleBreak.find(heard, "Chapter Five: A Song for the Harbour")!!
        assertEquals(110_000L, h.firstWordMs)
        assertEquals(110_000L - SingleFileChapters.LEAD_IN_MS, h.breakMs)
    }

    @Test
    fun romanNumeralsAfterALabelAreHeardAsNumbers() {
        assertEquals(listOf("chapter", "4", "the", "law"), TitleBreak.titleTokens("Chapter IV. The Law"))
        val heard = words("end of chapter three", 0) + words("chapter four the law of club and fang", 20_000)
        assertEquals(20_000L, TitleBreak.find(heard, "Chapter IV. The Law of Club and Fang")!!.firstWordMs)
    }

    @Test
    fun aLibriVoxNoticeNamingTheChapterIsNotTheTitle() {
        // "Chapter 4 of The Call of the Wild" shares only "chapter 4 the" with the title: under the bar; the title itself wins
        val heard = words("chapter four of the call of the wild this is a librivox recording", 0) +
            words("chapter four the dominant primordial beast", 30_000)
        assertEquals(30_000L, TitleBreak.find(heard, "Chapter IV. The Dominant Primordial Beast")!!.firstWordMs)
    }

    @Test
    fun aMisheardWordStillCounts() {
        val heard = words("chapter five a sung for the harbor", 5_000)
        assertEquals(5_000L, TitleBreak.find(heard, "Chapter Five. A Song for the Harbour.")!!.firstWordMs)
    }

    @Test
    fun aOneWordTitleOrATitleNotHeardIsNotUsed() {
        val heard = words("one day the fox went out", 0)
        assertNull(TitleBreak.find(heard, "One"))
        assertNull(TitleBreak.find(heard, "Chapter Two: The Fox"))
    }

    private val ending = "The hens went to sleep at last. And the old fox walked home along the river in the dark."

    @Test
    fun aBreakTooLateMovesBackToTheTitle() {
        val heard = words("chapter two the fox and the hens", 50_000)
        assertEquals(49_250L, TitleBreak.moved(52_000, heard, "Chapter Two: The Fox", 0, 100_000, ending)!!.breakMs)
    }

    @Test
    fun aBreakTooEarlyMovesOnlyPastThePreviousChaptersEnding() {
        // The previous chapter's last words were heard after the found break: it came too early
        val heard = words("and the old fox walked home along the river in the dark", 40_000) + words("chapter two the fox", 50_000)
        assertEquals(49_250L, TitleBreak.moved(39_000, heard, "Chapter Two: The Fox", 0, 100_000, ending)!!.breakMs)
        // A LibriVox notice between the break and the title: no text, the break stays before it
        val notice = words("chapter two of the fox tales this is a librivox recording", 40_000) + words("chapter two the fox", 50_000)
        assertNull(TitleBreak.moved(39_000, notice, "Chapter Two: The Fox", 0, 100_000, ending))
        // Partly the ending, partly a picture's words read aloud (not in the text), no notice: moves
        val picture = words("the old fox walked home a sign said fresh eggs for sale today", 40_000) + words("chapter two the fox", 50_000)
        assertEquals(49_250L, TitleBreak.moved(39_000, picture, "Chapter Two: The Fox", 0, 100_000, ending)!!.breakMs)
        // Nothing heard in between (silence, music): stays
        assertNull(TitleBreak.moved(39_000, words("chapter two the fox", 50_000), "Chapter Two: The Fox", 0, 100_000, ending))
    }

    @Test
    fun aSmallMoveOrOneOutsideItsNeighboursIsNotMade() {
        val heard = words("chapter two the fox", 50_000)
        assertNull(TitleBreak.moved(49_500, heard, "Chapter Two: The Fox", 0, 100_000, ending)) // 250 ms: the pause's break stays
        assertNull(TitleBreak.moved(60_000, heard, "Chapter Two: The Fox", 49_900, 100_000, ending)) // before the previous break
        assertNull(TitleBreak.moved(60_000, heard, "Chapter Two: The Fox", 0, 45_000, ending)) // after the next break
    }
}
