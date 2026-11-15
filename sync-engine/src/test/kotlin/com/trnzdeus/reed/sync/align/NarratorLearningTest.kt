package com.trnzdeus.reed.sync.align

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Step 41: narrator learning on made-up chapters with known habits. */
class NarratorLearningTest {
    private fun block(loud: Int, quiet: Int) = List(loud) { -20f } + List(quiet) { -60f }

    /** 40 sentences, each [frames] long, separated by [pause] frames (every 5th a paragraph end with [paragraph]). */
    private fun chapter(pause: Int, paragraph: Int): Pair<FloatArray, List<SentenceToAlign<Int>>> {
        val lengths = List(40) { 150 + (it * 37) % 200 }
        val audio = List(30) { -60f } + lengths.flatMapIndexed { i, f -> block(f, if (i % 5 == 4) paragraph else pause) }
        val sentences = lengths.mapIndexed { i, f -> SentenceToAlign(i, "Sentence $i.", i % 5 == 4, units = f / 25.0) }
        return audio.toFloatArray() to sentences
    }

    @Test
    fun itLearnsTheNarratorsPausesAndPace() {
        val (audio, sentences) = chapter(pause = 80, paragraph = 140)
        val r = PauseRhythmAligner.alignLearning(audio, sentences)
        val h = assertNotNull(r.own)
        assertEquals(80.0, h.sentencePause, 1.0)
        assertEquals(140.0, h.paragraphPause!!, 1.0)
        assertEquals(25.0, h.framesPerUnit, 1.0) // units = frames / 25
        // A clean chapter stays exactly placed after the learning pass
        val plain = PauseRhythmAligner.align(audio, sentences)
        assertEquals(plain.map { it.startMs }, r.aligned.map { it.startMs })
        assertEquals(sentences.map { it.id }, r.aligned.map { it.id })
    }

    @Test
    fun aNarratorWhoPausesLongerGetsLongerExpectations() {
        val slow = NarratorHabits(sentencePause = 124.0, paragraphPause = 212.0, clausePause = 62.0, breathPause = null, framesPerUnit = 20.0, learnedFrom = 50)
        val s = NarratorLearning.settingsFor(slow)
        assertEquals(70.0, s.sentencePauseFrames, 0.01) // twice Dawnshard's typical pause → twice the tuned 35
        assertEquals(180.0, s.paragraphPauseFrames, 0.01)
        assertEquals(35.0, s.clausePauseFrames!!, 0.01) // half the sentence pause, like this narrator's clauses
        assertEquals(20.0, s.framesPerUnit)
        // Dawnshard's own typical habits keep the tuned values
        val dawnshard = NarratorLearning.settingsFor(NarratorHabits(62.0, 106.0, null, null, 23.0, 100))
        assertEquals(35.0, dawnshard.sentencePauseFrames, 0.01)
        assertEquals(90.0, dawnshard.paragraphPauseFrames, 0.01)
        assertNull(dawnshard.clausePauseFrames)
    }

    @Test
    fun tooFewConfidentSentencesTeachNothing() {
        val (audio, sentences) = chapter(pause = 80, paragraph = 140)
        val r = PauseRhythmAligner.alignLearning(audio, sentences.take(10))
        assertNull(r.own)
        assertNull(r.used)
    }

    @Test
    fun sentencesNearACorrectionAreLeftOut() {
        val (audio, sentences) = chapter(pause = 80, paragraph = 140)
        val all = PauseRhythmAligner.alignLearning(audio, sentences).own!!
        val start = PauseRhythmAligner.align(audio, sentences)[20].startMs
        val near = PauseRhythmAligner.alignLearning(audio, sentences, anchors = listOf(Anchor(20, start + 500))).own!!
        assertTrue(near.learnedFrom <= all.learnedFrom - 5, "${near.learnedFrom} vs ${all.learnedFrom}")
    }

    @Test
    fun shortDipsInsideSpeechTeachNothing() {
        // Step 41c: a noisy recording (−48 dB) where a soft sound at every comma dips to −43 dB for 60 ms: not a pause
        val lengths = List(40) { 150 + (it * 37) % 200 }
        val audio = List(30) { -48f } + lengths.flatMapIndexed { i, f ->
            List(f / 2) { -20f } + List(6) { -43f } + List(f / 2) { -20f } + List(if (i % 5 == 4) 140 else 80) { -48f }
        }
        val sentences = lengths.mapIndexed { i, f -> SentenceToAlign(i, "Sentence $i, more.", i % 5 == 4, units = f / 25.0) }
        val before = Pauses.rules
        try {
            Pauses.rules = PauseRules.V8
            val v8 = assertNotNull(PauseRhythmAligner.alignLearning(audio.toFloatArray(), sentences).own)
            assertEquals(6.0, v8.breathPause!!, 0.5) // engine v8 learned the dips as comma pauses
            Pauses.rules = PauseRules()
            val now = assertNotNull(PauseRhythmAligner.alignLearning(audio.toFloatArray(), sentences).own)
            assertEquals(0.0, now.breathPause!!, 0.01) // now: no pause at the commas at all
            assertEquals(80.0, now.sentencePause, 1.0)
        } finally {
            Pauses.rules = before
        }
    }

    @Test
    fun blendingMixesThisChapterWithTheBooksOthers() {
        val own = NarratorHabits(80.0, 120.0, null, 20.0, 20.0, 40)
        val prior = NarratorHabits(60.0, 100.0, 40.0, null, 24.0, 400)
        val b = NarratorLearning.blend(own, prior, 0.25)!!
        assertEquals(75.0, b.sentencePause, 1e-9)
        assertEquals(40.0, b.clausePause) // only the prior knows it
        assertEquals(20.0, b.breathPause) // only this chapter knows it
        assertEquals(own, NarratorLearning.blend(own, prior, 0.0))
        assertEquals(prior, NarratorLearning.blend(null, prior, 0.5))
        assertEquals(2, NarratorLearning.breaths("one, two — three;"))
    }
}
