package com.trnzdeus.reed.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

/**
 * Reed's database: one file on the phone ("reed.db") holding all our tables.
 * Tables: books (with each book's shared bookmark) and reader_settings. Sync maps come later.
 *
 * version: when a table changes, this number goes up and a "migration" (see Migrations.kt)
 * upgrades existing phones' data instead of losing it.
 *   1 = first version (with seeded sample books)
 *   2 = + epub_identifier, epub_sha256 (duplicate check); sample books removed
 *   3 = + bookmark_chapter, bookmark_sentence, bookmark_updated_at (the shared reading position)
 *   4 = + reader_settings table (text size, reading theme)
 *   5 = + audio_file_index, audio_position_ms, audio_updated_at (where listening stopped)
 *   6 = + reader_settings.asked_notifications
 *   7 = + books.playback_speed
 *   8 = + audio_chapters table, books.chapters_version
 *   9 = + sync_map and synced_chapters tables (the sentence sync)
 *  10 = + reader_settings.highlight_style
 *  11 = + audio_chapters.epub_end (where the audio stops covering the book), reader_settings.import_help_seen
 *  12 = + books.prepare_mode, reader_settings.prepare_mode / prepare_asked / only_while_charging / pause_below_20,
 *       + prepare_requests table (chapters picked to prepare or re-sync)
 *  13 = + bookmarks table
 *  14 = + highlights table (highlights and their notes)
 *  15 = + word_index and word_index_done tables (the word card's "In this book")
 *  16 = + output_offsets table (the Timing offset per kind of audio output)
 *  17 = output_offsets → output_profiles (+ name, last_used_at: one profile per audio output),
 *       + reader_settings.asked_bluetooth
 *  18 = + landmarks table ("Narrator is here" corrections; later automatic landmarks too)
 *  19 = + audio_chapters.start_found (one audio file without markers: chapter starts found as they're needed)
 *  20 = + sync_clauses table (where clauses after ; and : start inside a sentence, engine v7)
 *  21 = + narrator_habits table (each chapter's learned narrator habits, engine v8)
 *  22 = + audio_chapters.start_sentence / end_sentence, synced_chapters.first_* / end_* (a chapter's text can start and
 *       end inside an EPUB file: table-of-contents sections, Step 41e)
 *  23 = books.epub_path may be null (an audiobook-only book, Step 42): the books table rebuilt, nothing else changed
 *  24 = + audio_bookmarks table (bookmarks at an audio time, for audiobook-only books, Step 42b)
 *  25 = + books.audio_names (picked file names), bookmarks.from_audio_ms (converted audio bookmarks; Step 43)
 *  26 = + auto_landmarks table, synced_chapters.landmark_version (landmarks heard by the speech model; Step 45)
 *  27 = + word_timings, word_pieces tables, synced_chapters.word_version (word timings from the speech model; Step 46)
 *  28 = + sync_map.aligned_ms, synced_chapters.start_version, word_timings.confidence / onset_ms (sentence starts from
 *       the word times; Step 47)
 *  29 = + books.page_count / comic_page / comic_updated_at / comic_fit / comic_direction / comic_sha256, comic_pages
 *       table (comics; Step 48)
 *  30 = + books.comic_cover_page, comic_pages.label, comic_bookmarks table (page bookmarks, ComicInfo.xml; Step 48b)
 *  31 = + picture_lines, picture_line_timings, picture_chapters tables, books.pictures_read_version (words in pictures; Step 52)
 *  32 = + picture_starts table (sentence starts moved next to read pictures; Step 52c)
 *  33 = + sync_reports, sync_log, sync_logging tables (sync problem reports and detailed logging; W10)
 */
@Database(
    entities = [BookEntity::class, ReaderSettingsEntity::class, AudioChapterEntity::class, SyncMapEntity::class, SyncedChapterEntity::class,
        PrepareRequestEntity::class, BookmarkEntity::class, HighlightEntity::class,
        WordIndexEntity::class, WordIndexDoneEntity::class, OutputProfileEntity::class, LandmarkEntity::class, SyncClauseEntity::class, NarratorHabitsEntity::class,
        AudioBookmarkEntity::class, AutoLandmarkEntity::class, WordTimingEntity::class, WordPieceEntity::class, ComicPageEntity::class, ComicBookmarkEntity::class,
        PictureLineEntity::class, PictureLineTimingEntity::class, PictureChapterEntity::class, PictureStartEntity::class,
        SyncReportEntity::class, SyncLogEntity::class, SyncLoggingEntity::class],
    version = 33,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class ReedDatabase : RoomDatabase() {

    abstract fun bookDao(): BookDao

    abstract fun comicPageDao(): ComicPageDao

    abstract fun comicBookmarkDao(): ComicBookmarkDao

    abstract fun pictureDao(): PictureDao

    abstract fun syncReportDao(): SyncReportDao

    abstract fun readerSettingsDao(): ReaderSettingsDao

    abstract fun audioChapterDao(): AudioChapterDao

    abstract fun syncDao(): SyncDao

    abstract fun bookmarkDao(): BookmarkDao

    abstract fun highlightDao(): HighlightDao

    abstract fun wordIndexDao(): WordIndexDao

    abstract fun outputProfileDao(): OutputProfileDao

    abstract fun landmarkDao(): LandmarkDao

    abstract fun audioBookmarkDao(): AudioBookmarkDao

    companion object {
        const val FILE_NAME = "reed.db"

        /** Opens (or creates) the real database. Call once per app run. A new database starts empty. */
        fun create(context: Context): ReedDatabase =
            Room.databaseBuilder(context.applicationContext, ReedDatabase::class.java, FILE_NAME)
                .addMigrations(*ALL_MIGRATIONS)
                .build()

        /** A throw-away database that lives only in memory, for automated tests. */
        fun createInMemory(context: Context): ReedDatabase =
            Room.inMemoryDatabaseBuilder(context, ReedDatabase::class.java).build()
    }
}
