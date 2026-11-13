package com.trnzdeus.reed.sync.align

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Anchors ("Narrator is here", Step 38): a sentence the narrator was heard in at a known moment must contain that
 * moment, and that fixes a wrong pause the aligner picked.
 */
class AnchorTest {

    @Test
    fun anAnchorFixesASentenceTheAlignerGotWrong() {
        // Made-up chapter 3: engine v4 picks a wrong pause for 2 of its sentences near the end (see PauseRhythmAlignerTest)
        val chapter = SyntheticChapter(seed = 3, minutes = 10, withIntro = true)
        val before = PauseRhythmAligner.align(chapter.loudnessDb, chapter.sentences).map { it.startMs }
        val errorsBefore = before.indices.map { abs(before[it] - chapter.trueStartsMs[it]) }
        val wrong = errorsBefore.indexOfFirst { it > 1_000 }
        assertTrue(wrong >= 0, "the made-up chapter should have a wrong sentence to fix")
        // The listener presses while the narrator is a little way into that sentence
        val moment = chapter.trueStartsMs[wrong] + 300
        val after = PauseRhythmAligner.align(chapter.loudnessDb, chapter.sentences, anchors = listOf(Anchor(wrong, moment))).map { it.startMs }
        val errorsAfter = after.indices.map { abs(after[it] - chapter.trueStartsMs[it]) }
        println("sentence $wrong: ${errorsBefore[wrong]} ms off → ${errorsAfter[wrong]} ms off")
        assertTrue(errorsAfter[wrong] <= 500, "the anchored sentence is now right (${errorsAfter[wrong]} ms off)")
        // Its neighbours get no worse, and the chapter as a whole gets no worse
        for (i in maxOf(0, wrong - 3)..minOf(after.lastIndex, wrong + 3)) {
            assertTrue(errorsAfter[i] <= maxOf(errorsBefore[i], 500L), "neighbour $i: ${errorsBefore[i]} → ${errorsAfter[i]} ms")
        }
        assertTrue(errorsAfter.count { it <= 1_000 } >= errorsBefore.count { it <= 1_000 })
        // And it really contains the moment
        assertTrue(after[wrong] <= moment + 1_000 && after[wrong + 1] >= moment - 1_000)
    }

    @Test
    fun aWrongPauseInsideALongSentenceIsFixedByAnAnchor() {
        // Sentence 1 is long and has a short word gap (60 ms) half-way; sentence 2 is very short. Without help the
        // aligner may cut sentence 1 at the word gap; an anchor late in sentence 1 says the narrator is still in it.
        fun block(loud: Int, quiet: Int) = List(loud) { -20f } + List(quiet) { -60f }
        val loudness = (List(20) { -60f } + block(200, 60) + block(250, 6) + block(250, 25) + block(60, 60) + block(200, 60)).toFloatArray()
        val sentences = listOf(
            SentenceToAlign(0, "Kato ripe sun leta mora.", false),
            SentenceToAlign(1, "Mena lo vadi keta rumo sa linta pera vosa tilen kamo.", false),
            SentenceToAlign(2, "Pora nevi.", false),
            SentenceToAlign(3, "Lime kato veri sa.", false),
            SentenceToAlign(4, "Tavo misa lene koru.", false),
        )
        // The truth: sentence 1 starts at 2.8 s and runs through the word gap to 8.06 s
        val sentence1Ends = 20 + 200 + 60 + 250 + 6 + 250 // frame where its last sound stops
        val anchored = PauseRhythmAligner.align(loudness, sentences, firstStartWindowMs = 1_000, anchors = listOf(Anchor(1, 7_000L, 500)))
            .map { it.startMs }
        assertEquals(2_800L, anchored[1])
        assertTrue(anchored[2] >= 7_000 - 500, "sentence 2 starts after the moment (${anchored[2]})")
        assertTrue(anchored[2] >= sentence1Ends * 10L, "sentence 2 starts after sentence 1's real end (${anchored[2]})")
    }

    @Test
    fun aListenerPressingJustAfterTheWrongStartStillFixesIt() {
        // As in real use: the highlight already shows the wrong sentence; the listener hears another one and presses a
        // moment later. The moment is only ~0.2 s past the wrong start, well inside the slack: the cost of straying
        // into the slack must still move the boundary.
        val chapter = SyntheticChapter(seed = 3, minutes = 10, withIntro = true)
        val before = PauseRhythmAligner.align(chapter.loudnessDb, chapter.sentences).map { it.startMs }
        val wrong = before.indices.first { abs(before[it] - chapter.trueStartsMs[it]) > 1_000 }
        val early = before[wrong] < chapter.trueStartsMs[wrong]
        // Early: they still hear the sentence before it. Late: they already hear it.
        val anchor = if (early) Anchor(wrong - 1, before[wrong] + 200) else Anchor(wrong, chapter.trueStartsMs[wrong] + 200)
        val after = PauseRhythmAligner.align(chapter.loudnessDb, chapter.sentences, anchors = listOf(anchor)).map { it.startMs }
        val error = abs(after[wrong] - chapter.trueStartsMs[wrong])
        println("${if (early) "early" else "late"} sentence $wrong: ${abs(before[wrong] - chapter.trueStartsMs[wrong])} ms off → $error ms off")
        assertTrue(error <= 500, "fixed ($error ms off)")
    }

    @Test
    fun anAnchorThatAgreesChangesNothing() {
        val chapter = SyntheticChapter(seed = 2, minutes = 12)
        val before = PauseRhythmAligner.align(chapter.loudnessDb, chapter.sentences).map { it.startMs }
        val k = before.size / 2
        val agreeing = Anchor(k, (before[k] + before[k + 1]) / 2)
        val after = PauseRhythmAligner.align(chapter.loudnessDb, chapter.sentences, anchors = listOf(agreeing)).map { it.startMs }
        assertEquals(before, after)
    }

    @Test
    fun keepingTheOthersWhereTheyWereStopsACorrectionFromMovingThemAndChangesNothingFarAway() {
        // A correction plus "stay where you were" for every other sentence: only the corrected sentence and its
        // neighbours may move; sentences far from it keep exactly their starts
        val chapter = SyntheticChapter(seed = 3, minutes = 10, withIntro = true)
        val before = PauseRhythmAligner.align(chapter.loudnessDb, chapter.sentences).map { it.startMs }
        val wrong = before.indices.first { abs(before[it] - chapter.trueStartsMs[it]) > 1_000 }
        val early = before[wrong] < chapter.trueStartsMs[wrong]
        val anchor = if (early) Anchor(wrong - 1, before[wrong] + 200) else Anchor(wrong, chapter.trueStartsMs[wrong] + 200)
        val free = setOf(anchor.sentenceIndex - 1, anchor.sentenceIndex, anchor.sentenceIndex + 1)
        val stay = before.indices.filter { it !in free }.map { StartPreference(it, before[it]) }
        val after = PauseRhythmAligner.align(chapter.loudnessDb, chapter.sentences, anchors = listOf(anchor), preferences = stay).map { it.startMs }
        assertTrue(abs(after[wrong] - chapter.trueStartsMs[wrong]) <= 500, "still fixed")
        for (i in before.indices) if (abs(i - wrong) > 5) assertEquals(before[i], after[i], "sentence $i far away kept its start")
        // Preferences alone, matching the result: exactly the same
        assertEquals(before, PauseRhythmAligner.align(chapter.loudnessDb, chapter.sentences, preferences = before.indices.map { StartPreference(it, before[it]) }).map { it.startMs })
    }

    @Test
    fun withNoAnchorsTheResultIsExactlyTheSame() {
        val chapter = SyntheticChapter(seed = 5, minutes = 9, withIntro = true, withMusicBreak = true)
        assertEquals(
            PauseRhythmAligner.align(chapter.loudnessDb, chapter.sentences),
            PauseRhythmAligner.align(chapter.loudnessDb, chapter.sentences, anchors = emptyList()),
        )
    }

    @Test
    fun anAnchorThatCantBeMetIsStillKeptByTheFallback() {
        // Pure silence after a little sound: no path fits, the fallback still puts the anchored sentence round its moment
        val loudness = (List(20) { -60f } + List(100) { -20f } + List(2_000) { -60f } + List(100) { -20f }).toFloatArray()
        val sentences = (0 until 6).map { SentenceToAlign(it, "Kato ripe sun leta mora.", false) }
        val starts = PauseRhythmAligner.align(loudness, sentences, firstStartWindowMs = 500, anchors = listOf(Anchor(3, 12_000L))).map { it.startMs }
        assertTrue(starts[3] <= 13_000 && starts[4] >= 11_000, "anchored sentence holds its moment: $starts")
        assertEquals(starts.sorted(), starts)
    }
}

class AnchorsOrderTest {
    @Test
    fun theNewerCorrectionWinsWhenTwoContradict() {
        val old = Anchors.Point("old", position = 10, atMs = 50_000, createdAt = 1)
        val other = Anchors.Point("fine", position = 30, atMs = 90_000, createdAt = 2)
        val new = Anchors.Point("new", position = 12, atMs = 40_000, createdAt = 3) // after 10 in the text, before it in the audio
        val (kept, dropped) = Anchors.consistent(listOf(old, other, new))
        assertEquals(listOf("new", "fine"), kept.map { it.item })
        assertEquals(listOf("old"), dropped.map { it.item })
        // Same sentence twice: the newer one only
        val again = Anchors.Point("again", position = 30, atMs = 91_000, createdAt = 4)
        assertEquals(listOf("new", "again"), Anchors.consistent(listOf(old, other, new, again)).first.map { it.item })
    }
}
