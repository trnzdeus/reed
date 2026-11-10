package com.trnzdeus.reed

import com.trnzdeus.reed.audio.AudioFiles
import com.trnzdeus.reed.audio.AudioOutputMonitor
import com.trnzdeus.reed.audio.ChapterSync
import com.trnzdeus.reed.audio.sync.SentencePlace
import com.trnzdeus.reed.audio.sync.SyncTimeline
import com.trnzdeus.reed.library.AudioFacts
import com.trnzdeus.reed.library.AudioFactsLoader
import android.app.Application
import com.trnzdeus.reed.audio.ChapterLoader
import com.trnzdeus.reed.audio.ReedAudioPlayer
import com.trnzdeus.reed.audio.sync.AppSyncSource
import com.trnzdeus.reed.audio.sync.BatteryState
import com.trnzdeus.reed.audio.sync.BookPreparing
import com.trnzdeus.reed.audio.sync.ChapterSyncer
import com.trnzdeus.reed.audio.sync.PrepareSyncWorker
import com.trnzdeus.reed.audio.sync.SyncQueue
import com.trnzdeus.reed.data.SyncStore
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.data.ReedData
import com.trnzdeus.reed.data.BookStorage
import com.trnzdeus.reed.library.BookRemoval
import com.trnzdeus.reed.data.SettingsRepository
import com.trnzdeus.reed.data.importing.BookImporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Created by Android once, before any screen, and lives as long as the app runs.
 * This is where the app's shared parts are built and connected ("wiring"), so every screen
 * uses the SAME database instead of each opening its own.
 */
class ReedApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        // Prepare any chapters not synced yet, in the background (does nothing if there are none, or it's running)
        PrepareSyncWorker.schedule(this)
        audioOutput // starts watching the audio output, so every change is logged
    }

    private val data: ReedData by lazy { ReedData(this) }

    val libraryRepository: LibraryRepository get() = data.libraryRepository

    val bookImporter: BookImporter get() = data.bookImporter

    val settingsRepository: SettingsRepository get() = data.settingsRepository

    /**
     * For small jobs that must finish even after a screen has closed, like saving the reading position
     * when you leave the Reader. (A screen's own jobs are cancelled the moment it closes.)
     */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The screens' remote control for the background playback service. Created the first time it's needed. */
    val audioPlayer: ReedAudioPlayer by lazy { ReedAudioPlayer(this, libraryRepository, chapterLoader, syncQueue, data.syncStore) }

    /** Finds each book's audio chapters (once) and matches them to the EPUB. */
    val chapterLoader: ChapterLoader by lazy { ChapterLoader(libraryRepository, data.chapterStore) }

    /** Removes books for good (their database rows and Reed's copies of the files). */
    val bookStorage: BookStorage get() = data.bookStorage

    /** "Remove" with Undo: hides a book, and only deletes it once the Undo time is up. */
    val bookRemoval: BookRemoval by lazy {
        BookRemoval(appScope) { bookId ->
            syncQueue.cancel(bookId) // nothing may still be writing its sync map
            chapterSyncer.cancel(bookId)
            bookStorage.remove(bookId)
        }
    }

    /** The sync map: where every sentence starts in the audio. */
    val syncStore: SyncStore get() = data.syncStore

    /** Audio lengths, chapters and bookmark places for the Library and the player pill (the same numbers in both). */
    val audioFacts: AudioFactsLoader by lazy {
        AudioFactsLoader(
            loadAudioFacts = { bookId ->
                val files = libraryRepository.bookForListening(bookId)?.audioFiles.orEmpty()
                if (files.isEmpty()) null else AudioFacts(files.map(AudioFiles::durationOf), chapterLoader.chapters(bookId))
            },
            audioPlaceOf = { bookId, sentence, chapters ->
                // The sync map of the bookmark's audio chapter (empty if it isn't synced yet: then its chapter start)
                val audioChapter = ChapterSync.audioChapterFor(chapters, sentence.chapter)
                val pages = audioChapter?.let { ChapterSync.spineRangeFor(chapters, it) }
                val timeline = pages?.let { SyncTimeline(syncStore.sentenceStarts(bookId, it)) }
                SentencePlace.audioFor(sentence, chapters, timeline)
            },
        )
    }

    /** Syncs one chapter (used by [syncQueue]; the developer screen also uses it directly). */
    val chapterSyncer: ChapterSyncer by lazy { ChapterSyncer(libraryRepository, chapterLoader, data.syncStore, appScope) }

    /** The audio output and the delay Android reports for it (developer readout; logged when it changes). */
    val audioOutput: AudioOutputMonitor by lazy { AudioOutputMonitor(this) }

    /** The Chapters panel's preparing: readiness, a book's mode, "Prepare…" and "Re-sync" (Step 31). */
    val bookPreparing: BookPreparing by lazy {
        BookPreparing(syncQueue, data.syncStore, libraryRepository, chapterLoader, schedule = { PrepareSyncWorker.schedule(this) })
    }

    /** Prepares chapters before you reach them: the one playing first, then the next, then the rest (Step 30). */
    val syncQueue: SyncQueue by lazy {
        SyncQueue(
            AppSyncSource(
                libraryRepository, chapterLoader, chapterSyncer, data.syncStore,
                hiddenBooks = { bookRemoval.hidden.value },
                settings = { settingsRepository.preparingNow() },
                battery = { BatteryState.read(this) },
            ),
            appScope,
            log = AppSyncSource::log,
        )
    }
}
