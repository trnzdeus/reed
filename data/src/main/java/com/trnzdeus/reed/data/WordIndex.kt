package com.trnzdeus.reed.data

import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.trnzdeus.reed.data.db.WordIndexDao
import com.trnzdeus.reed.data.db.WordIndexDoneEntity
import com.trnzdeus.reed.data.db.WordIndexEntity
import com.trnzdeus.reed.data.db.WordPlace
import com.trnzdeus.reed.data.db.TextShift
import com.trnzdeus.reed.epub.Block
import com.trnzdeus.reed.epub.EpubFile
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.epub.sentencesOrEmpty
import com.trnzdeus.reed.epub.textOrNull
import com.trnzdeus.reed.epub.words.BaseForm
import com.trnzdeus.reed.epub.words.Words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** One place a word appears in a book: its sentence, and where the word is inside that sentence. */
data class Mention(val sentence: SentenceId, val start: Int, val length: Int)

/**
 * The word index (Step 34): every word of a book, by base form, so the word card's "In this book" list is one quick
 * lookup. Built once per book on the phone (when it's imported; once for books already there), never downloaded.
 */
class WordIndex internal constructor(
    private val dao: WordIndexDao,
    private val dictionary: Dictionary,
    /** The book's EPUB file (null if it's gone). */
    private val epubOf: suspend (bookId: String) -> File?,
) {
    private val lock = Mutex()

    /** Every place a word with base form [base] appears in book [bookId], in reading order. */
    suspend fun mentions(bookId: String, base: String): List<Mention> =
        dao.places(bookId, base).map { p: WordPlace -> Mention(SentenceId(p.chapter, p.sentence), p.start, p.length) }

    suspend fun isBuilt(bookId: String): Boolean = dao.done(bookId)?.version == VERSION

    /** Builds [bookId]'s index unless it's there already (one book at a time, at low priority). */
    suspend fun buildIfNeeded(bookId: String) = lock.withLock {
        if (isBuilt(bookId)) return@withLock
        val file = epubOf(bookId) ?: return@withLock
        // Built before Step 41h's reader: saved offsets in sentences that now start with their decorated letter move along
        val readBeforeLetters = dao.done(bookId)?.version?.let { it < LETTERS_PUT_BACK } == true
        withContext(Dispatchers.IO) {
            val priority = Process.getThreadPriority(Process.myTid())
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            try {
                val began = SystemClock.elapsedRealtime()
                val base: BaseForm = dictionary.fastBaseForm()
                val rows = ArrayList<WordIndexEntity>(100_000)
                val shifts = mutableListOf<TextShift>()
                EpubFile.open(file).use { epub ->
                    epub.chapters().forEach { chapter ->
                        chapter.notes.forEach { Log.i(TAG, "$bookId: $it") }
                        chapter.blocks.forEach { block ->
                            if (block is Block.Paragraph) block.restoredSentence?.let {
                                shifts += TextShift(it.id.chapter, it.id.sentence, block.restored)
                            }
                            val text = block.textOrNull ?: return@forEach
                            block.sentencesOrEmpty.forEach { s ->
                                val sentence = text.substring(s.start, s.end.coerceAtMost(text.length))
                                Words.of(sentence).forEach { w ->
                                    val key = base.of(sentence.substring(w.start, w.end)).base
                                    if (key.isNotEmpty()) rows += WordIndexEntity(bookId, key, s.id.chapter, s.id.sentence, w.start, w.length)
                                }
                            }
                        }
                    }
                }
                val took = SystemClock.elapsedRealtime() - began
                dao.replace(bookId, rows, WordIndexDoneEntity(bookId, VERSION, rows.size, took), if (readBeforeLetters) shifts else emptyList())
                Log.i(TAG, "Indexed ${rows.size} words of $bookId in $took ms (saved after ${SystemClock.elapsedRealtime() - began} ms)" +
                    if (shifts.isEmpty()) "" else "; ${shifts.size} decorated first letters put back" +
                        if (readBeforeLetters) ", saved places in them moved along" else "")
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't index $bookId", e)
            } finally {
                Process.setThreadPriority(priority)
            }
        }
    }

    companion object {
        private const val TAG = "WordIndex"
        /** Bump when the way words are keyed changes: every book is indexed again. */
        // 3: decorated first letters ("drop caps") put back in the text (Step 41h)
        const val VERSION = 3
        /** The first version whose text has its decorated first letters (older indexes = older offsets). */
        const val LETTERS_PUT_BACK = 3
    }
}
