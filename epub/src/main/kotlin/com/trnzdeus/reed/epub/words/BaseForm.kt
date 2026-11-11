package com.trnzdeus.reed.epub.words

/** A word's dictionary form: [base], and whether the dictionary knows it ([known] = false keeps the word as it is). */
data class BaseFormResult(val base: String, val known: Boolean)

/**
 * Finds a word's base form ("warped" → "warp", "mice" → "mouse") the way WordNet's own "morphy" does, so the word
 * card shows the dictionary entry and the mentions find every form of a word:
 * 1. tidy it: small letters, straight apostrophes, no possessive ("Lopen's" → "lopen");
 * 2. is it a headword already? Then that's it, unless it's only an adjective made from another word ("warped",
 *    "older"): then the word it's made from wins ("warp", "old"), as the word card shows the base form;
 * 3. is it an irregular form WordNet lists ("went" → "go")?
 * 4. else try taking off endings, the noun rules, then the verb rules, then the adjective rules, and keep the first
 *    result that is a real headword ("stopped" → "stopp"? no → "stop").
 * A word none of that finds (an invented word like "spren") keeps its own tidied form and counts as not known.
 *
 * @param isHeadword whether the dictionary has this word (as typed by the rules: small letters)
 * @param irregular WordNet's irregular-form list: the headwords a form belongs to
 * @param onlyAdjective whether a headword is only ever an adjective in the dictionary ("warped": yes, "building": no)
 */
class BaseForm(
    private val isHeadword: (String) -> Boolean,
    private val irregular: (String) -> List<String>,
    private val onlyAdjective: (String) -> Boolean = { false },
) {

    fun of(word: String): BaseFormResult {
        val w = tidy(word)
        if (w.isEmpty()) return BaseFormResult(w, false)
        if (isHeadword(w)) {
            if (onlyAdjective(w)) reduce(w)?.let { return BaseFormResult(it, true) }
            return BaseFormResult(w, true)
        }
        return reduce(w)?.let { BaseFormResult(it, true) } ?: BaseFormResult(w, false)
    }

    /** The headword [w] comes from: an irregular form, or an ending taken off; null if there's none. */
    private fun reduce(w: String): String? {
        irregular(w).firstOrNull { it != w }?.let { return it }
        for ((suffix, replacement) in RULES) {
            if (!w.endsWith(suffix)) continue
            val stem = w.dropLast(suffix.length)
            val candidate = stem + replacement
            if (candidate.length < 2) continue
            if (candidate != w && isHeadword(candidate)) return candidate
            // A doubled last letter before -ed, -ing, -er, -est: "stopped" → "stop", "bigger" → "big"
            if (replacement.isEmpty() && suffix in DOUBLING && stem.length >= 3 && stem.last() == stem[stem.length - 2]) {
                val single = stem.dropLast(1)
                if (isHeadword(single)) return single
            }
        }
        return null
    }

    companion object {
        /** WordNet's endings: nouns, then verbs, then adjectives (each: the ending, and what goes back on). */
        private val RULES = listOf(
            "s" to "", "ses" to "s", "xes" to "x", "zes" to "z", "ches" to "ch", "shes" to "sh", "men" to "man", "ies" to "y",
            "ies" to "y", "es" to "e", "es" to "", "ed" to "e", "ed" to "", "ing" to "e", "ing" to "",
            "er" to "", "est" to "", "er" to "e", "est" to "e",
        )
        private val DOUBLING = setOf("ed", "ing", "er", "est")

        /** Small letters, straight apostrophes, no apostrophes at the ends, no possessive 's. */
        fun tidy(word: String): String {
            var w = word.lowercase().replace('’', '\'').trim('\'', '-')
            if (w.endsWith("'s")) w = w.dropLast(2)
            return w.trim('\'', '-')
        }
    }
}
