package com.trnzdeus.reed.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.trnzdeus.reed.epub.words.BaseForm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** One meaning: its part of speech ("noun", "verb", "adjective", "adverb") and a short definition. */
data class WordSense(val partOfSpeech: String, val definition: String)

/**
 * What the dictionary says about a word: its [headword] (the base form: "warp" for "warped"), [from] = the word as it
 * was in the book when that differs, CMUdict's sounds ([phonemes], ARPAbet), and up to three [senses]. [known] = false
 * for a word the dictionary doesn't have (then [headword] is the word itself, and there are no senses).
 */
data class DictionaryEntry(
    val headword: String,
    val from: String?,
    val known: Boolean,
    val phonemes: String?,
    val senses: List<WordSense>,
)

/**
 * Reed's built-in dictionary (Step 34): Open English WordNet's definitions and the CMU Pronouncing Dictionary's
 * sounds, in one SQLite file built on the Mac (tools/build-dictionary.py) and shipped inside the app. Nothing is ever
 * downloaded. The file is copied out of the app once per version (SQLite can't read it inside the APK) and then only
 * read.
 */
class Dictionary(private val context: Context) {

    private val lock = Mutex()
    private var db: SQLiteDatabase? = null

    /** The database, copied out of the app the first time (and after an update that changed it). */
    suspend fun database(): SQLiteDatabase = lock.withLock {
        db?.let { return it }
        withContext(Dispatchers.IO) {
            val version = context.assets.open("$FOLDER/version.txt").bufferedReader().use { it.readText().trim() }
            val file = File(context.noBackupFilesDir, "dictionary-$version.db")
            if (!file.exists()) {
                val part = File(file.path + ".part")
                context.assets.open("$FOLDER/dictionary.db").use { input -> part.outputStream().use { input.copyTo(it) } }
                part.renameTo(file)
            }
            // Older copies (from earlier versions) are no longer needed
            context.noBackupFilesDir.listFiles { f -> f.name.startsWith("dictionary-") && f.name != file.name }?.forEach { it.delete() }
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
        }.also { db = it }
    }

    /** The base form rules, asking the database word by word (quick enough for one word: a handful of indexed lookups). */
    private fun baseForm(d: SQLiteDatabase) = BaseForm(
        isHeadword = { w -> d.rawQuery("SELECT 1 FROM lemma WHERE word = ?", arrayOf(w)).use { it.moveToFirst() } },
        irregular = { w ->
            d.rawQuery("SELECT l.word FROM exception e JOIN lemma l ON l.id = e.lemma_id WHERE e.form = ? ORDER BY l.word", arrayOf(w))
                .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        },
        onlyAdjective = { w ->
            d.rawQuery("SELECT 1 FROM lemma l WHERE l.word = ? AND NOT EXISTS (SELECT 1 FROM sense s WHERE s.lemma_id = l.id AND s.pos <> 'a')", arrayOf(w))
                .use { it.moveToFirst() }
        },
    )

    /** Everything the word card shows about [word] (as it was in the book). */
    suspend fun lookup(word: String): DictionaryEntry {
        val d = database()
        return withContext(Dispatchers.IO) {
            val began = android.os.SystemClock.elapsedRealtime()
            val tidy = BaseForm.tidy(word)
            val found = baseForm(d).of(word)
            val senses = if (!found.known) emptyList() else d.rawQuery(
                "SELECT s.pos, df.text FROM lemma l JOIN sense s ON s.lemma_id = l.id JOIN definition df ON df.id = s.definition_id " +
                    "WHERE l.word = ? ORDER BY s.rank",
                arrayOf(found.base),
            ).use { c -> buildList { while (c.moveToNext()) add(WordSense(partOfSpeech(c.getString(0)), c.getString(1))) } }
            val phonemes = phonemesOf(d, found.base) ?: phonemesOf(d, tidy)
            DictionaryEntry(found.base, tidy.takeIf { found.known && it != found.base }, found.known && senses.isNotEmpty(), phonemes.takeIf { found.known }, senses)
                .also { android.util.Log.i("WordCard", "Dictionary: \"$word\" in ${android.os.SystemClock.elapsedRealtime() - began} ms") }
        }
    }

    /**
     * The phonemes of many words at once (Step 40: how long each word takes to say): [keys] are exact table keys (lower
     * case, straight apostrophes; the word itself, not its base form: "walked" has its own entry). A few batched queries
     * on the indexed key, so a chapter's 1–3 thousand distinct words take a few milliseconds.
     */
    suspend fun phonemesFor(keys: Collection<String>): Map<String, String> {
        if (keys.isEmpty()) return emptyMap()
        val d = database()
        return withContext(Dispatchers.IO) {
            val out = HashMap<String, String>(keys.size)
            for (batch in keys.distinct().chunked(500)) {
                val marks = batch.joinToString(",") { "?" }
                d.rawQuery("SELECT word, arpabet FROM phonemes WHERE word IN ($marks)", batch.toTypedArray()).use { c ->
                    while (c.moveToNext()) out[c.getString(0)] = c.getString(1)
                }
            }
            out
        }
    }

    private fun phonemesOf(d: SQLiteDatabase, w: String): String? =
        d.rawQuery("SELECT arpabet FROM phonemes WHERE word = ?", arrayOf(w)).use { if (it.moveToFirst()) it.getString(0) else null }

    /**
     * The base form rules with the whole headword list in memory (for building a book's word index: tens of thousands
     * of words in a few seconds). About 80,000 short words; dropped again when indexing is done.
     */
    suspend fun fastBaseForm(): BaseForm {
        val d = database()
        return withContext(Dispatchers.IO) {
            val lemmas = HashSet<String>(100_000)
            d.rawQuery("SELECT word FROM lemma", null).use { c -> while (c.moveToNext()) lemmas += c.getString(0) }
            val irregular = HashMap<String, MutableList<String>>()
            d.rawQuery("SELECT e.form, l.word FROM exception e JOIN lemma l ON l.id = e.lemma_id ORDER BY l.word", null).use { c ->
                while (c.moveToNext()) irregular.getOrPut(c.getString(0)) { mutableListOf() } += c.getString(1)
            }
            val adjectives = HashSet<String>()
            d.rawQuery("SELECT l.word FROM lemma l WHERE NOT EXISTS (SELECT 1 FROM sense s WHERE s.lemma_id = l.id AND s.pos <> 'a')", null)
                .use { c -> while (c.moveToNext()) adjectives += c.getString(0) }
            BaseForm(lemmas::contains, { irregular[it].orEmpty() }, adjectives::contains)
        }
    }

    companion object {
        private const val FOLDER = "dictionary"

        fun partOfSpeech(code: String): String = when (code) {
            "n" -> "noun"
            "v" -> "verb"
            "a", "s" -> "adjective"
            "r" -> "adverb"
            else -> code
        }
    }
}
