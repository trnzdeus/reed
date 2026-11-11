package com.trnzdeus.reed.epub.words

/**
 * A pronunciation spelling anyone can read ("pruh-NUN-see-ay-shun" style) from the CMU Pronouncing Dictionary's sounds
 * (ARPAbet: "P R OW0 N AH2 N S IY0 EY1 SH AH0 N"; a vowel's digit is its stress, 1 = the main one):
 * 1. every vowel sound is the middle of a syllable;
 * 2. the consonants between two vowels go to the next syllable as far as an English syllable can start with them
 *    ("pr", "st", "str"…), the rest stay at the end of the syllable before ("N | S": "nun-see");
 * 3. each sound becomes letters from a fixed table (SH → "sh", IY → "ee", AH → "u", or "uh" at a syllable's end);
 * 4. the syllable with the main stress is written in capitals, and the syllables are joined with "-".
 */
object PronunciationSpelling {

    private val VOWELS = setOf("AA", "AE", "AH", "AO", "AW", "AY", "EH", "ER", "EY", "IH", "IY", "OW", "OY", "UH", "UW")

    private val CONSONANT_LETTERS = mapOf(
        "B" to "b", "CH" to "ch", "D" to "d", "DH" to "th", "F" to "f", "G" to "g", "HH" to "h", "JH" to "j", "K" to "k",
        "L" to "l", "M" to "m", "N" to "n", "NG" to "ng", "P" to "p", "R" to "r", "S" to "s", "SH" to "sh", "T" to "t",
        "TH" to "th", "V" to "v", "W" to "w", "Y" to "y", "Z" to "z", "ZH" to "zh",
    )

    /** Consonant groups an English syllable can start with (besides any single consonant but NG). */
    private val ONSETS = setOf(
        "P R", "P L", "B R", "B L", "T R", "D R", "K R", "K L", "G R", "G L", "F R", "F L", "TH R", "SH R",
        "S P", "S T", "S K", "S M", "S N", "S L", "S W", "T W", "D W", "K W", "G W", "TH W",
        "S P R", "S T R", "S K R", "S P L", "S K W", "P Y", "B Y", "K Y", "F Y", "M Y", "HH Y", "V Y",
    )

    private data class Syllable(val onset: List<String>, val vowel: String, val stress: Char, val coda: MutableList<String>)

    /** The spelling of [arpabet] (sounds separated by spaces); null if it has no vowel. */
    fun of(arpabet: String): String? {
        val sounds = arpabet.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val vowelAt = sounds.indices.filter { sounds[it].trimEnd('0', '1', '2') in VOWELS }
        if (vowelAt.isEmpty()) return null
        val syllables = ArrayList<Syllable>()
        var onset = sounds.subList(0, vowelAt.first())
        for ((n, v) in vowelAt.withIndex()) {
            val vowel = sounds[v]
            val next = vowelAt.getOrNull(n + 1)
            val between = sounds.subList(v + 1, next ?: sounds.size)
            // Out of the consonants before the next vowel, the longest legal start goes to the next syllable
            val toNext = if (next == null) 0 else (between.size downTo 0).first { k -> isOnset(between.takeLast(k)) }
            val coda = between.dropLast(toNext).toMutableList()
            syllables += Syllable(onset, vowel.trimEnd('0', '1', '2'), vowel.lastOrNull()?.takeIf(Char::isDigit) ?: '0', coda)
            onset = between.takeLast(toNext)
        }
        return syllables.joinToString("-") { s ->
            val text = s.onset.joinToString("") { CONSONANT_LETTERS[it].orEmpty() } + vowelLetters(s) +
                s.coda.joinToString("") { CONSONANT_LETTERS[it].orEmpty() } + if (s.vowel == "AY" && s.coda.isNotEmpty() && s.onset.isNotEmpty()) "e" else ""
            if (s.stress == '1' && syllables.size > 1) text.uppercase() else text
        }
    }

    private fun isOnset(cluster: List<String>): Boolean = when (cluster.size) {
        0 -> true
        1 -> cluster[0] != "NG"
        else -> cluster.joinToString(" ") in ONSETS
    }

    private fun vowelLetters(s: Syllable): String {
        val open = s.coda.isEmpty()
        return when (s.vowel) {
            "AA" -> "ah"
            "AE" -> "a"
            "AH" -> if (open) "uh" else "u"
            "AO" -> "aw"
            "AW" -> "ow"
            "AY" -> if (s.onset.isEmpty()) "eye" else "y"
            "EH" -> if (open) "eh" else "e"
            "ER" -> "ur"
            "EY" -> "ay"
            "IH" -> if (open) "ih" else "i"
            "IY" -> "ee"
            "OW" -> "oh"
            "OY" -> "oy"
            "UH" -> "uu"
            "UW" -> "oo"
            else -> ""
        }
    }
}
