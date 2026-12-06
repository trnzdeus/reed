package com.trnzdeus.reed.data

import android.content.Context
import com.trnzdeus.reed.data.db.ReedDatabase
import com.trnzdeus.reed.data.importing.BookImporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The front desk of the :data module. The app creates ONE of these and asks it for what it needs.
 * The database (Room) stays hidden inside :data, so the rest of the app never depends on it directly.
 */
class ReedData(context: Context) {

    private val appContext = context.applicationContext

    /** For small background jobs that belong to the whole app, not to one screen. */
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // "by lazy" = only opened the first time something asks for it
    private val database: ReedDatabase by lazy { ReedDatabase.create(appContext) }

    val libraryRepository: LibraryRepository by lazy {
        RoomLibraryRepository(database.bookDao(), appContext.filesDir, comicPageDao = database.comicPageDao())
    }

    val bookImporter: BookImporter by lazy { BookImporter(appContext, database.bookDao()) }

    /** Comics (Step 48): CBZ files and sets of pictures. */
    val comicImporter: com.trnzdeus.reed.data.importing.ComicImporter by lazy {
        com.trnzdeus.reed.data.importing.ComicImporter(
            appContext, database.bookDao(), database.comicPageDao(), database.comicBookmarkDao(),
            archives = com.trnzdeus.reed.archive.ArchiveClient(appContext), // Step 49: CBR, CB7, CBT
        )
    }

    val settingsRepository: SettingsRepository by lazy { SettingsRepository(database.readerSettingsDao()) }

    val chapterStore: ChapterStore by lazy { ChapterStore(database.audioChapterDao()) }

    val syncStore: SyncStore by lazy { SyncStore(database.syncDao()) }

    /** Step 52: the words found in pictures, and the times of those the narrator reads. */
    val pictureDao: com.trnzdeus.reed.data.db.PictureDao get() = database.pictureDao()
    val landmarkStore: LandmarkStore by lazy { LandmarkStore(database.landmarkDao(), syncStore) }

    val bookmarkStore: BookmarkStore by lazy { BookmarkStore(database.bookmarkDao()) }

    /** A comic's page bookmarks (Step 48b). */
    val comicBookmarkStore: ComicBookmarkStore by lazy { ComicBookmarkStore(database.comicBookmarkDao()) }

    val audioBookmarkStore: AudioBookmarkStore by lazy { AudioBookmarkStore(database.audioBookmarkDao()) }

    val highlightStore: HighlightStore by lazy { HighlightStore(database.highlightDao()) }

    /** W10: sync problem reports and the per-book detailed sync log. */
    val syncReports: SyncReports by lazy { SyncReports(database.syncReportDao(), backgroundScope) }

    /** The Timing offsets per kind of audio output (Step 35). */
    val timingStore: TimingStore by lazy { TimingStore(database.outputProfileDao()) }

    /** The built-in dictionary (Step 34): shipped inside the app, never downloaded. */
    val dictionary: Dictionary by lazy { Dictionary(appContext) }

    /** Every word of every book, by base form (the word card's "In this book"). */
    val wordIndex: WordIndex by lazy {
        WordIndex(database.wordIndexDao(), dictionary) { bookId -> libraryRepository.bookForReading(bookId)?.epubFile?.takeIf { it.exists() } }
    }

    /** Removes books for good (database rows and Reed's copies of the files). */
    val bookStorage: BookStorage by lazy { BookStorage(database.bookDao(), appContext.filesDir, appContext.cacheDir) }

    init {
        // If the app was closed in the middle of an import last time, remove the half-copied files.
        backgroundScope.launch { bookImporter.cleanUpUnfinishedImports() }
        // If the app was stopped in the middle of removing a book, finish removing it.
        backgroundScope.launch { bookStorage.finishInterruptedRemovals() }
    }
}
