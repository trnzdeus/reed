package com.trnzdeus.reed.audio.sync

import android.os.Process
import android.util.Log
import com.trnzdeus.reed.audio.ChapterLoader
import com.trnzdeus.reed.audio.analysis.LoudnessMeter
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.data.PrepareSettings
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
    /** The battery switches. */
    private val settings: suspend () -> PrepareSettings,
    /** The battery level (0–100, null = unknown) and whether it's charging. */
    private val battery: () -> Pair<Int?, Boolean>,
    /** Step 52: the words in pictures; null = off. */
    private val picturePass: PicturePass? = null,
    /** R3: the chapter-opening listening check; null = off. */
    private val openingPass: OpeningPass? = null,
) : SyncQueue.Source {

    override suspend fun openingNeeded(bookId: String): Boolean = openingPass?.needed(bookId) ?: false

    override suspend fun opening(bookId: String, waitedFor: Boolean): SyncStatus =
        openingPass?.run(bookId, if (waitedFor) Dispatchers.Default else background) ?: SyncStatus.Synced

    override fun doubted(bookId: String, chapter: BookChapter?, status: SyncStatus): SyncStatus = OpeningDoubts.apply(bookId, chapter, status)

    override suspend fun books(): List<Book> {
        val hidden = hiddenBooks()
        return repository.books().first().filter { it.audioFileCount > 0 && it.id !in hidden }
    }

    override suspend fun chapters(bookId: String): List<BookChapter> = chapterLoader.chapters(bookId)

    override suspend fun synced(bookId: String): List<SyncedChapter> = store.syncedChapters(bookId)

    override suspend fun sync(bookId: String, audioChapter: Int, waitedFor: Boolean, force: Boolean, post: (SyncStatus) -> Unit): SyncStatus {
        val began = android.os.SystemClock.elapsedRealtime()
        SyncLog.record(bookId, com.trnzdeus.reed.data.SyncLogKind.STATUS, "audio_ch" to audioChapter, "state" to SyncLog.PREPARING, "force" to if (force) 1 else 0)
        val status = syncOne(bookId, audioChapter, waitedFor, force, post)
        // W10 detailed log: how the sync ended (numbers only), and its versions
        val s = if (status is SyncStatus.Failed) null else runCatching { store.syncedChapter(bookId, audioChapter) }.getOrNull()
        SyncLog.record(
            bookId, com.trnzdeus.reed.data.SyncLogKind.STATUS, "audio_ch" to audioChapter,
            "state" to if (status is SyncStatus.Failed) SyncLog.FAILED else SyncLog.SYNCED, "took_ms" to android.os.SystemClock.elapsedRealtime() - began,
            "sentences" to s?.sentenceCount, "words" to s?.words, "start_ms" to s?.startMs, "end_ms" to s?.endMs, "engine" to s?.engineVersion,
        )
        return status
    }

    private suspend fun syncOne(bookId: String, audioChapter: Int, waitedFor: Boolean, force: Boolean, post: (SyncStatus) -> Unit): SyncStatus =
        if (waitedFor) {
            syncer.syncOne(bookId, audioChapter, force = force, post = post)
        } else {
            syncer.syncOne(
                bookId, audioChapter, force = force,
                dispatcher = background, decodeDispatcher = background, maxDecoders = AHEAD_DECODERS, post = post,
            )
        }

    override val landmarksOn: Boolean get() = syncer.landmarksOn

    override suspend fun landmarks(bookId: String, audioChapter: Int, waitedFor: Boolean): SyncStatus =
        if (waitedFor) syncer.landmarkPass(bookId, audioChapter)
        else syncer.landmarkPass(bookId, audioChapter, dispatcher = background, decodeDispatcher = background, maxDecoders = AHEAD_DECODERS)

    override val wordsOn: Boolean get() = syncer.wordsOn
    override val startsOn: Boolean get() = syncer.startsOn

    override suspend fun words(bookId: String, audioChapter: Int, fromMs: Long?, toMs: Long?, waitedFor: Boolean): SyncStatus =
        if (waitedFor) syncer.wordPass(bookId, audioChapter, fromMs, toMs)
        else syncer.wordPass(bookId, audioChapter, fromMs, toMs, dispatcher = background, decodeDispatcher = background, maxDecoders = AHEAD_DECODERS)

    override val picturesOn: Boolean get() = picturePass != null

    override suspend fun picturesDone(bookId: String): Set<Int> = picturePass?.done(bookId) ?: emptySet()

    override suspend fun pictures(bookId: String, audioChapter: Int, waitedFor: Boolean): SyncStatus =
        picturePass?.run(bookId, audioChapter, if (waitedFor) Dispatchers.Default else background) ?: SyncStatus.Synced

    override suspend fun wordCoverage(bookId: String, audioChapter: Int): List<LongRange> = syncer.wordCoverage(bookId, audioChapter)

    override suspend fun burstAllowed(): Boolean {
        val battery = battery()
        return PrepareRules.burstAllowed(settings(), battery.first, battery.second)
    }

    override suspend fun requests(bookId: String): Map<Int, Boolean> = store.requests(bookId)

    override suspend fun clearRequest(bookId: String, audioChapter: Int) = store.clearRequest(bookId, audioChapter)

    override suspend fun aheadAllowed(): Boolean {
        val battery = battery()
        val settings = settings()
        val allowed = PrepareRules.aheadAllowed(settings, battery.first, battery.second)
        if (!allowed) log("Preparing ahead waits for ${PrepareRules.waitingFor(settings, battery.first, battery.second)}")
        return allowed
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
