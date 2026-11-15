package com.trnzdeus.reed.sync.align

import com.trnzdeus.reed.sync.timing.SweepTiming
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Step 40c: clauses at ; and : as pieces of their own, the sweep anchored on them, titles at a file's start. */
class ClausesTest {

    @Test
    fun clausesStartAfterSemicolonsAndColonsWithASpace() {
        val text = "God knows; I am careless: this is my hour at 10:30, and no more."
        assertEquals(listOf(11, 26), Clauses.starts(text))
        assertEquals("I am", text.substring(11, 15))
        assertEquals("this", text.substring(26, 30))
        assertNull(Clauses.pieces("No clause here, only a comma.") { 1.0 })
        val pieces = Clauses.pieces(text) { it.length.toDouble() }!!
        assertEquals(listOf(0, 11, 26), pieces.map { it.charStart })
        assertEquals(text.length.toDouble(), pieces.sumOf { it.units })
    }

    private fun block(loud: Int, quiet: Int) = List(loud) { -20f } + List(quiet) { -60f }

    @Test
    fun aClausePauseGoesToTheClauseAndTheSentenceStartsStay() {
        // Sentence 0 is two clauses with a long pause at the semicolon (as a narrator reads it); then sentence 1
        val loudness = (List(20) { -60f } + block(150, 60) + block(150, 80) + block(200, 50)).toFloatArray()
        val text0 = "Kato ripe sun mena lo; vadi keta rumo sa."
        val sentences = listOf(
            SentenceToAlign(0, text0, false, units = 10.0, pieces = Clauses.pieces(text0) { 5.0 }),
            SentenceToAlign(1, "Pora nevi tal sura lino reka.", false, units = 7.0),
        )
        val aligned = PauseRhythmAligner.align(loudness, sentences)
        assertEquals(listOf(0, 1), aligned.map { it.id }) // the same sentences, in order
        assertEquals(listOf(200L, 4_600L), aligned.map { it.startMs })
        assertEquals(listOf(ClauseStart(23, 2_300L)), aligned[0].clauses) // "vadi" starts at character 23
        assertEquals(emptyList(), aligned[1].clauses)
    }

    @Test
    fun theSweepUsesClauseStartsAsAnchors() {
        val text = "Kato ripe sun; mena lo vadi keta rumo sa."
        val plain = SweepTiming.of(text)
        val anchored = SweepTiming.of(text, anchors = listOf(15 to 3_000L))
        // The clause starts exactly where it was measured, whatever the weights say
        assertEquals(3_000L, anchored.startMsOf(15, 6_000))
        assertEquals(15f, anchored.position(3_000, 6_000), 0.01f)
        assertTrue(plain.startMsOf(15, 6_000) != 3_000L)
        // Without anchors, nothing changes
        for (i in 0..text.length) assertEquals(plain.startMsOf(i, 6_000), SweepTiming.of(text, anchors = emptyList()).startMsOf(i, 6_000))
        // Positions never go backwards
        var last = -1f
        for (ms in 0..6_000 step 50) {
            val p = anchored.position(ms.toLong(), 6_000)
            assertTrue(p >= last, "at $ms ms: $p after $last")
            last = p
        }
    }

    @Test
    fun aTitleAtAFileStartDoesNotDecideWhereTheTextStarts() {
        // An intro of ~17 s whose last words run straight into the title (no pause), then a long pause, then 20 sentences
        val intro = block(380, 30) + block(380, 30) + block(380, 30) + block(500, 8) + block(150, 180)
        val lengths = List(20) { 150 + (it * 37) % 250 } // varied, so the pause pattern tells where the text is
        val body = lengths.flatMap { block(it, 60) }
        val loudness = (List(30) { -60f } + intro + body).toFloatArray()
        val sentences = listOf(SentenceToAlign(0, "THE TITLE", true, units = 3.0, isHeading = true)) +
            lengths.mapIndexed { i, frames -> SentenceToAlign(i + 1, "Sentence $i.", false, units = frames / 25.0) }
        val textStart = (30 + 380 + 30 + 380 + 30 + 380 + 30 + 500 + 8 + 150 + 180) * FRAME_MS
        val aligned = PauseRhythmAligner.align(loudness, sentences, firstStartWindowMs = 60_000)
        assertEquals(textStart, aligned[1].startMs)
        // The title goes just before that text (the speech before its pause, at most 6 s before that pause), not at the
        // very first sound. (Step 41c: the 80 ms gap before the title is a gap between words in this chapter now, so the
        // title starts with the stretch of speech it's in, 13.2 s; until v8 it started after that gap, 17.7 s.)
        val pauseStart = textStart - 180 * FRAME_MS
        assertTrue(aligned[0].startMs in (pauseStart - 6_000)..(textStart - 1_000), "title at ${aligned[0].startMs}")
        assertTrue(aligned[0].startMs > 1_000, "not at the very first sound")
        // Without the title flag (or inside one file, a 3 s window) the old rule applies
        val asBefore = PauseRhythmAligner.align(loudness, sentences.map { it.copy(isHeading = false) }, firstStartWindowMs = 60_000)
        assertEquals(sentences.size, asBefore.size)
    }
}
