package com.trnzdeus.reed

import com.trnzdeus.reed.audio.AudioFiles
import com.trnzdeus.reed.audio.AudioOutputMonitor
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
import com.trnzdeus.reed.data.BookmarkStore
import com.trnzdeus.reed.data.HighlightStore
import com.trnzdeus.reed.data.Dictionary
import com.trnzdeus.reed.data.WordIndex
import com.trnzdeus.reed.audio.NarratorSentence
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.data.ReedData
import com.trnzdeus.reed.data.BookStorage
import com.trnzdeus.reed.library.BookRemoval
import com.trnzdeus.reed.data.SettingsRepository
import com.trnzdeus.reed.data.importing.BookImporter
import kotlinx.coroutines.CoroutineScope
import android.util.Log
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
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
        // (for the Step 35 check: logged next to Media3's own measurement of when the sound comes out)
        appScope.launch { audioOutput.output.collect { com.trnzdeus.reed.audio.PlaybackSmoothness.reportedLatencyMs = it.reportedLatencyMs } }
        // The dictionary is copied out of the app once (so the first word card opens at once), then every book gets its
        // word index: books already here once, each new import when it arrives (Step 34)
        appScope.launch {
            runCatching { dictionary.database() }.onFailure { Log.w("WordIndex", "Couldn't open the dictionary", it) }
            libraryRepository.books().map { books -> books.map { it.id }.toSet() }.distinctUntilChanged().collect { ids ->
                ids.forEach { wordIndex.buildIfNeeded(it) }
            }
        }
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

    /** The reader's bookmarks (Step 32). */
    val bookmarkStore: BookmarkStore get() = data.bookmarkStore
    val audioBookmarkStore: com.trnzdeus.reed.data.AudioBookmarkStore get() = data.audioBookmarkStore

    /** The reader's highlights and notes (Step 33). */
    val highlightStore: HighlightStore get() = data.highlightStore

    /** The Timing offsets per kind of audio output (Step 35). */
    val timingStore: com.trnzdeus.reed.data.TimingStore get() = data.timingStore

    /** The built-in dictionary and every book's word index (Step 34). */
    val dictionary: Dictionary get() = data.dictionary
    val wordIndex: WordIndex get() = data.wordIndex

    /** Audio lengths, chapters and bookmark places for the Library and the player pill (the same numbers in both). */
    val audioFacts: AudioFactsLoader by lazy {
        AudioFactsLoader(
            loadAudioFacts = { bookId ->
                val files = libraryRepository.bookForListening(bookId)?.audioFiles.orEmpty()
                if (files.isEmpty()) null else AudioFacts(files.map(AudioFiles::durationOf), chapterLoader.chapters(bookId))
            },
            // The sync map of the bookmark's audio chapter (empty if it isn't synced yet: then its chapter start)
            audioPlaceOf = { bookId, sentence, chapters -> NarratorSentence.audioFor(syncStore, bookId, sentence, chapters) },
        )
    }

    /** An ebook-only book's chapters and words, for its Continue card (Step 42). */
    val textFacts: com.trnzdeus.reed.library.TextFactsLoader by lazy {
        com.trnzdeus.reed.library.TextFactsLoader { bookId -> libraryRepository.bookForReading(bookId)?.epubFile }
    }

    /** How long each word takes to say, from the dictionary's phonemes (Step 40). */
    val wordLengths: com.trnzdeus.reed.audio.sync.WordLengths by lazy { com.trnzdeus.reed.audio.sync.WordLengths(dictionary) }

    /** Syncs one chapter (used by [syncQueue]; the developer screen also uses it directly). */
    val chapterSyncer: ChapterSyncer by lazy {
        ChapterSyncer(libraryRepository, chapterLoader, data.syncStore, appScope, data.landmarkStore, chapterRefiner, wordLengths = wordLengths)
    }

    /** One audio file without markers (Step 39): its chapter breaks, found as they're needed. */
    val chapterRefiner: com.trnzdeus.reed.audio.ChapterRefiner by lazy {
        com.trnzdeus.reed.audio.ChapterRefiner(libraryRepository, chapterLoader, data.chapterStore)
    }

    /** The "Narrator is here" corrections (Step 38). */
    val landmarkStore get() = data.landmarkStore

    /** "Narrator is here" (Step 38). */
    val narratorHere: com.trnzdeus.reed.audio.sync.NarratorHere by lazy {
        com.trnzdeus.reed.audio.sync.NarratorHere(libraryRepository, chapterLoader, chapterSyncer, data.syncStore, data.landmarkStore, wordLengths = wordLengths)
    }

    /** The audio output and the delay Android reports for it (developer readout; logged when it changes). */
    val audioOutput: AudioOutputMonitor by lazy { AudioOutputMonitor(this, appScope) }

    /** "Match the pulse" (Step 37) is open: set from Aa, Settings or the toast; the panel itself lives over every screen. */
    val pulseCheck = kotlinx.coroutines.flow.MutableStateFlow(false)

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
