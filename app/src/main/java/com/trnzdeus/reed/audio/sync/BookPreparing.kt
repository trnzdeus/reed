package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.audio.ChapterLoader
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.data.PrepareMode
import com.trnzdeus.reed.data.SyncStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest

/**
 * One book's chapters as the Chapters panel shows them (Step 31): which are ready, which one is being prepared and how
 * far, the book's mode, and this phone's measured syncing speed (for "~2 min").
 */
data class Readiness(
    val ready: Set<Int>,
    val working: Int?,
    val progress: Float,
    val mode: PrepareMode,
    val timesRealTime: Double,
    /** Step 41h: chapters whose every try failed (the panel shows "Couldn't prepare" and "Retry"). */
    val failed: Set<Int> = emptySet(),
)

/** What the Book screen does with preparing: watch a book's readiness, change its mode, pick chapters, re-sync one. */
class BookPreparing(
    private val queue: SyncQueue,
    private val store: SyncStore,
    private val repository: LibraryRepository,
    private val chapterLoader: ChapterLoader,
    /** Starts the background work (WorkManager), which prepares picked chapters too. */
    private val schedule: () -> Unit,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun readiness(bookId: String): Flow<Readiness> {
        val mode = repository.books().map { books -> books.firstOrNull { it.id == bookId }?.prepareMode ?: PrepareMode.AUTOMATIC }
            .distinctUntilChanged()
        // Looked up again whenever a chapter is saved (finished goes up)
        val saved = queue.finished.mapLatest {
            val chapters = chapterLoader.chapters(bookId)
            val ready = store.syncedChapters(bookId)
                .filter { s -> chapters.getOrNull(s.audioChapter)?.let { it.startMs == s.startMs && it.endMs == s.endMs } == true }
                .map { it.audioChapter }.toSet()
            ready to PrepareEstimate.timesRealTime(store.latestSynced(PrepareEstimate.RECENT))
        }
        val failed = queue.failed.map { all -> all.filter { it.first == bookId }.map { it.second }.toSet() }.distinctUntilChanged()
        return combine(saved, mode, queue.working, failed) { (ready, speed), m, w, f ->
            val mine = w?.takeIf { it.bookId == bookId }
            Readiness(ready, mine?.audioChapter, mine?.progress ?: 0f, m, speed, f)
        }
    }

    suspend fun setMode(bookId: String, mode: PrepareMode) {
        repository.setPrepareMode(bookId, mode)
        queue.kick()
        schedule()
    }

    /** "Prepare 6 chapters": they're prepared in the background (the battery switches apply), in reading order. */
    suspend fun prepare(bookId: String, audioChapters: List<Int>) {
        store.request(bookId, audioChapters, resync = false)
        queue.kick()
        schedule()
    }

    /** Step 41h: "Retry" on a chapter that couldn't be prepared: tried again now. */
    fun retry(bookId: String, audioChapter: Int) {
        queue.retry(bookId, audioChapter)
        schedule()
    }

    /** "Re-sync this chapter": synced again; its old sync is used until the new one is saved. */
    suspend fun resync(bookId: String, audioChapter: Int) {
        store.request(bookId, listOf(audioChapter), resync = true)
        queue.kick()
        schedule()
    }
}
