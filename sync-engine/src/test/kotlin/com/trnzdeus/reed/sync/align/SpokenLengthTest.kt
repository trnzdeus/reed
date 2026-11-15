package com.trnzdeus.reed.sync.align

import com.trnzdeus.reed.sync.timing.SweepTiming
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Step 40's phoneme lengths, on a tiny made-up dictionary (the real CMUdict isn't needed, so these run on CI too). */
class SpokenLengthTest {
    private val dict = MapPronunciations(
        mapOf(
            "a" to "AH0",
            "strength" to "S T R EH1 NG K TH",
            "idea" to "AY0 D IY1 AH0",
            "reading" to "R IY1 D IH0 NG",
            "didn't" to "D IH1 D AH0 N T",
            "cat" to "K AE1 T",
        ),
    )
    private val length = SpokenLength(dict)
    private val w = PhonemeWeights()

    @Test
    fun aWordIsTheSumOfItsSounds() {
        // S T R EH1 NG K TH: fricative + stop + approximant + stressed vowel + nasal + stop + fricative
        val strength = w.fricative + w.stop + w.approximant + w.stressedVowel + w.nasal + w.stop + w.fricative
        assertEquals(SpokenLength.SCALE * strength, length.wordUnits("strength"), 1e-9)
        assertEquals(SpokenLength.SCALE * w.schwa, length.wordUnits("a"), 1e-9)
        // R IY1 D IH0 NG: IY is a long vowel
        assertEquals(SpokenLength.SCALE * (w.approximant + w.stressedVowel + w.longVowelExtra + w.stop + w.unstressedVowel + w.nasal), length.wordUnits("Reading"), 1e-9)
    }

    @Test
    fun syllablesCanMislead() {
        // One syllable each, but "strength" takes far longer to say than "a"; "idea" (3 syllables) is short sounds
        assertTrue(length.wordUnits("strength") > 4 * length.wordUnits("a"))
        assertTrue(length.wordUnits("strength") > length.wordUnits("idea"))
    }

    @Test
    fun curlyApostrophesAndPossessives() {
        assertEquals(length.wordUnits("didn't"), length.wordUnits("didn’t"), 1e-9)
        // "cat's" = cat + the s sound
        assertEquals(length.wordUnits("cat") + SpokenLength.SCALE * w.fricative, length.wordUnits("Cat’s"), 1e-9)
        assertEquals(listOf("cat's", "cat"), SpokenLength.lookupKeys("Cat’s"))
        assertEquals(0.0, length.wordUnits("’"))
    }

    @Test
    fun unknownWordsAreSoundedOutFromTheirLetters() {
        // "spren": s p r + one vowel (stressed) + n
        val spren = w.fricative + w.stop + w.approximant + w.stressedVowel + w.nasal
        assertEquals(spren, length.guessFromLetters("spren"), 1e-9)
        // th is one sound, a doubled letter is one, a silent e at the end is dropped
        assertEquals(length.guessFromLetters("bat"), length.guessFromLetters("batt"), 1e-9)
        assertEquals(length.guessFromLetters("lop"), length.guessFromLetters("lope"), 1e-9)
        assertTrue(length.guessFromLetters("urithiru") > length.guessFromLetters("rysn"))
        // Or by syllables, when asked
        assertEquals(2.0, SpokenLength(dict, guessUnknown = false).wordUnits("Lopen"))
    }

    @Test
    fun numbersKeepTheSyllableRule() {
        assertEquals(4.0, length.wordUnits("1886"))
    }

    @Test
    fun withoutPronunciationsNothingChanges() {
        val text = "Rysn was met at Urithiru by a master-servant guide and four porters: an envoy."
        assertEquals(Syllables.units(text), SpokenLength(null).units(text))
        val old = SweepTiming.of(text)
        val same = SweepTiming.of(text, SpokenLength(null))
        for (i in 0..text.length) assertEquals(old.startMsOf(i, 5_000), same.startMsOf(i, 5_000))
    }

    @Test
    fun aSentenceAddsItsWordsAndBreaths() {
        val text = "A strength, a cat."
        val expected = 2 * length.wordUnits("a") + length.wordUnits("strength") + length.wordUnits("cat") + SpokenLength.PUNCTUATION_UNITS
        assertEquals(expected, length.units(text), 1e-9)
        assertEquals(1.0, length.units("a"), 1e-9) // at least 1
    }

    @Test
    fun theSweepGivesALongWordMoreTime() {
        val text = "A strength a cat"
        val sweep = SweepTiming.of(text, length)
        val strengthStarts = sweep.startMsOf(2, 10_000)
        val strengthEnds = sweep.endMsOf(10, 10_000)
        val catStarts = sweep.startMsOf(13, 10_000)
        val catEnds = sweep.endMsOf(16, 10_000)
        assertTrue(strengthEnds - strengthStarts > 2 * (catEnds - catStarts))
        // By syllables both were one each, so the same time per letter-weighted word
        val old = SweepTiming.of(text)
        assertTrue(kotlin.math.abs((old.endMsOf(10, 10_000) - old.startMsOf(2, 10_000)) - (old.endMsOf(16, 10_000) - old.startMsOf(13, 10_000))) <= 1)
    }

    @Test
    fun keysForTheDatabase() {
        assertEquals(setOf("rysn's", "rysn", "was", "met", "'tis", "tis"), SpokenLength.keysIn(listOf("Rysn’s was met, 1886 ’tis")))
    }
}
