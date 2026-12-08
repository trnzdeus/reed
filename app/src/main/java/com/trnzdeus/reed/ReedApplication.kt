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
        // Step 49: in the comic-archive helper process (":archive") nothing of Reed starts: no database, workers, player
        // or speech model, so the helper starts fast and stays small. It only runs ArchiveService.
        if (com.trnzdeus.reed.archive.ArchiveProcess.isHelper(this)) return
        // Prepare any chapters not synced yet, in the background (does nothing if there are none, or it's running)
        PrepareSyncWorker.schedule(this)
        // R3: chapters the listening check doubted, read from each book's saved file the first time it's asked about
        com.trnzdeus.reed.audio.sync.OpeningDoubts.saved = { id -> openingPass?.savedDoubts(id).orEmpty() }
        // W10: the detailed sync log (only books whose logging is on write anything)
        com.trnzdeus.reed.audio.sync.SyncLog.sink = { id, event -> data.syncReports.record(id, event) }
        audioOutput // starts watching the audio output, so every change is logged
        // Step 43: audio-time bookmarks of a book that gained its text become sentence bookmarks as chapters are synced
        appScope.launch { audioBookmarkConverter.watch(syncQueue.finished) }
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
    val comicImporter: com.trnzdeus.reed.data.importing.ComicImporter get() = data.comicImporter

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

    /** A comic's page bookmarks (Step 48b). */
    val comicBookmarkStore: com.trnzdeus.reed.data.ComicBookmarkStore get() = data.comicBookmarkStore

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
        ChapterSyncer(
            libraryRepository, chapterLoader, data.syncStore, appScope, data.landmarkStore, chapterRefiner, wordLengths = wordLengths,
            // Step 45: landmarks (the speech model, docs/results-landmarks.md); the loudness waits in the cache between passes
            speech = if (LANDMARKS_ON) com.trnzdeus.reed.speech.ModelSpeech(assets) else null,
            loudnessCache = cacheDir.resolve("loudness"),
            wordsEnabled = WORDS_ON,
            startsEnabled = STARTS_ON,
        )
    }

    /** Step 52: the words in pictures (docs/plan-step-52-ocr.md), after each chapter's word pass; null when off. */
    val picturePass: com.trnzdeus.reed.audio.sync.PicturePass? by lazy {
        if (!PICTURES_ON) null else com.trnzdeus.reed.audio.sync.PicturePass(
            libraryRepository, chapterLoader, data.syncStore, data.pictureDao,
            com.trnzdeus.reed.speech.OnnxOcr(assets),
            if (LANDMARKS_ON) com.trnzdeus.reed.speech.ModelSpeech(assets) else null,
            data.landmarkStore,
        )
    }

    /** R3: the chapter-opening listening check (pairs chapters by what's heard; doubts the ones that sound wrong). */
    val openingPass: com.trnzdeus.reed.audio.sync.OpeningPass? by lazy {
        if (!OPENINGS_ON || !LANDMARKS_ON) null else com.trnzdeus.reed.audio.sync.OpeningPass(
            libraryRepository, chapterLoader, com.trnzdeus.reed.speech.ModelSpeech(assets),
            folderOf = { id -> filesDir.resolve(com.trnzdeus.reed.data.importing.BookImporter.BOOKS_FOLDER).resolve(id) },
            userPairings = userPairings,
        )
    }

    /** RW2: the reader's own pairings ("Narrator is here" → "Move the sync here"), books/<id>/user-pairing.tsv. */
    val userPairings: com.trnzdeus.reed.audio.sync.UserPairings by lazy {
        com.trnzdeus.reed.audio.sync.UserPairings { id -> filesDir.resolve(com.trnzdeus.reed.data.importing.BookImporter.BOOKS_FOLDER).resolve(id) }
    }

    /** The saved chapters (R3's on-request emulator run sets a wrong pairing on a TEST copy to see the check repair it). */
    val chapterStore get() = data.chapterStore

    /** Step 52: the words found in pictures and their times (the developer screen and the on-request runs read them). */
    val pictureDao get() = data.pictureDao

    /** One audio file without markers (Step 39): its chapter breaks, found as they're needed. */
    val chapterRefiner: com.trnzdeus.reed.audio.ChapterRefiner by lazy {
        com.trnzdeus.reed.audio.ChapterRefiner(
            libraryRepository, chapterLoader, data.chapterStore,
            speech = if (TITLE_BREAKS_ON && LANDMARKS_ON) com.trnzdeus.reed.speech.ModelSpeech(assets) else null,
        )
    }

    /** The "Narrator is here" corrections (Step 38). */
    val landmarkStore get() = data.landmarkStore

    /** "Narrator is here" (Step 38). */
    val narratorHere: com.trnzdeus.reed.audio.sync.NarratorHere by lazy {
        com.trnzdeus.reed.audio.sync.NarratorHere(libraryRepository, chapterLoader, chapterSyncer, data.syncStore, data.landmarkStore, wordLengths = wordLengths,
            openingPass = openingPass, userPairings = userPairings,
            // (asked for first, then a sync of that chapter already running is stopped, so it starts again with the anchor)
            resync = { id, ch -> bookPreparing.resync(id, ch); syncQueue.restartSync(id, ch) })
    }

    /** The audio output and the delay Android reports for it (developer readout; logged when it changes). */
    val audioOutput: AudioOutputMonitor by lazy { AudioOutputMonitor(this, appScope) }

    /** "Match the pulse" (Step 37) is open: set from Aa, Settings or the toast; the panel itself lives over every screen. */
    val pulseCheck = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** The Chapters panel's preparing: readiness, a book's mode, "Prepare…" and "Re-sync" (Step 31). */
    val bookPreparing: BookPreparing by lazy {
        BookPreparing(syncQueue, data.syncStore, libraryRepository, chapterLoader, schedule = { PrepareSyncWorker.schedule(this) })
    }

    /** W10: sync problem reports and the per-book detailed sync log. */
    val syncReports get() = data.syncReports

    /** W10 "Try a fix": re-listen, re-pair, re-sync one reported chapter. */
    val syncFixer: com.trnzdeus.reed.audio.sync.SyncFixer by lazy {
        com.trnzdeus.reed.audio.sync.SyncFixer(
            appScope, data.syncReports, chapterLoader, data.syncStore, syncQueue, openingPass,
            resync = { id, ch -> bookPreparing.resync(id, ch) },
        )
    }

    /** Prepares chapters before you reach them: the one playing first, then the next, then the rest (Step 30). */
    val syncQueue: SyncQueue by lazy {
        SyncQueue(
            AppSyncSource(
                libraryRepository, chapterLoader, chapterSyncer, data.syncStore,
                hiddenBooks = { bookRemoval.hidden.value },
                settings = { settingsRepository.preparingNow() },
                battery = { BatteryState.read(this) },
                picturePass = picturePass,
                openingPass = openingPass,
            ),
            appScope,
            log = AppSyncSource::log,
        )
    }

    /** Step 43: audio-time bookmarks → sentence bookmarks, once their chapter is synced. */
    val audioBookmarkConverter: com.trnzdeus.reed.audio.sync.AudioBookmarkConverter by lazy {
        com.trnzdeus.reed.audio.sync.AudioBookmarkConverter(libraryRepository, chapterLoader, data.syncStore, data.audioBookmarkStore, data.bookmarkStore, appScope)
    }

    /** Step 43: adding the missing half to a book (the Book screen's confirm panel). */
    val joiner: com.trnzdeus.reed.book.Joiner by lazy {
        object : com.trnzdeus.reed.book.Joiner {
            override suspend fun prepareEbook(uri: android.net.Uri) = bookImporter.prepareEpub(uri)
            override suspend fun prepareAudio(uris: List<android.net.Uri>) = bookImporter.prepareJoinAudio(uris)
            override fun discard(epub: com.trnzdeus.reed.data.importing.PreparedEpub) = bookImporter.discard(epub)
            override suspend fun joinEbook(bookId: String, epub: com.trnzdeus.reed.data.importing.PreparedEpub) = bookImporter.joinEbook(bookId, epub)
            override suspend fun joinAudio(bookId: String, uris: List<android.net.Uri>, onProgress: (com.trnzdeus.reed.data.importing.ImportProgress) -> Unit) =
                bookImporter.joinAudio(bookId, uris, onProgress)
            override suspend fun afterJoin(bookId: String) = refreshAfterJoin(bookId)
            override suspend fun mustAskPrepare() = !settingsRepository.prepareAsked()
        }
    }

    /**
     * Step 43: [bookId] just gained its other half. Everything that remembered the old book looks again: its chapters
     * (found again with both halves), the Library's and the pill's numbers, the chapter the player asked for, the word
     * index (an audiobook that gained its text). Then its chapters are prepared, per the default preparing mode.
     */
    private suspend fun refreshAfterJoin(bookId: String) {
        kotlinx.coroutines.withContext(Dispatchers.Main) { audioPlayer.joined(bookId) }
        audioFacts.forget(bookId)
        textFacts.forget(bookId)
        chapterLoader.changed()
        appScope.launch { runCatching { wordIndex.buildIfNeeded(bookId) } }
        runCatching { libraryRepository.setPrepareMode(bookId, settingsRepository.preparingNow().defaultMode) }
        PrepareSyncWorker.schedule(this)
        audioBookmarkConverter.check(bookId)
    }

    companion object {
        /** Step 45: landmarks on (they passed the keep rule, docs/results-landmarks.md). */
        const val LANDMARKS_ON = true

        /** Step 46: word timings for the eye-flow sweep (the same speech model; docs/results-words.md). */
        const val WORDS_ON = true
        /** Step 47: sentence starts corrected from the word times (docs/results-starts.md's keep rule decides). */
        const val STARTS_ON = true

        /** Step 52: the words in pictures read and timed in the background (docs/plan-step-52-ocr.md; no visible change). */
        const val PICTURES_ON = true

        /** R3: each chapter's opening heard once and checked against the text (docs/decisions.md, R3). */
        const val OPENINGS_ON = true

        /**
         * Step 52d part 2: a one-file book's found chapter break moves to where its title is heard (TitleBreak; measured on
         * the five books: no right break harmed, docs/results-step-52d.md). Off = the pause search's breaks as before.
         */
        const val TITLE_BREAKS_ON = true
    }
}
