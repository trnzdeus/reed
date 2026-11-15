package com.trnzdeus.reed.sync.align

import java.io.File

/**
 * CMUdict for the Mac tests (Step 40): the same file `tools/build-dictionary.py` downloads into the git-ignored
 * `tools/dictionary-src/` (`python3 tools/build-dictionary.py --fetch-only` gets it alone), read with the SAME rules as
 * that script uses for the app's database (first pronunciation only, words matching `^[a-z][a-z'\-]*$`), so the tests
 * see exactly the phonemes the app gets. Null when the file isn't there (CI).
 */
internal object CmuDict {
    private val WORD = Regex("^[a-z][a-z'\\-]*$")

    val file: File = File(System.getProperty("user.dir")).parentFile.resolve("tools/dictionary-src/cmudict.dict")

    val pronunciations: Pronunciations? by lazy {
        if (!file.exists()) return@lazy null
        val map = HashMap<String, String>(140_000)
        file.forEachLine { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) return@forEachLine
            val parts = line.split(Regex("\\s+"))
            val word = parts[0]
            if ('(' in word || !WORD.matches(word)) return@forEachLine
            map[word] = parts.drop(1).joinToString(" ")
        }
        MapPronunciations(map)
    }
}
