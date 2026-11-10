package com.trnzdeus.reed.audio.sync

import android.os.Process
import android.util.Log
import com.trnzdeus.reed.audio.ChapterLoader
import com.trnzdeus.reed.audio.analysis.LoudnessMeter
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.data.SyncStore
import com.trnzdeus.reed.data.SyncedChapter
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import java.util.concurrent.Executors

/** The real [SyncQueue.Source]: Reed's library, chapters and sync map, and the [ChapterSyncer]. */
class AppSyncSource(
    private val repository: LibraryRepository,
    private val chapterLoader: ChapterLoader,
    private val syncer: ChapterSyncer,
    private val store: SyncStore,
    /** Books being removed (hidden in the Library): never prepared. */
    private val hiddenBooks: () -> Set<String>,
) : SyncQueue.Source {

    override suspend fun books(): List<Book> {
        val hidden = hiddenBooks()
        return repository.books().first().filter { it.audioFileCount > 0 && it.id !in hidden }
    }

    override suspend fun chapters(bookId: String): List<BookChapter> = chapterLoader.chapters(bookId)

    override suspend fun synced(bookId: String): List<SyncedChapter> = store.syncedChapters(bookId)

    override suspend fun sync(bookId: String, audioChapter: Int, waitedFor: Boolean, post: (SyncStatus) -> Unit): SyncStatus =
        if (waitedFor) {
            syncer.syncOne(bookId, audioChapter, post = post)
        } else {
            syncer.syncOne(
                bookId, audioChapter,
                dispatcher = background, decodeDispatcher = background, maxDecoders = AHEAD_DECODERS, post = post,
            )
        }

    companion object {
        /** Decoders at once on a chapter prepared ahead (a chapter you wait for gets all of them), leaving room for playback. */
        const val AHEAD_DECODERS = 2

        /** Low-priority threads for chapters prepared ahead: the system runs everything else first. */
        val background: CoroutineDispatcher = Executors.newFixedThreadPool(AHEAD_DECODERS + 1) { r ->
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                r.run()
            }, "reed-sync-ahead")
        }.asCoroutineDispatcher()

        fun log(message: String) {
            Log.i("SyncQueue", message)
        }
    }
}
