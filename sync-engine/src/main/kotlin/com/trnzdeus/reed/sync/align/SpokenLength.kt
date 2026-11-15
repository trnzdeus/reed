package com.trnzdeus.reed.sync.align

/**
 * Where the engine gets a word's phonemes (Step 40): the app fills it from the dictionary database (CMUdict, shipped
 * since Step 34), the Mac tests from the CMUdict file `tools/build-dictionary.py` downloads. Keeps :sync-engine free of
 * Android and databases.
 *
 * A phoneme is one sound of a word in ARPAbet, CMUdict's spelling of sounds: "reading" = R IY1 D IH0 NG. A vowel ends
 * in its stress: 1 = stressed, 2 = a lighter stress, 0 = unstressed.
 */
fun interface Pronunciations {
    /** The phonemes of [key] (lower case, straight apostrophes; see [SpokenLength.lookupKeys]), or null if unknown. */
    fun phonemes(key: String): List<String>?
}

/** [Pronunciations] from a map of word → "R IY1 D IH0 NG" (what the database returns). */
class MapPronunciations(private val map: Map<String, String>) : Pronunciations {
    override fun phonemes(key: String): List<String>? = map[key]?.split(' ')
}

/**
 * How long each sound takes, relative to one another. Starting points from published average sound lengths (Klatt's
 * "inherent durations"): a stressed vowel is the longest sound, an unstressed one about half, a schwa ("a" in "about")
 * shortest; long vowels and gliding vowels (ee, oo, ay, oy, ow …) a bit longer; among consonants hissing sounds (s, sh,
 * f) last longer than stops (p, t, k), and l / r / w / y are short.
 */
data class PhonemeWeights(
    val stressedVowel: Double = 1.0,
    val secondaryVowel: Double = 0.85,
    val unstressedVowel: Double = 0.55,
    /** AH0, the schwa */
    val schwa: Double = 0.45,
    /** Added to a long or gliding vowel: AA AO AW AY EY IY OW OY UW */
    val longVowelExtra: Double = 0.2,
    val stop: Double = 0.45,
    val fricative: Double = 0.55,
    val affricate: Double = 0.6,
    val nasal: Double = 0.45,
    val approximant: Double = 0.4,
)

/**
 * How long a word or a sentence takes to say, in "units" (Step 40). Each word is the sum of its sounds
 * ([PhonemeWeights]), scaled so an average word scores about its syllable count, so a unit means the same as before
 * (the aligner's other settings keep their meaning). Words CMUdict doesn't know (names, invented words such as "spren")
 * are guessed from their letters ([guessFromLetters]); numbers keep the syllable rule.
 *
 * Without [pronunciations] (null) everything falls back to [Syllables], exactly as before Step 40.
 */
class SpokenLength(
    private val pronunciations: Pronunciations?,
    private val weights: PhonemeWeights = PhonemeWeights(),
    /** Extra units per , ; : — – (a short breath) */
    private val punctuationUnits: Double = PUNCTUATION_UNITS,
    /** Unknown words: guess the sounds from the letters (true) or use their syllables (false) */
    private val guessUnknown: Boolean = true,
    /** Sounds → units ([SCALE]); tuning runs that change the weights measure their own */
    private val scale: Double = SCALE,
) {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Double>() // the screen and the Narrator chip may ask at once

    /** A sentence's units: its words plus a little for each , ; : — –. At least 1. */
    fun units(text: String): Double {
        if (pronunciations == null) return Syllables.units(text)
        val words = WORD.findAll(text).sumOf { wordUnits(it.value) }
        val punctuation = text.count { it in ",;:—–" }
        return (words + punctuationUnits * punctuation).coerceAtLeast(1.0)
    }

    /** One word's units ("strength" ≈ 2.6, "a" ≈ 0.5; its syllable count would say 1 for both). */
    fun wordUnits(word: String): Double {
        if (pronunciations == null) return Syllables.syllablesIn(word.lowercase()).toDouble()
        return cache.getOrPut(word) { measure(word) }
    }

    private fun measure(word: String): Double {
        val lower = word.lowercase()
        if (lower.none(Char::isLetterOrDigit)) return 0.0 // a stray apostrophe
        if (lower.any(Char::isDigit)) return Syllables.syllablesIn(lower).toDouble()
        val keys = lookupKeys(word)
        for ((i, key) in keys.withIndex()) {
            val sounds = pronunciations!!.phonemes(key) ?: continue
            // "Rysn's" found as "rysn" + the s sound
            val extra = if (i > 0 && keys[0].endsWith("'s")) weights.fricative else 0.0
            return scale * (sounds.sumOf(::soundUnits) + extra)
        }
        return if (guessUnknown) scale * guessFromLetters(lower) else Syllables.syllablesIn(lower).toDouble()
    }

    private fun soundUnits(phoneme: String): Double {
        val stress = phoneme.last()
        val base = if (stress.isDigit()) phoneme.dropLast(1) else phoneme
        return if (stress.isDigit()) vowelUnits(base, stress) else consonantUnits(base)
    }

    private fun vowelUnits(vowel: String, stress: Char): Double {
        val core = when {
            vowel == "AH" && stress == '0' -> weights.schwa
            stress == '1' -> weights.stressedVowel
            stress == '2' -> weights.secondaryVowel
            else -> weights.unstressedVowel
        }
        return core + if (vowel in LONG_VOWELS) weights.longVowelExtra else 0.0
    }

    private fun consonantUnits(consonant: String): Double = when (consonant) {
        in STOPS -> weights.stop
        in FRICATIVES -> weights.fricative
        in AFFRICATES -> weights.affricate
        in NASALS -> weights.nasal
        else -> weights.approximant // L R W Y
    }

    /**
     * A word CMUdict doesn't know, sounded out from its letters with a few simple rules: each group of vowel letters is
     * one vowel (the first stressed, a two-letter group long), th / sh / ch / ph / ng / ck / gh / wh are one sound, a
     * doubled letter is one sound, a silent e at the end is dropped, x is two sounds (k + s).
     */
    internal fun guessFromLetters(word: String): Double {
        val letters = word.filter { it.isLetter() }
        if (letters.isEmpty()) return weights.schwa
        val w = if (letters.length > 3 && letters.last() == 'e' && letters[letters.length - 2] !in VOWEL_LETTERS) letters.dropLast(1) else letters
        var total = 0.0
        var firstVowel = true
        var i = 0
        while (i < w.length) {
            val c = w[i]
            val isVowel = c in VOWEL_LETTERS && !(c == 'y' && i == 0)
            if (isVowel) {
                var end = i
                while (end < w.length && w[end] in VOWEL_LETTERS) end++
                total += (if (firstVowel) weights.stressedVowel else weights.unstressedVowel) + if (end - i >= 2) weights.longVowelExtra else 0.0
                firstVowel = false
                i = end
                continue
            }
            val pair = if (i + 1 < w.length) w.substring(i, i + 2) else ""
            when {
                pair in DIGRAPHS -> { total += DIGRAPHS.getValue(pair).let(::consonantUnits); i += 2 }
                pair.length == 2 && pair[0] == pair[1] -> { total += consonantUnits(letterSound(c)); i += 2 }
                c == 'x' -> { total += weights.stop + weights.fricative; i++ }
                else -> { total += consonantUnits(letterSound(c)); i++ }
            }
        }
        return total
    }

    private fun letterSound(c: Char): String = when (c) {
        'p', 'b', 't', 'd', 'k', 'g', 'c', 'q' -> "T"
        'f', 'v', 's', 'z', 'h' -> "S"
        'j' -> "JH"
        'm', 'n' -> "N"
        else -> "L" // l r w y
    }

    companion object {
        /**
         * Per , ; : — – with phonemes. Chosen on Dawnshard's tuning set (Step 40): 0.9 was a little better than the
         * syllables' 0.6 in every row of the grid (word starts 2–4 ms closer, sentence starts as good or better).
         */
        const val PUNCTUATION_UNITS = 0.9

        /**
         * Scales the sounds so an average word scores about its syllables. Measured once (Step 40) on Dawnshard's tuning
         * chapters: their syllable count ÷ the phoneme sum over all their words (0.647). A fixed number, so it never changes with
         * the book being synced.
         */
        const val SCALE = 0.65

        private val WORD = Regex("[\\p{L}\\p{N}'’]+")
        private const val VOWEL_LETTERS = "aeiouyàáâäæèéêëìíîïòóôöœùúûüÿ"
        private val LONG_VOWELS = setOf("AA", "AO", "AW", "AY", "EY", "IY", "OW", "OY", "UW")
        private val STOPS = setOf("P", "B", "T", "D", "K", "G")
        private val FRICATIVES = setOf("F", "V", "TH", "DH", "S", "Z", "SH", "ZH", "HH")
        private val AFFRICATES = setOf("CH", "JH")
        private val NASALS = setOf("M", "N", "NG")
        private val DIGRAPHS = mapOf("th" to "TH", "sh" to "SH", "ch" to "CH", "ph" to "F", "ng" to "NG", "ck" to "K", "gh" to "HH", "wh" to "W")

        /**
         * The keys to try for a word, best first: the word itself in lower case with straight apostrophes, then without a
         * possessive ("Rysn's" → "rysn"), then without apostrophes at its edges. The app looks all of them up at once.
         */
        fun lookupKeys(word: String): List<String> {
            val key = word.lowercase().replace('’', '\'')
            return buildList {
                add(key)
                if (key.endsWith("'s") && key.length > 2) add(key.dropLast(2))
                val trimmed = key.trim('\'')
                if (trimmed != key && trimmed.isNotEmpty()) add(trimmed)
            }.distinct()
        }

        /** Every key to look up for [texts] (the app asks the database for these in one go). */
        fun keysIn(texts: Iterable<String>): Set<String> = buildSet {
            for (t in texts) for (m in WORD.findAll(t)) if (m.value.none(Char::isDigit)) addAll(lookupKeys(m.value))
        }
    }
}
