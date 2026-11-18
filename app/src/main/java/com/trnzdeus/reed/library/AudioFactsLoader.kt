package com.trnzdeus.reed.library

import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.epub.SentenceId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Looks up a book's [AudioFacts] (audio lengths, chapters, where the bookmark is in the audio) for the Library and the
 * player pill, so both show the same numbers. Lengths and chapters don't change, so they're remembered per book; the
 * bookmark's place is looked up each time (it moves).
 *
 * @param loadAudioFacts lengths + chapters (slow-ish: reads the files), null if the audio can't be read
 * @param audioPlaceOf where a sentence is in the audio (sync map, else its chapter's start), null if unknown
 */
class AudioFactsLoader(
    private val loadAudioFacts: suspend (bookId: String) -> AudioFacts?,
    private val audioPlaceOf: suspend (bookId: String, sentence: SentenceId, chapters: List<BookChapter>) -> Long? = { _, _, _ -> null },
) {
    private val cache = HashMap<String, AudioFacts?>()
    private val lock = Mutex()

    /** Forgets [bookId]'s lengths and chapters (Step 43: it gained its other half, so its chapters are found again). */
    suspend fun forget(bookId: String) = lock.withLock { cache.keys.removeAll { it.startsWith("$bookId#") } }

    suspend fun factsFor(book: Book): AudioFacts? {
        val key = "${book.id}#${book.audioFileCount}"
        val facts = lock.withLock {
            if (cache.containsKey(key)) cache[key] else {
                val loaded = try {
                    withContext(Dispatchers.IO) { loadAudioFacts(book.id) }
                } catch (e: Exception) {
                    null
                }
                // Not remembered while the chapters aren't known yet (they may be found later)
                if (loaded != null && loaded.chapters.isNotEmpty()) cache[key] = loaded
                loaded
            }
        } ?: return null
        val bookmark = book.bookmark ?: return facts
        val place = try {
            withContext(Dispatchers.IO) { audioPlaceOf(book.id, bookmark, facts.chapters) }
        } catch (e: Exception) {
            null
        }
        return facts.copy(bookmarkMs = place)
    }
}
