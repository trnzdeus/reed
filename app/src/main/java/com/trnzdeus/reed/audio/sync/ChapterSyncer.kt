package com.trnzdeus.reed.audio.sync

import android.os.SystemClock
import android.util.Log
import com.trnzdeus.reed.audio.AudioFiles
import com.trnzdeus.reed.audio.ChapterLoader
import com.trnzdeus.reed.audio.analysis.LoudnessMeter
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.data.SentenceStart
import com.trnzdeus.reed.data.SyncStore
import com.trnzdeus.reed.data.SyncedChapter
import com.trnzdeus.reed.epub.EpubFile
import com.trnzdeus.reed.epub.TableOfContents
import com.trnzdeus.reed.sync.align.PauseRhythmAligner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** How the sync of one audio chapter stands. */
sealed interface SyncStatus {
    /** Measuring + aligning; [progress] 0…1. */
    data class Syncing(val progress: Float) : SyncStatus
    data object Synced : SyncStatus
    /** Nothing to sync: an audio-only chapter (credits, intro). */
    data object NoText : SyncStatus
    data class Failed(val reason: String) : SyncStatus
}

/** [status] of audio chapter [audioChapter] of [bookId]. */
data class ChapterSyncState(val bookId: String, val audioChapter: Int, val status: SyncStatus)

/** An audio chapter's text: the pages it reads and their sentences. */
class ChapterSentences(val pages: IntRange, val sentences: List<BookSentence>)

/**
 * Syncs one audio chapter at a time: measures its loudness (Step 19), aligns its sentences to the pauses (Step 18) and
 * saves every sentence's start in the sync map. Runs in the background on [scope]; asking for another chapter cancels
 * the one in progress.
 */
class ChapterSyncer(
    private val repository: LibraryRepository,
    private val chapterLoader: ChapterLoader,
    private val store: SyncStore,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<ChapterSyncState?>(null)
    /** The chapter asked for most recently, and how its sync stands. */
    val state: StateFlow<ChapterSyncState?> = _state.asStateFlow()

    private var job: Job? = null
    private var jobKey: Pair<String, Int>? = null

    /** Stops syncing [bookId] if that's what is running (the book is being removed). */
    fun cancel(bookId: String) {
        if (jobKey?.first != bookId) return
        job?.cancel()
        job = null
        jobKey = null
    }

    /** Makes sure [audioChapter] of [bookId] is synced (does nothing if it already is, or is being synced). [force] = redo. */
    fun ensureSynced(bookId: String, audioChapter: Int, force: Boolean = false) {
        val key = bookId to audioChapter
        if (!force && key == jobKey && job?.isActive == true) return
        job?.cancel()
        jobKey = key
        job = scope.launch {
            fun post(status: SyncStatus) {
                if (jobKey == key) _state.value = ChapterSyncState(bookId, audioChapter, status)
            }
            try {
                val chapters = chapterLoader.chapters(bookId)
                val chapter = chapters.getOrNull(audioChapter) ?: return@launch post(SyncStatus.NoText)
                if (chapter.epubChapter == null) return@launch post(SyncStatus.NoText)
                if (!force && ChapterText.isUpToDate(store.syncedChapter(bookId, audioChapter), chapter)) {
                    return@launch post(SyncStatus.Synced)
                }
                post(SyncStatus.Syncing(0f))

                val text = chapterSentences(bookId, chapter.epubChapter!!) ?: return@launch post(SyncStatus.Failed("Couldn't read the book"))
                if (text.sentences.isEmpty()) return@launch post(SyncStatus.NoText)
                val book = repository.bookForListening(bookId) ?: return@launch post(SyncStatus.Failed("Book not found"))
                val durations = withContext(Dispatchers.IO) {
                    book.audioFiles.map { AudioFiles.durationOf(it) ?: error("Unknown length: ${it.name}") }
                }

                // 1. Loudness every 10 ms (most of the time)
                // Progress at most once per whole percent: every update redraws the Player, and drawing competes with the
                // decoding for the processor (measured: redrawing all the time halved the speed)
                var shownPercent = 0
                val loudness = LoudnessMeter().measure(book.audioFiles, durations, chapter.startMs, chapter.endMs) { p ->
                    val percent = (p * 97).toInt()
                    if (percent > shownPercent) {
                        shownPercent = percent
                        post(SyncStatus.Syncing(percent / 100f))
                    }
                }
                // 2. Sentences ↔ pauses
                val alignStart = SystemClock.elapsedRealtime()
                val aligned = withContext(Dispatchers.Default) {
                    PauseRhythmAligner.align(
                        loudness.frames,
                        ChapterText.forAligner(text.sentences),
                        firstStartWindowMs = ChapterText.firstStartWindowMs(chapters, audioChapter),
                    )
                }
                val alignMs = SystemClock.elapsedRealtime() - alignStart
                // 3. Save: audio time of the whole book = the chapter's start + where the aligner placed the sentence
                val starts = aligned.map { SentenceStart(it.id, chapter.startMs + it.startMs) }
                store.save(
                    bookId,
                    SyncedChapter(
                        audioChapter, chapter.startMs, chapter.endMs, PauseRhythmAligner.ENGINE_VERSION, System.currentTimeMillis(),
                        starts.size, loudness.decodeMs, alignMs,
                    ),
                    text.pages,
                    starts,
                )
                Log.i(
                    TAG,
                    "Synced audio chapter $audioChapter (pages ${text.pages}): ${starts.size} sentences, " +
                        "${loudness.audioMs / 1000} s of audio; loudness ${loudness.decodeMs} ms + aligning $alignMs ms",
                )
                post(SyncStatus.Synced)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't sync audio chapter $audioChapter", e)
                post(SyncStatus.Failed(e.message ?: e.javaClass.simpleName))
            }
        }
    }

    /** The pages and sentences an audio chapter starting at EPUB page [firstPage] reads (null if the EPUB can't be read). */
    suspend fun chapterSentences(bookId: String, firstPage: Int): ChapterSentences? = withContext(Dispatchers.IO) {
        val epubFile = repository.bookForReading(bookId)?.epubFile?.takeIf(File::exists) ?: return@withContext null
        EpubFile.open(epubFile).use { epub ->
            val chapters = epub.chapters().toList()
            val toc = epub.tableOfContents().ifEmpty { TableOfContents.fromSpine(chapters) }
            val pages = ChapterText.pagesFor(firstPage, ChapterText.sectionStarts(chapters, toc), chapters.size)
            ChapterSentences(pages, ChapterText.sentences(chapters, pages))
        }
    }

    private companion object {
        const val TAG = "ChapterSyncer"
    }
}
