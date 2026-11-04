package com.trnzdeus.reed.sync.align

import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * A made-up chapter where we know the right answer: made-up sentences, and a made-up loudness track (10 ms frames)
 * of a "narrator" reading them, with the things real narration has:
 * - short dips between words (under 50 ms, so they aren't pauses) and short pauses at commas (false candidates);
 * - pauses between sentences of random length, longer at paragraph ends; ~8% of sentences run together with no pause;
 * - a pace that drifts ±15% over the chapter, plus ±10% per sentence;
 * - optionally a text-less narrator intro at the start and a music break in the middle.
 * The same [seed] always gives the same chapter, so the test is repeatable.
 */
class SyntheticChapter(
    seed: Int,
    minutes: Int,
    withIntro: Boolean = false,
    withMusicBreak: Boolean = false,
) {
    val sentences: List<SentenceToAlign<Int>>
    /** The true start of every sentence, in ms. */
    val trueStartsMs: List<Long>
    val loudnessDb: FloatArray

    init {
        val random = Random(seed)
        val frames = ArrayList<Float>(minutes * 6_000 + 10_000)
        fun gaussian() = (random.nextDouble() + random.nextDouble() + random.nextDouble() - 1.5) * 2 // about ±3
        fun quiet(count: Int) = repeat(count) { frames += (-60 + 2 * gaussian()).toFloat() }
        fun loud(count: Int) = repeat(count) { frames += (-22 + 3 * gaussian()).toFloat() }
        fun seconds(s: Double) = (s * 100).toInt()

        val totalFrames = minutes * 6_000
        val driftPhase = random.nextDouble() * 2 * PI
        val driftPeriod = 6_000.0 * (6 + random.nextInt(5)) // 6–10 minutes
        fun pace(): Double = 1 + 0.15 * sin(2 * PI * frames.size / driftPeriod + driftPhase)
        val secondsPerSyllable = 0.19

        quiet(seconds(0.5))
        if (withIntro) { // "This is Audible. Dawnshard, by…": speech, but no text for it
            val end = frames.size + seconds(5.0 + random.nextDouble() * 25)
            while (frames.size < end) { loud(seconds(0.3 + random.nextDouble())); quiet(seconds(0.1 + random.nextDouble() * 0.3)) }
            quiet(seconds(1.2))
        }

        val texts = mutableListOf<SentenceToAlign<Int>>()
        val starts = mutableListOf<Long>()
        var untilParagraphEnd = 2 + random.nextInt(5)
        var musicDone = !withMusicBreak
        while (frames.size < totalFrames) {
            // One sentence: 3–30 made-up words, sometimes with commas
            val wordCount = 3 + random.nextInt(28)
            val words = List(wordCount) { word(random) }
            val commaAfter = List(wordCount) { it < wordCount - 1 && random.nextDouble() < 0.08 }
            val endsParagraph = --untilParagraphEnd == 0
            if (endsParagraph) untilParagraphEnd = 2 + random.nextInt(5)
            val text = words.indices.joinToString(" ") { words[it] + if (commaAfter[it]) "," else "" } + listOf(".", ".", "?", "!").random(random)
            texts += SentenceToAlign(texts.size, text, endsParagraph)

            starts += frames.size * FRAME_MS
            val sentencePace = pace() * (0.9 + random.nextDouble() * 0.2)
            words.forEachIndexed { w, word ->
                loud(seconds(Syllables.syllablesIn(word) * secondsPerSyllable * sentencePace))
                when {
                    w == wordCount - 1 -> Unit
                    commaAfter[w] -> quiet(seconds(0.08 + random.nextDouble() * 0.17))
                    random.nextBoolean() -> quiet(2 + random.nextInt(3)) // 20–40 ms between words
                }
            }
            // The pause before the next sentence (sometimes none: said in one breath)
            when {
                random.nextDouble() < 0.08 -> quiet(random.nextInt(3))
                endsParagraph -> quiet(seconds(0.6 + random.nextDouble() * 0.8))
                else -> quiet(seconds(0.2 + random.nextDouble() * 0.4))
            }
            if (!musicDone && frames.size > totalFrames / 2) { // a music break in the middle: loud, no pauses, no text
                quiet(seconds(1.0))
                loud(seconds(10.0 + random.nextDouble() * 10))
                quiet(seconds(1.0))
                musicDone = true
            }
        }
        quiet(seconds(1.0))
        sentences = texts
        trueStartsMs = starts
        loudnessDb = frames.toFloatArray()
    }

    private fun word(random: Random): String {
        val consonants = "bcdfghklmnprstvwz"
        val vowels = "aeiou"
        val syllables = 1 + random.nextInt(4).let { if (it == 3 && random.nextBoolean()) 1 else it } // mostly short words
        return buildString {
            repeat(syllables) {
                append(consonants.random(random))
                append(vowels.random(random))
                if (random.nextDouble() < 0.3) append(consonants.random(random))
            }
        }
    }
}
