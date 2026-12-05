package com.trnzdeus.reed.sync.chapters

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** R3: the listening check's maths and its effect on the chapter matcher (made-up text; no book needed). */
class OpeningCheckTest {

    private val alpha = "the harbour lights were already burning when the boat came round the point and nobody on board said a word about the storm"
    private val beta = "her mother kept the letters in a biscuit tin under the stairs and read them only on sundays when the house was quiet"
    private val gamma = "three soldiers walked into the village at dawn asking for bread and water and a place to sleep before the long march north"

    private fun section(title: String, text: String) = OpeningCheck.Section.of(title, text)

    @Test
    fun numberWordsBecomeDigitsAndPunctuationGoes() {
        assertEquals(listOf("chapter", "21", "its", "3"), OpeningCheck.tokens("Chapter Twenty-One: It’s three!"))
        assertEquals(listOf("40"), OpeningCheck.tokens("forty"))
    }

    @Test
    fun scoreIsTheShareOfHeardWordsFoundInOrderWithMisheardWordsForgiven() {
        val text = OpeningCheck.tokens(alpha)
        assertEquals(1.0, OpeningCheck.score(OpeningCheck.tokens("the harbour lights were already burning"), text))
        // "harbor" for "harbour", "burnin" for "burning": ≥ 75% of the letters alike
        assertEquals(1.0, OpeningCheck.score(OpeningCheck.tokens("the harbor lights burnin"), text))
        assertEquals(0.0, OpeningCheck.score(OpeningCheck.tokens("completely different sentence today"), text))
    }

    @Test
    fun aClearMatchNoTextAndUnsure() {
        val sections = listOf(section("One", alpha), section("Two", beta), section("Three", gamma), section("Copyright", "copyright 2024 all rights reserved published by the house"))
        val clear = OpeningCheck.judge(OpeningCheck.tokens("two " + beta), sections)
        assertEquals(OpeningCheck.Kind.CLEAR, clear.kind)
        assertEquals(1, clear.best)

        val credits = OpeningCheck.judge(OpeningCheck.tokens("this audiobook was recorded in the studio produced and directed by someone you have never heard of"), sections)
        assertEquals(OpeningCheck.Kind.NO_TEXT, credits.kind)

        // sounds most like the copyright page: credits, so no text, whatever the score
        val announcement = OpeningCheck.judge(OpeningCheck.tokens("copyright 2024 all rights reserved published by the house of the author"), sections)
        assertEquals(OpeningCheck.Kind.NO_TEXT, announcement.kind)

        // half of one, half of another: no clear answer
        val mixed = OpeningCheck.judge(OpeningCheck.tokens("the harbour lights were already burning her mother kept the letters in a biscuit tin"), sections)
        assertEquals(OpeningCheck.Kind.UNSURE, mixed.kind)

        assertEquals(OpeningCheck.Kind.NOT_HEARD, OpeningCheck.judge(listOf("music"), sections).kind)
    }

    @Test
    fun aShortSectionReadFirstStillAgreesWithTheChapterAfterIt() {
        val v = OpeningCheck.Verdict(OpeningCheck.Kind.CLEAR, best = 1, bestScore = 0.6, second = 3, secondScore = 0.2, heardWords = 100)
        val words = listOf(10, 65, 34, 6000, 5000) // a title, a preface, contents, then two long chapters
        assertTrue(v.agreesWith(1, words))
        assertTrue(v.agreesWith(3, words)) // preface and contents (short) read before chapter 3
        assertFalse(v.agreesWith(4, words)) // not across a long chapter
        assertFalse(v.agreesWith(0, words))
        assertFalse(v.agreesWith(null, words))
        val unsure = v.copy(kind = OpeningCheck.Kind.UNSURE)
        assertTrue(unsure.agreesWith(null, words))
    }

    @Test
    fun theWindowStartsAtTheFirstHeardWord() {
        val words = listOf("one" to 3_000L, "two" to 10_000L, "three" to 47_000L, "four" to 48_500L)
        assertEquals(listOf("1", "2", "3"), OpeningCheck.window(words))
    }

    @Test
    fun trackNumberTitlesAreIgnoredByTheMatcher() {
        val audio = (1..4).map { AudioChapter("Chapter $it", (it - 1) * 600_000L, it * 600_000L) }
        assertTrue(ChapterMatcher.trackNumbered(audio))
        assertFalse(ChapterMatcher.trackNumbered(audio.mapIndexed { i, a -> if (i == 2) a.copy(title = "Chapter 3: The Storm") else a }))
        assertFalse(ChapterMatcher.trackNumbered(audio.drop(1)))
    }

    @Test
    fun anExtraTrackFirstWithTrackNumberTitlesPairsByLengthAndListening() {
        // An opening announcement (30 s), then three chapters, titled "Chapter 1"…"Chapter 4" by track number (the
        // Razorblade pattern). The text: chapters One…Three of 1,500 / 3,000 / 2,000 words at ~150 words a minute.
        val minute = 60_000L
        val lengths = listOf(minute / 2, 10 * minute, 20 * minute, 13 * minute)
        val starts = lengths.runningFold(0L) { a, b -> a + b }
        val audio = lengths.indices.map { AudioChapter("Chapter ${it + 1}", starts[it], starts[it + 1]) }
        val text = listOf(TextSection("One", 1_500), TextSection("Two", 3_000), TextSection("Three", 2_000))
        assertEquals(listOf(null, 0, 1, 2), ChapterMatcher.match(audio, text).map { it.textIndex })

        // With the listening's verdicts, even lengths that don't fit can't move it
        val heard = listOf(
            OpeningCheck.Verdict(OpeningCheck.Kind.NO_TEXT, 2, 0.1, 1, 0.1, 20),
            OpeningCheck.Verdict(OpeningCheck.Kind.CLEAR, 0, 0.9, 2, 0.2, 100),
            OpeningCheck.Verdict(OpeningCheck.Kind.CLEAR, 1, 0.9, 0, 0.2, 100),
            OpeningCheck.Verdict(OpeningCheck.Kind.CLEAR, 2, 0.9, 1, 0.2, 100),
        )
        val odd = listOf(TextSection("One", 6_000), TextSection("Two", 500), TextSection("Three", 4_000))
        assertEquals(listOf(null, 0, 1, 2), ChapterMatcher.match(audio, odd, heard).map { it.textIndex })
    }
}
