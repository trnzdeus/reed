package com.trnzdeus.reed.data.db

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Checks that phones with the OLD database (version 1) are upgraded correctly:
 * imported books are kept, the made-up sample books are removed, and the new columns exist.
 * Uses the table descriptions Room saved in data/schemas/.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        ReedDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun version1To2KeepsRealBooksAndRemovesSamples() {
        val name = "migration-test.db"
        helper.createDatabase(name, 1).apply {
            execSQL(
                """INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at)
                   VALUES ('fake-1', 'Sample', 'Nobody', NULL, 'samples/x.epub', 'samples/x.mp3', 0.42, 1)""",
            )
            execSQL(
                """INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at)
                   VALUES ('real-1', 'Imported', '', NULL, 'books/real-1/book.epub', 'books/real-1/audio-001.m4b', 0.0, 2)""",
            )
            close()
        }

        // Runs MIGRATION_1_2 and checks the result matches the version-2 table description exactly
        val db = helper.runMigrationsAndValidate(name, 2, true, MIGRATION_1_2)

        db.query("SELECT id, title, epub_identifier, epub_sha256 FROM books").use { c ->
            assertEquals(1, c.count) // only the imported book is left
            c.moveToFirst()
            assertEquals("real-1", c.getString(0))
            assertEquals("Imported", c.getString(1))
            assertNull(c.getString(2)) // new columns are empty for old books
            assertNull(c.getString(3))
        }
    }

    @Test
    fun version2To3AddsAnEmptyBookmarkAndKeepsProgress() {
        val name = "migration-test-3.db"
        helper.createDatabase(name, 2).apply {
            execSQL(
                """INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at, epub_identifier, epub_sha256)
                   VALUES ('b1', 'Kept', 'A', NULL, 'books/b1/book.epub', 'books/b1/audio-001.m4b', 0.5, 2, 'urn:x', 'abc')""",
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(name, 3, true, MIGRATION_2_3)

        db.query("SELECT title, progress, bookmark_chapter, bookmark_sentence, bookmark_updated_at FROM books").use { c ->
            assertEquals(1, c.count)
            c.moveToFirst()
            assertEquals("Kept", c.getString(0))
            assertEquals(0.5f, c.getFloat(1))
            assertTrue(c.isNull(2) && c.isNull(3) && c.isNull(4)) // not started yet
        }
    }

    @Test
    fun version3To4AddsTheSettingsTableAndKeepsBooks() {
        val name = "migration-test-4.db"
        helper.createDatabase(name, 3).apply {
            execSQL(
                """INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at, bookmark_chapter, bookmark_sentence)
                   VALUES ('b1', 'Kept', 'A', NULL, 'books/b1/book.epub', 'books/b1/audio-001.m4b', 0.25, 2, 11, 15)""",
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 4, true, MIGRATION_3_4)
        db.query("SELECT bookmark_chapter, bookmark_sentence FROM books").use { c ->
            c.moveToFirst()
            assertEquals(11, c.getInt(0)) // the bookmark survives the upgrade
            assertEquals(15, c.getInt(1))
        }
        db.query("SELECT COUNT(*) FROM reader_settings").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
    }

    @Test
    fun version4To5AddsAnEmptyListeningPositionAndKeepsTheBookmark() {
        val name = "migration-test-5.db"
        helper.createDatabase(name, 4).apply {
            execSQL(
                """INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at, bookmark_chapter, bookmark_sentence)
                   VALUES ('b1', 'Kept', 'A', NULL, 'books/b1/book.epub', 'books/b1/audio-001.m4b', 0.25, 2, 11, 15)""",
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 5, true, MIGRATION_4_5)
        db.query("SELECT bookmark_chapter, bookmark_sentence, audio_file_index, audio_position_ms FROM books").use { c ->
            c.moveToFirst()
            assertEquals(11, c.getInt(0))
            assertEquals(15, c.getInt(1))
            assertTrue(c.isNull(2) && c.isNull(3)) // never listened yet
        }
    }

    @Test
    fun version5To6RemembersSettingsAndAddsTheQuestionFlag() {
        val name = "migration-test-6.db"
        helper.createDatabase(name, 5).apply {
            execSQL("INSERT INTO reader_settings (id, text_size_sp, theme) VALUES (1, 22, 'SEPIA')")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 6, true, MIGRATION_5_6)
        db.query("SELECT text_size_sp, theme, asked_notifications FROM reader_settings").use { c ->
            c.moveToFirst()
            assertEquals(22, c.getInt(0))
            assertEquals("SEPIA", c.getString(1))
            assertEquals(0, c.getInt(2)) // not asked yet
        }
    }

    @Test
    fun version6To7GivesExistingBooksNormalSpeed() {
        val name = "migration-test-7.db"
        helper.createDatabase(name, 6).apply {
            execSQL(
                """INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at, audio_file_index, audio_position_ms)
                   VALUES ('b1', 'Kept', 'A', NULL, 'books/b1/book.epub', 'books/b1/audio-001.m4b', 0.25, 2, 0, 600000)""",
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 7, true, MIGRATION_6_7)
        db.query("SELECT playback_speed, audio_position_ms FROM books").use { c ->
            c.moveToFirst()
            assertEquals(1.0f, c.getFloat(0))
            assertEquals(600000L, c.getLong(1)) // the listening position survives
        }
    }

    @Test
    fun version7To8AddsAnEmptyChapterTableAndKeepsBooks() {
        val name = "migration-test-8.db"
        helper.createDatabase(name, 7).apply {
            execSQL(
                """INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at, playback_speed)
                   VALUES ('b1', 'Kept', 'A', NULL, 'books/b1/book.epub', 'books/b1/audio-001.m4b', 0.25, 2, 1.5)""",
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 8, true, MIGRATION_7_8)
        db.query("SELECT chapters_version, playback_speed FROM books").use { c ->
            c.moveToFirst()
            assertEquals(0, c.getInt(0)) // chapters not looked for yet
            assertEquals(1.5f, c.getFloat(1))
        }
        db.query("SELECT COUNT(*) FROM audio_chapters").use { c ->
            c.moveToFirst()
            assertEquals(0, c.getInt(0))
        }
    }

    @Test
    fun version8To9AddsEmptySyncTablesAndKeepsChapters() {
        val name = "migration-test-9.db"
        helper.createDatabase(name, 8).apply {
            execSQL(
                """INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at, playback_speed, chapters_version)
                   VALUES ('b1', 'Kept', 'A', NULL, 'books/b1/book.epub', 'books/b1/audio-001.m4b', 0.25, 2, 1.0, 3)""",
            )
            execSQL("INSERT INTO audio_chapters (book_id, position, title, start_ms, end_ms, epub_chapter, epub_title) VALUES ('b1', 0, '1', 0, 1000, 5, '1')")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 9, true, MIGRATION_8_9)
        db.query("SELECT COUNT(*) FROM audio_chapters").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM sync_map").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM synced_chapters").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
    }

    @Test
    fun version9To10KeepsSettingsAndChoosesFlow() {
        val name = "migration-test-10.db"
        helper.createDatabase(name, 9).apply {
            execSQL("INSERT INTO reader_settings (id, text_size_sp, theme, asked_notifications) VALUES (1, 18, 'NIGHT', 1)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 10, true, MIGRATION_9_10)
        db.query("SELECT text_size_sp, theme, asked_notifications, highlight_style FROM reader_settings").use { c ->
            c.moveToFirst()
            assertEquals(18, c.getInt(0))
            assertEquals("NIGHT", c.getString(1))
            assertEquals(1, c.getInt(2))
            assertEquals("FLOW", c.getString(3))
        }
    }

    @Test
    fun version10To11KeepsChaptersSyncAndSettings() {
        val name = "migration-test-11.db"
        helper.createDatabase(name, 10).apply {
            execSQL(
                """INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at, playback_speed, chapters_version)
                   VALUES ('b1', 'Kept', 'A', NULL, 'books/b1/book.epub', 'books/b1/audio-001.m4b', 0.25, 2, 1.75, 3)""",
            )
            execSQL("INSERT INTO audio_chapters (book_id, position, title, start_ms, end_ms, epub_chapter, epub_title) VALUES ('b1', 0, '1', 0, 1000, 5, '1')")
            execSQL("INSERT INTO sync_map (book_id, chapter, sentence, start_ms) VALUES ('b1', 5, 0, 120)")
            execSQL("INSERT INTO reader_settings (id, text_size_sp, theme, asked_notifications, highlight_style) VALUES (1, 20, 'SEPIA', 1, 'SENTENCE')")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 11, true, MIGRATION_10_11)
        db.query("SELECT epub_chapter, epub_end FROM audio_chapters").use { c ->
            c.moveToFirst()
            assertEquals(5, c.getInt(0))
            assertTrue("not known yet", c.isNull(1))
        }
        db.query("SELECT COUNT(*) FROM sync_map").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
        db.query("SELECT playback_speed, chapters_version FROM books").use { c ->
            c.moveToFirst()
            assertEquals(1.75f, c.getFloat(0))
            assertEquals(3, c.getInt(1))
        }
        db.query("SELECT text_size_sp, theme, asked_notifications, highlight_style, import_help_seen FROM reader_settings").use { c ->
            c.moveToFirst()
            assertEquals(20, c.getInt(0))
            assertEquals("SEPIA", c.getString(1))
            assertEquals(1, c.getInt(2))
            assertEquals("SENTENCE", c.getString(3))
            assertEquals("not seen yet", 0, c.getInt(4))
        }
    }

    @Test
    fun version11To12KeepsBooksSyncAndSettings() {
        val name = "migration-test-12.db"
        helper.createDatabase(name, 11).apply {
            execSQL(
                """INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at, bookmark_chapter,
                   bookmark_sentence, playback_speed, chapters_version)
                   VALUES ('b1', 'Kept', 'A', NULL, 'books/b1/book.epub', 'books/b1/audio-001.m4b', 0.25, 2, 9, 75, 1.75, 4)""",
            )
            execSQL("INSERT INTO sync_map (book_id, chapter, sentence, start_ms) VALUES ('b1', 9, 75, 2153696)")
            execSQL(
                """INSERT INTO synced_chapters (book_id, audio_chapter, start_ms, end_ms, engine_version, synced_at, sentence_count,
                   loudness_ms, align_ms) VALUES ('b1', 5, 0, 1000, 4, 77, 1, 10, 2)""",
            )
            execSQL(
                """INSERT INTO reader_settings (id, text_size_sp, theme, asked_notifications, highlight_style, import_help_seen)
                   VALUES (1, 20, 'SEPIA', 1, 'SENTENCE', 1)""",
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 12, true, MIGRATION_11_12)
        db.query("SELECT bookmark_chapter, bookmark_sentence, playback_speed, prepare_mode FROM books").use { c ->
            c.moveToFirst()
            assertEquals(9, c.getInt(0))
            assertEquals(75, c.getInt(1))
            assertEquals(1.75f, c.getFloat(2))
            assertEquals("existing books stay automatic", "AUTOMATIC", c.getString(3))
        }
        db.query("SELECT COUNT(*) FROM sync_map").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
        db.query("SELECT synced_at FROM synced_chapters").use { c -> c.moveToFirst(); assertEquals(77, c.getInt(0)) }
        db.query(
            "SELECT text_size_sp, import_help_seen, prepare_mode, prepare_asked, only_while_charging, pause_below_20 FROM reader_settings",
        ).use { c ->
            c.moveToFirst()
            assertEquals(20, c.getInt(0))
            assertEquals(1, c.getInt(1))
            assertEquals("AUTOMATIC", c.getString(2))
            assertEquals("not asked yet", 0, c.getInt(3))
            assertEquals("only while charging: off", 0, c.getInt(4))
            assertEquals("pause below 20%: on", 1, c.getInt(5))
        }
        db.query("SELECT COUNT(*) FROM prepare_requests").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
    }

    @Test
    fun version12To13KeepsEverythingAndAddsAnEmptyBookmarksTable() {
        val name = "migration-test-13.db"
        helper.createDatabase(name, 12).apply {
            execSQL(
                """INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at, bookmark_chapter,
                   bookmark_sentence, playback_speed, chapters_version, prepare_mode)
                   VALUES ('b1', 'Kept', 'A', NULL, 'books/b1/book.epub', 'books/b1/audio-001.m4b', 0.25, 2, 9, 75, 1.75, 4, 'PICK')""",
            )
            execSQL("INSERT INTO sync_map (book_id, chapter, sentence, start_ms) VALUES ('b1', 9, 75, 2153696)")
            execSQL(
                """INSERT INTO synced_chapters (book_id, audio_chapter, start_ms, end_ms, engine_version, synced_at, sentence_count,
                   loudness_ms, align_ms) VALUES ('b1', 5, 0, 1000, 4, 77, 1, 10, 2)""",
            )
            execSQL("INSERT INTO prepare_requests (book_id, audio_chapter, resync) VALUES ('b1', 6, 1)")
            execSQL(
                """INSERT INTO reader_settings (id, text_size_sp, theme, asked_notifications, highlight_style, import_help_seen,
                   prepare_mode, prepare_asked, only_while_charging, pause_below_20) VALUES (1, 20, 'SEPIA', 1, 'SENTENCE', 1, 'PICK', 1, 1, 0)""",
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 13, true, MIGRATION_12_13)
        db.query("SELECT bookmark_chapter, bookmark_sentence, playback_speed, prepare_mode FROM books").use { c ->
            c.moveToFirst()
            assertEquals(9, c.getInt(0))
            assertEquals(75, c.getInt(1))
            assertEquals(1.75f, c.getFloat(2))
            assertEquals("PICK", c.getString(3))
        }
        db.query("SELECT start_ms FROM sync_map").use { c -> c.moveToFirst(); assertEquals(2153696, c.getInt(0)) }
        db.query("SELECT synced_at FROM synced_chapters").use { c -> c.moveToFirst(); assertEquals(77, c.getInt(0)) }
        db.query("SELECT resync FROM prepare_requests").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
        db.query("SELECT text_size_sp, prepare_mode, prepare_asked, only_while_charging, pause_below_20 FROM reader_settings").use { c ->
            c.moveToFirst()
            assertEquals(20, c.getInt(0))
            assertEquals("PICK", c.getString(1))
            assertEquals(1, c.getInt(2))
            assertEquals(1, c.getInt(3))
            assertEquals(0, c.getInt(4))
        }
        db.query("SELECT COUNT(*) FROM bookmarks").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
    }

    @Test
    fun version13To14KeepsEverythingIncludingBookmarksAndAddsAnEmptyHighlightsTable() {
        val name = "migration-test-14.db"
        helper.createDatabase(name, 13).apply {
            execSQL(
                """INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at, bookmark_chapter,
                   bookmark_sentence, audio_file_index, audio_position_ms, playback_speed, chapters_version, prepare_mode)
                   VALUES ('b1', 'Kept', 'A', NULL, 'books/b1/book.epub', 'books/b1/audio-001.m4b', 0.25, 2, 9, 75, 0, 2153696, 1.75, 4, 'AUTOMATIC')""",
            )
            execSQL("INSERT INTO sync_map (book_id, chapter, sentence, start_ms) VALUES ('b1', 9, 75, 2507535)")
            execSQL(
                """INSERT INTO synced_chapters (book_id, audio_chapter, start_ms, end_ms, engine_version, synced_at, sentence_count,
                   loudness_ms, align_ms) VALUES ('b1', 5, 0, 1000, 4, 77, 1, 10, 2)""",
            )
            execSQL("INSERT INTO bookmarks (book_id, chapter, sentence, created_at) VALUES ('b1', 9, 87, 1234)")
            execSQL(
                """INSERT INTO reader_settings (id, text_size_sp, theme, asked_notifications, highlight_style, import_help_seen,
                   prepare_mode, prepare_asked, only_while_charging, pause_below_20) VALUES (1, 18, 'NIGHT', 1, 'FLOW', 1, 'AUTOMATIC', 1, 0, 1)""",
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 14, true, MIGRATION_13_14)
        db.query("SELECT bookmark_chapter, bookmark_sentence, audio_position_ms, playback_speed FROM books").use { c ->
            c.moveToFirst()
            assertEquals(9, c.getInt(0))
            assertEquals(75, c.getInt(1))
            assertEquals(2153696, c.getInt(2))
            assertEquals(1.75f, c.getFloat(3))
        }
        db.query("SELECT start_ms FROM sync_map").use { c -> c.moveToFirst(); assertEquals(2507535, c.getInt(0)) }
        db.query("SELECT synced_at FROM synced_chapters").use { c -> c.moveToFirst(); assertEquals(77, c.getInt(0)) }
        db.query("SELECT chapter, sentence, created_at FROM bookmarks").use { c ->
            c.moveToFirst()
            assertEquals(9, c.getInt(0))
            assertEquals(87, c.getInt(1))
            assertEquals(1234, c.getInt(2))
        }
        db.query("SELECT text_size_sp, theme FROM reader_settings").use { c ->
            c.moveToFirst()
            assertEquals(18, c.getInt(0))
            assertEquals("NIGHT", c.getString(1))
        }
        db.query("SELECT COUNT(*) FROM highlights").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
    }

    @Test
    fun version14To15KeepsBookmarksHighlightsAndEverythingElse() {
        val name = "migration-test-15.db"
        helper.createDatabase(name, 14).apply {
            execSQL(
                """INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at, bookmark_chapter,
                   bookmark_sentence, audio_file_index, audio_position_ms, playback_speed, chapters_version, prepare_mode)
                   VALUES ('b1', 'Kept', 'A', NULL, 'books/b1/book.epub', 'books/b1/audio-001.m4b', 0.25, 2, 10, 226, 0, 3629542, 1.75, 4, 'AUTOMATIC')""",
            )
            execSQL("INSERT INTO sync_map (book_id, chapter, sentence, start_ms) VALUES ('b1', 10, 226, 4535007)")
            execSQL("INSERT INTO bookmarks (book_id, chapter, sentence, created_at) VALUES ('b1', 9, 87, 1234)")
            execSQL(
                """INSERT INTO highlights (book_id, start_chapter, start_sentence, start_offset, end_chapter, end_sentence, end_offset,
                   note, created_at, updated_at) VALUES ('b1', 10, 232, 7, 10, 232, 46, 'Lopen', 5, 6)""",
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 15, true, MIGRATION_14_15)
        db.query("SELECT bookmark_chapter, bookmark_sentence, audio_position_ms FROM books").use { c ->
            c.moveToFirst()
            assertEquals(10, c.getInt(0))
            assertEquals(226, c.getInt(1))
            assertEquals(3629542, c.getInt(2))
        }
        db.query("SELECT start_ms FROM sync_map").use { c -> c.moveToFirst(); assertEquals(4535007, c.getInt(0)) }
        db.query("SELECT sentence FROM bookmarks").use { c -> c.moveToFirst(); assertEquals(87, c.getInt(0)) }
        db.query("SELECT start_offset, end_offset, note FROM highlights").use { c ->
            c.moveToFirst()
            assertEquals(7, c.getInt(0))
            assertEquals(46, c.getInt(1))
            assertEquals("Lopen", c.getString(2))
        }
        db.query("SELECT COUNT(*) FROM word_index").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM word_index_done").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
    }

    @Test
    fun version15To16KeepsEverythingAndAddsAnEmptyOffsetsTable() {
        val name = "migration-test-16.db"
        helper.createDatabase(name, 15).apply {
            execSQL(
                """INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at, bookmark_chapter,
                   bookmark_sentence, audio_file_index, audio_position_ms, playback_speed, chapters_version, prepare_mode)
                   VALUES ('b1', 'Kept', 'A', NULL, 'books/b1/book.epub', 'books/b1/audio-001.m4b', 0.25, 2, 10, 279, 0, 3628998, 1.75, 4, 'AUTOMATIC')""",
            )
            execSQL("INSERT INTO sync_map (book_id, chapter, sentence, start_ms) VALUES ('b1', 10, 226, 4535007)")
            execSQL("INSERT INTO bookmarks (book_id, chapter, sentence, created_at) VALUES ('b1', 9, 87, 1234)")
            execSQL(
                """INSERT INTO highlights (book_id, start_chapter, start_sentence, start_offset, end_chapter, end_sentence, end_offset,
                   note, created_at, updated_at) VALUES ('b1', 10, 232, 7, 10, 232, 46, 'Lopen', 5, 6)""",
            )
            execSQL("INSERT INTO word_index (book_id, word, chapter, sentence, start, length) VALUES ('b1', 'lopen', 10, 232, 0, 5)")
            execSQL("INSERT INTO word_index_done (book_id, version, words, took_ms) VALUES ('b1', 2, 1, 5)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 16, true, MIGRATION_15_16)
        db.query("SELECT bookmark_chapter, bookmark_sentence, audio_position_ms FROM books").use { c ->
            c.moveToFirst()
            assertEquals(10, c.getInt(0))
            assertEquals(279, c.getInt(1))
            assertEquals(3628998, c.getInt(2))
        }
        db.query("SELECT start_ms FROM sync_map").use { c -> c.moveToFirst(); assertEquals(4535007, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM bookmarks").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
        db.query("SELECT note FROM highlights").use { c -> c.moveToFirst(); assertEquals("Lopen", c.getString(0)) }
        db.query("SELECT word FROM word_index").use { c -> c.moveToFirst(); assertEquals("lopen", c.getString(0)) }
        db.query("SELECT COUNT(*) FROM output_offsets").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
    }

    @Test
    fun version16To17TurnsTheOffsetsIntoProfilesKeepingEveryValue() {
        val name = "migration-test-17.db"
        helper.createDatabase(name, 16).apply {
            execSQL(
                """INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at, bookmark_chapter,
                   bookmark_sentence, audio_file_index, audio_position_ms, playback_speed, chapters_version, prepare_mode)
                   VALUES ('b1', 'Kept', 'A', NULL, 'books/b1/book.epub', 'books/b1/audio-001.m4b', 0.25, 2, 10, 279, 0, 3628998, 1.75, 4, 'AUTOMATIC')""",
            )
            execSQL("INSERT INTO sync_map (book_id, chapter, sentence, start_ms) VALUES ('b1', 10, 226, 4535007)")
            execSQL("INSERT INTO bookmarks (book_id, chapter, sentence, created_at) VALUES ('b1', 9, 87, 1234)")
            execSQL(
                """INSERT INTO highlights (book_id, start_chapter, start_sentence, start_offset, end_chapter, end_sentence, end_offset,
                   note, created_at, updated_at) VALUES ('b1', 10, 232, 7, 10, 232, 46, 'Lopen', 5, 6)""",
            )
            execSQL("INSERT INTO word_index (book_id, word, chapter, sentence, start, length) VALUES ('b1', 'lopen', 10, 232, 0, 5)")
            execSQL("INSERT INTO reader_settings (id, text_size_sp, theme, asked_notifications) VALUES (1, 18, 'NIGHT', 1)")
            execSQL("INSERT INTO output_offsets (`key`, offset_ms) VALUES ('speaker', -30), ('wired', 0), ('bluetooth', 160)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 17, true, MIGRATION_16_17)
        db.query("SELECT bookmark_chapter, bookmark_sentence, audio_position_ms FROM books").use { c ->
            c.moveToFirst()
            assertEquals(10, c.getInt(0))
            assertEquals(279, c.getInt(1))
            assertEquals(3628998, c.getInt(2))
        }
        db.query("SELECT start_ms FROM sync_map").use { c -> c.moveToFirst(); assertEquals(4535007, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM bookmarks").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
        db.query("SELECT note FROM highlights").use { c -> c.moveToFirst(); assertEquals("Lopen", c.getString(0)) }
        db.query("SELECT word FROM word_index").use { c -> c.moveToFirst(); assertEquals("lopen", c.getString(0)) }
        db.query("SELECT text_size_sp, theme, asked_notifications, asked_bluetooth FROM reader_settings").use { c ->
            c.moveToFirst()
            assertEquals(18, c.getInt(0))
            assertEquals("NIGHT", c.getString(1))
            assertEquals(1, c.getInt(2))
            assertEquals(0, c.getInt(3))
        }
        val profiles = mutableListOf<String>()
        db.query("SELECT `key`, offset_ms, name, last_used_at FROM output_profiles ORDER BY `key`").use { c ->
            while (c.moveToNext()) profiles += "${c.getString(0)}|${c.getInt(1)}|${c.getString(2)}|${c.getLong(3)}"
        }
        assertEquals(listOf("bluetooth|160|Bluetooth|0", "speaker|-30|Phone speaker|0", "wired|0|Wired|0"), profiles)
    }

    @Test
    fun version17To18KeepsEverythingAndAddsAnEmptyLandmarksTable() {
        val name = "migration-test-18.db"
        helper.createDatabase(name, 17).apply {
            execSQL(
                """INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at, bookmark_chapter,
                   bookmark_sentence, audio_file_index, audio_position_ms, playback_speed, chapters_version, prepare_mode)
                   VALUES ('b1', 'Kept', 'A', NULL, 'books/b1/book.epub', 'books/b1/audio-001.m4b', 0.25, 2, 10, 279, 0, 3628998, 1.75, 4, 'AUTOMATIC')""",
            )
            execSQL("INSERT INTO sync_map (book_id, chapter, sentence, start_ms) VALUES ('b1', 10, 226, 4535007)")
            execSQL("INSERT INTO bookmarks (book_id, chapter, sentence, created_at) VALUES ('b1', 9, 87, 1234)")
            execSQL(
                """INSERT INTO highlights (book_id, start_chapter, start_sentence, start_offset, end_chapter, end_sentence, end_offset,
                   note, created_at, updated_at) VALUES ('b1', 10, 232, 7, 10, 232, 46, 'Lopen', 5, 6)""",
            )
            execSQL("INSERT INTO word_index (book_id, word, chapter, sentence, start, length) VALUES ('b1', 'lopen', 10, 232, 0, 5)")
            execSQL("INSERT INTO output_profiles (`key`, offset_ms, name, last_used_at) VALUES ('bluetooth', 160, 'Bluetooth', 9)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 18, true, MIGRATION_17_18)
        db.query("SELECT bookmark_chapter, bookmark_sentence, audio_position_ms FROM books").use { c ->
            c.moveToFirst()
            assertEquals(10, c.getInt(0))
            assertEquals(279, c.getInt(1))
            assertEquals(3628998, c.getInt(2))
        }
        db.query("SELECT start_ms FROM sync_map").use { c -> c.moveToFirst(); assertEquals(4535007, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM bookmarks").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
        db.query("SELECT note FROM highlights").use { c -> c.moveToFirst(); assertEquals("Lopen", c.getString(0)) }
        db.query("SELECT word FROM word_index").use { c -> c.moveToFirst(); assertEquals("lopen", c.getString(0)) }
        db.query("SELECT offset_ms FROM output_profiles").use { c -> c.moveToFirst(); assertEquals(160, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM landmarks").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
    }

    @Test
    fun version18To19KeepsEveryChapterAndCallsThemFound() {
        val name = "migration-test-19.db"
        helper.createDatabase(name, 18).apply {
            execSQL(
                """INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at, bookmark_chapter,
                   bookmark_sentence, audio_file_index, audio_position_ms, playback_speed, chapters_version, prepare_mode)
                   VALUES ('b1', 'Kept', 'A', NULL, 'books/b1/book.epub', 'books/b1/audio-001.m4b', 0.25, 2, 10, 279, 0, 3628998, 1.75, 4, 'AUTOMATIC')""",
            )
            execSQL("INSERT INTO audio_chapters (book_id, position, title, start_ms, end_ms, epub_chapter, epub_title, epub_end) VALUES ('b1', 0, '1', 0, 844043, 6, 'Prologue', 7)")
            execSQL("INSERT INTO sync_map (book_id, chapter, sentence, start_ms) VALUES ('b1', 10, 226, 4535007)")
            execSQL("INSERT INTO landmarks (book_id, chapter, sentence, audio_ms, source, created_at) VALUES ('b1', 10, 289, 4720564, 'user', 5)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 19, true, MIGRATION_18_19)
        db.query("SELECT start_ms, end_ms, epub_chapter, start_found FROM audio_chapters").use { c ->
            c.moveToFirst()
            assertEquals(0, c.getInt(0)); assertEquals(844043, c.getInt(1)); assertEquals(6, c.getInt(2)); assertEquals(1, c.getInt(3))
        }
        db.query("SELECT start_ms FROM sync_map").use { c -> c.moveToFirst(); assertEquals(4535007, c.getInt(0)) }
        db.query("SELECT audio_ms FROM landmarks").use { c -> c.moveToFirst(); assertEquals(4720564, c.getInt(0)) }
        db.query("SELECT bookmark_sentence FROM books").use { c -> c.moveToFirst(); assertEquals(279, c.getInt(0)) }
    }

    @Test
    fun version19To20AddsAnEmptyClauseTableAndKeepsEverything() {
        val name = "migration-test-20.db"
        helper.createDatabase(name, 19).apply {
            execSQL(
                """INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at, bookmark_chapter,
                   bookmark_sentence, audio_file_index, audio_position_ms, playback_speed, chapters_version, prepare_mode)
                   VALUES ('b1', 'Kept', 'A', NULL, 'books/b1/book.epub', 'books/b1/audio-001.m4b', 0.25, 2, 10, 305, 0, 4809081, 1.75, 4, 'AUTOMATIC')""",
            )
            execSQL("INSERT INTO sync_map (book_id, chapter, sentence, start_ms) VALUES ('b1', 10, 287, 4700157)")
            execSQL("INSERT INTO landmarks (book_id, chapter, sentence, audio_ms, source, created_at, replaced) VALUES ('b1', 10, 287, 4701295, 'user', 5, '10:225=4528817')")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 20, true, MIGRATION_19_20)
        db.query("SELECT COUNT(*) FROM sync_clauses").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.query("SELECT start_ms FROM sync_map").use { c -> c.moveToFirst(); assertEquals(4700157, c.getInt(0)) }
        db.query("SELECT audio_ms, replaced FROM landmarks").use { c ->
            c.moveToFirst(); assertEquals(4701295, c.getInt(0)); assertEquals("10:225=4528817", c.getString(1))
        }
        db.query("SELECT bookmark_sentence, playback_speed FROM books").use { c ->
            c.moveToFirst(); assertEquals(305, c.getInt(0)); assertEquals(1.75f, c.getFloat(1))
        }
    }

    @Test
    fun version20To21AddsAnEmptyHabitsTableAndKeepsEverything() {
        val name = "migration-test-21.db"
        helper.createDatabase(name, 20).apply {
            execSQL(
                """INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at, bookmark_chapter,
                   bookmark_sentence, audio_file_index, audio_position_ms, playback_speed, chapters_version, prepare_mode)
                   VALUES ('b1', 'Kept', 'A', NULL, 'books/b1/book.epub', 'books/b1/audio-001.m4b', 0.25, 2, 10, 305, 0, 4809081, 1.75, 4, 'AUTOMATIC')""",
            )
            execSQL("INSERT INTO sync_map (book_id, chapter, sentence, start_ms) VALUES ('b1', 10, 287, 4700157)")
            execSQL("INSERT INTO sync_clauses (book_id, chapter, sentence, char_start, start_ms) VALUES ('b1', 10, 287, 14, 4701000)")
            execSQL("INSERT INTO landmarks (book_id, chapter, sentence, audio_ms, source, created_at) VALUES ('b1', 10, 287, 4701295, 'user', 5)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 21, true, MIGRATION_20_21)
        db.query("SELECT COUNT(*) FROM narrator_habits").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.query("SELECT start_ms FROM sync_clauses").use { c -> c.moveToFirst(); assertEquals(4701000, c.getInt(0)) }
        db.query("SELECT audio_ms FROM landmarks").use { c -> c.moveToFirst(); assertEquals(4701295, c.getInt(0)) }
        db.query("SELECT bookmark_sentence FROM books").use { c -> c.moveToFirst(); assertEquals(305, c.getInt(0)) }
    }

    /** Step 41e: only new columns; every chapter keeps reading whole files, every saved place stays exactly as it was. */
    @Test
    fun version21To22AddsTextRangesAndKeepsEverything() {
        val name = "migration-test-22.db"
        helper.createDatabase(name, 21).apply {
            execSQL(
                """INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at, bookmark_chapter,
                   bookmark_sentence, audio_file_index, audio_position_ms, playback_speed, chapters_version, prepare_mode)
                   VALUES ('b1', 'Kept', 'A', NULL, 'books/b1/book.epub', 'books/b1/audio-001.m4b', 0.25, 2, 10, 305, 0, 4809081, 1.75, 4, 'AUTOMATIC')""",
            )
            execSQL("INSERT INTO audio_chapters (book_id, position, title, start_ms, end_ms, epub_chapter, epub_title, epub_end, start_found) VALUES ('b1', 0, '1', 0, 900, 10, 'One', 12, 1)")
            execSQL(
                "INSERT INTO synced_chapters (book_id, audio_chapter, start_ms, end_ms, engine_version, synced_at, sentence_count, loudness_ms, align_ms) " +
                    "VALUES ('b1', 0, 0, 900, 9, 7, 300, 10, 5)",
            )
            execSQL("INSERT INTO sync_map (book_id, chapter, sentence, start_ms) VALUES ('b1', 10, 287, 4700157)")
            execSQL("INSERT INTO sync_clauses (book_id, chapter, sentence, char_start, start_ms) VALUES ('b1', 10, 287, 14, 4701000)")
            execSQL("INSERT INTO landmarks (book_id, chapter, sentence, audio_ms, source, created_at) VALUES ('b1', 10, 287, 4701295, 'user', 5)")
            execSQL(
                "INSERT INTO narrator_habits (book_id, audio_chapter, sentence_pause, paragraph_pause, clause_pause, breath_pause, frames_per_unit, learned_from) " +
                    "VALUES ('b1', 0, 62.0, 106.0, NULL, 30.0, 23.0, 40)",
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 22, true, MIGRATION_21_22)
        db.query("SELECT epub_chapter, epub_end, start_sentence, end_sentence FROM audio_chapters").use { c ->
            c.moveToFirst()
            assertEquals(10, c.getInt(0)); assertEquals(12, c.getInt(1)); assertEquals(0, c.getInt(2)); assertTrue(c.isNull(3))
        }
        db.query("SELECT engine_version, first_chapter, end_chapter, words FROM synced_chapters").use { c ->
            c.moveToFirst()
            assertEquals(9, c.getInt(0)); assertTrue(c.isNull(1)); assertTrue(c.isNull(2)); assertTrue(c.isNull(3)) // synced before 22: whole files, words unknown
        }
        db.query("SELECT start_ms FROM sync_map").use { c -> c.moveToFirst(); assertEquals(4700157, c.getInt(0)) }
        db.query("SELECT start_ms FROM sync_clauses").use { c -> c.moveToFirst(); assertEquals(4701000, c.getInt(0)) }
        db.query("SELECT audio_ms FROM landmarks").use { c -> c.moveToFirst(); assertEquals(4701295, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM narrator_habits").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
        db.query("SELECT bookmark_chapter, bookmark_sentence FROM books").use { c -> c.moveToFirst(); assertEquals(10, c.getInt(0)); assertEquals(305, c.getInt(1)) }
    }

    /** Step 42: two books with a row in every table that points at books, as on a phone with Dawnshard. */
    private fun fillVersion22(db: SupportSQLiteDatabase) = db.apply {
        execSQL(
            """INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at, epub_identifier, epub_sha256,
               bookmark_chapter, bookmark_sentence, bookmark_updated_at, audio_file_index, audio_position_ms, audio_updated_at,
               playback_speed, chapters_version, prepare_mode)
               VALUES ('b1', 'Dawnshard', 'Brandon Sanderson', 'books/b1/cover.jpg', 'books/b1/book.epub', 'books/b1/audio-001.m4b', 0.18, 2,
               'urn:isbn:1', 'abc', 10, 305, 77, 0, 4809081, 78, 1.75, 6, 'AUTOMATIC')""",
        )
        execSQL(
            """INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at)
               VALUES ('b2', 'Second', '', NULL, 'books/b2/book.epub', 'books/b2/audio-001.mp3' || char(10) || 'books/b2/audio-002.mp3', 0.0, 3)""",
        )
        execSQL("INSERT INTO reader_settings (id, text_size_sp, theme, highlight_style, import_help_seen, prepare_asked) VALUES (0, 18, 'NIGHT', 'FLOW', 1, 1)")
        execSQL("INSERT INTO output_profiles (key, offset_ms, name, last_used_at) VALUES ('bluetooth', 0, NULL, 4)")
        for (book in listOf("b1", "b2")) {
            execSQL("INSERT INTO audio_chapters (book_id, position, title, start_ms, end_ms, epub_chapter, epub_title, epub_end, start_found, start_sentence, end_sentence) VALUES ('$book', 0, '1', 0, 900, 10, 'One', 12, 1, 0, NULL)")
            execSQL("INSERT INTO synced_chapters (book_id, audio_chapter, start_ms, end_ms, engine_version, synced_at, sentence_count, loudness_ms, align_ms) VALUES ('$book', 0, 0, 900, 10, 7, 300, 10, 5)")
            execSQL("INSERT INTO prepare_requests (book_id, audio_chapter, resync) VALUES ('$book', 3, 0)")
            execSQL("INSERT INTO sync_map (book_id, chapter, sentence, start_ms) VALUES ('$book', 10, 287, 4700157)")
            execSQL("INSERT INTO sync_clauses (book_id, chapter, sentence, char_start, start_ms) VALUES ('$book', 10, 287, 14, 4701000)")
            execSQL("INSERT INTO landmarks (book_id, chapter, sentence, audio_ms, source, created_at) VALUES ('$book', 10, 287, 4701295, 'user', 5)")
            execSQL("INSERT INTO narrator_habits (book_id, audio_chapter, sentence_pause, paragraph_pause, clause_pause, breath_pause, frames_per_unit, learned_from) VALUES ('$book', 0, 62.0, 106.0, NULL, 30.0, 23.0, 40)")
            execSQL("INSERT INTO bookmarks (book_id, chapter, sentence, created_at) VALUES ('$book', 10, 290, 6)")
            execSQL("INSERT INTO highlights (book_id, start_chapter, start_sentence, start_offset, end_chapter, end_sentence, end_offset, note, created_at, updated_at) VALUES ('$book', 10, 290, 6, 10, 290, 16, 'a note', 6, 7)")
            execSQL("INSERT INTO word_index (book_id, word, chapter, sentence, start, length) VALUES ('$book', 'ledger', 10, 290, 6, 6)")
            execSQL("INSERT INTO word_index_done (book_id, version, words, took_ms) VALUES ('$book', 3, 56182, 900)")
        }
    }

    private val tables = listOf(
        "books", "reader_settings", "output_profiles", "audio_chapters", "synced_chapters", "prepare_requests", "sync_map",
        "sync_clauses", "landmarks", "narrator_habits", "bookmarks", "highlights", "word_index", "word_index_done",
    )

    private fun counts(db: SupportSQLiteDatabase) = tables.associateWith { t -> db.query("SELECT COUNT(*) FROM `$t`").use { it.moveToFirst(); it.getInt(0) } }

    /** Every value of every book row, as text, for an exact before/after comparison. */
    private fun bookRows(db: SupportSQLiteDatabase) = db.query("SELECT ${BOOK_COLUMNS_22.joinToString { "`$it`" }} FROM books ORDER BY id").use { c ->
        buildList { while (c.moveToNext()) add((0 until c.columnCount).map { if (c.isNull(it)) null else c.getString(it) }) }
    }

    @Test
    fun version22To23LetsTheEpubBeMissingAndKeepsEveryRow() {
        val name = "migration-test-23.db"
        lateinit var countsBefore: Map<String, Int>
        lateinit var rowsBefore: List<List<String?>>
        helper.createDatabase(name, 22).apply {
            fillVersion22(this)
            countsBefore = counts(this); rowsBefore = bookRows(this)
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 23, true, MIGRATION_22_23)
        assertEquals(countsBefore, counts(db))
        assertEquals(rowsBefore, bookRows(db))
        assertEquals(2, countsBefore["books"]); assertEquals(2, countsBefore["highlights"]) // the test really filled them
        // An EPUB can now be missing (an audiobook-only book, Step 42b)
        db.execSQL("INSERT INTO books (id, title, author, epub_path, audio_paths, progress, added_at) VALUES ('b3', 'Only audio', '', NULL, 'books/b3/a.mp3', 0, 9)")
        db.query("SELECT epub_path FROM books WHERE id = 'b3'").use { c -> c.moveToFirst(); assertTrue(c.isNull(0)) }
    }

    @Test
    fun version22To23RefusesToRebuildWhileForeignKeysAreOn() {
        val name = "migration-test-23-fk.db"
        helper.createDatabase(name, 22).apply {
            fillVersion22(this)
            execSQL("PRAGMA foreign_keys = ON")
            val failed = runCatching { MIGRATION_22_23.migrate(this) }.isFailure
            assertTrue("the guard stops it", failed)
            assertEquals(2, counts(this)["highlights"]) // nothing was dropped
            assertEquals(2, counts(this)["books"])
            close()
        }
    }

    /**
     * The way the app really opens it (Room's own builder, with every migration), from a version-22 file: every row is
     * kept, and foreign keys are on afterwards (Room switches them on after migrating, which the guard relies on).
     */
    @Test
    fun theAppOpeningAVersion22DatabaseKeepsEveryRow() {
        val name = "migration-test-23-app.db"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(name)
        lateinit var countsBefore: Map<String, Int>
        lateinit var rowsBefore: List<List<String?>>
        helper.createDatabase(name, 22).apply {
            fillVersion22(this)
            countsBefore = counts(this); rowsBefore = bookRows(this)
            close()
        }
        val room = Room.databaseBuilder(context, ReedDatabase::class.java, name).addMigrations(*ALL_MIGRATIONS).build()
        try {
            val db = room.openHelper.writableDatabase
            assertEquals(countsBefore, counts(db))
            assertEquals(rowsBefore, bookRows(db))
            db.query("PRAGMA foreign_keys").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
            db.query("PRAGMA foreign_key_check").use { c -> assertFalse("no row points at a missing book", c.moveToFirst()) }
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }

    /** Step 42b: version 23's rows (as in 22, plus an ebook-only book with no audio and an audiobook-only book with no EPUB). */
    private fun fillVersion23(db: SupportSQLiteDatabase) = fillVersion22(db).apply {
        execSQL("INSERT INTO books (id, title, author, epub_path, audio_paths, progress, added_at) VALUES ('b3', 'Jekyll Ebook-only Test', '', 'books/b3/book.epub', '', 0.1, 9)")
        execSQL("INSERT INTO books (id, title, author, epub_path, audio_paths, progress, added_at, audio_file_index, audio_position_ms) VALUES ('b4', 'Audio only', 'Jack London', NULL, 'books/b4/audio-001.mp3', 0, 10, 0, 61000)")
    }

    @Test
    fun version23To24AddsAudioBookmarksAndKeepsEveryRow() {
        val name = "migration-test-24.db"
        lateinit var countsBefore: Map<String, Int>
        lateinit var rowsBefore: List<List<String?>>
        helper.createDatabase(name, 23).apply {
            fillVersion23(this)
            countsBefore = counts(this); rowsBefore = bookRows(this)
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 24, true, MIGRATION_23_24)
        assertEquals(countsBefore, counts(db))
        assertEquals(rowsBefore, bookRows(db))
        assertEquals(4, countsBefore["books"]); assertEquals(2, countsBefore["bookmarks"]) // the test really filled them
        db.query("SELECT COUNT(*) FROM audio_bookmarks").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.execSQL("INSERT INTO audio_bookmarks (book_id, position_ms, created_at) VALUES ('b4', 2486000, 11)")
        db.query("SELECT position_ms FROM audio_bookmarks WHERE book_id = 'b4'").use { c -> c.moveToFirst(); assertEquals(2486000, c.getInt(0)) }
    }

    /** The app's own way of opening a version-23 file: every row kept; removing a book takes its audio bookmarks with it. */
    @Test
    fun theAppOpeningAVersion23DatabaseKeepsEveryRow() {
        val name = "migration-test-24-app.db"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(name)
        lateinit var countsBefore: Map<String, Int>
        lateinit var rowsBefore: List<List<String?>>
        helper.createDatabase(name, 23).apply {
            fillVersion23(this)
            countsBefore = counts(this); rowsBefore = bookRows(this)
            close()
        }
        val room = Room.databaseBuilder(context, ReedDatabase::class.java, name).addMigrations(*ALL_MIGRATIONS).build()
        try {
            val db = room.openHelper.writableDatabase
            assertEquals(countsBefore, counts(db))
            assertEquals(rowsBefore, bookRows(db))
            db.query("PRAGMA foreign_key_check").use { c -> assertFalse("no row points at a missing book", c.moveToFirst()) }
            db.execSQL("INSERT INTO audio_bookmarks (book_id, position_ms, created_at) VALUES ('b4', 2486000, 11)")
            db.execSQL("DELETE FROM books WHERE id = 'b4'")
            db.query("SELECT COUNT(*) FROM audio_bookmarks").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
            assertEquals(countsBefore["bookmarks"], counts(db)["bookmarks"]) // the other books' bookmarks are untouched
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }

    // ---- Step 43: 24 → 25

    /** Version 24's rows: as in 23, plus an audio bookmark. */
    private fun fillVersion24(db: SupportSQLiteDatabase) = fillVersion23(db).apply {
        execSQL("INSERT INTO audio_bookmarks (book_id, position_ms, created_at) VALUES ('b4', 2486000, 11)")
    }

    private fun counts24(db: SupportSQLiteDatabase) =
        counts(db) + ("audio_bookmarks" to db.query("SELECT COUNT(*) FROM audio_bookmarks").use { it.moveToFirst(); it.getInt(0) })

    /** Every value of every bookmark row (the table that gains a column). */
    private fun bookmarkRows(db: SupportSQLiteDatabase) = db.query("SELECT id, book_id, chapter, sentence, created_at FROM bookmarks ORDER BY id").use { c ->
        buildList { while (c.moveToNext()) add((0 until c.columnCount).map { c.getString(it) }) }
    }

    @Test
    fun version24To25AddsTwoColumnsAndKeepsEveryRow() {
        val name = "migration-test-25.db"
        lateinit var countsBefore: Map<String, Int>
        lateinit var rowsBefore: List<List<String?>>
        lateinit var marksBefore: List<List<String?>>
        helper.createDatabase(name, 24).apply {
            fillVersion24(this)
            countsBefore = counts24(this); rowsBefore = bookRows(this); marksBefore = bookmarkRows(this)
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 25, true, MIGRATION_24_25)
        assertEquals(countsBefore, counts24(db))
        assertEquals(rowsBefore, bookRows(db))
        assertEquals(marksBefore, bookmarkRows(db))
        assertEquals(1, countsBefore["audio_bookmarks"]); assertEquals(2, countsBefore["bookmarks"]) // the test really filled them
        // The new columns start empty: no names known, no bookmark came from an audio time
        db.query("SELECT COUNT(*) FROM books WHERE audio_names != ''").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM bookmarks WHERE from_audio_ms IS NOT NULL").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.execSQL("UPDATE books SET audio_names = '01 Story of the Door.mp3' WHERE id = 'b4'")
        db.execSQL("INSERT INTO bookmarks (book_id, chapter, sentence, created_at, from_audio_ms) VALUES ('b4', 3, 7, 12, 2486000)")
        db.query("SELECT from_audio_ms FROM bookmarks WHERE book_id = 'b4'").use { c -> c.moveToFirst(); assertEquals(2486000, c.getInt(0)) }
    }

    /** The app's own way of opening a version-24 file: every row kept, foreign keys fine. */
    @Test
    fun theAppOpeningAVersion24DatabaseKeepsEveryRow() {
        val name = "migration-test-25-app.db"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(name)
        lateinit var countsBefore: Map<String, Int>
        lateinit var rowsBefore: List<List<String?>>
        lateinit var marksBefore: List<List<String?>>
        helper.createDatabase(name, 24).apply {
            fillVersion24(this)
            countsBefore = counts24(this); rowsBefore = bookRows(this); marksBefore = bookmarkRows(this)
            close()
        }
        val room = Room.databaseBuilder(context, ReedDatabase::class.java, name).addMigrations(*ALL_MIGRATIONS).build()
        try {
            val db = room.openHelper.writableDatabase
            assertEquals(countsBefore, counts24(db))
            assertEquals(rowsBefore, bookRows(db))
            assertEquals(marksBefore, bookmarkRows(db))
            db.query("PRAGMA foreign_key_check").use { c -> assertFalse("no row points at a missing book", c.moveToFirst()) }
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }

    // ---- Step 45: 25 → 26

    /** Version 25's rows: as in 24, plus a bookmark converted from an audio time. */
    private fun fillVersion25(db: SupportSQLiteDatabase) = fillVersion24(db).apply {
        execSQL("INSERT INTO bookmarks (book_id, chapter, sentence, created_at, from_audio_ms) VALUES ('b4', 3, 7, 12, 2486000)")
    }

    /** Every value of every synced-chapter row (the table that gains a column). */
    private fun syncedRows(db: SupportSQLiteDatabase) = db.query(
        "SELECT book_id, audio_chapter, start_ms, end_ms, engine_version, synced_at, sentence_count, loudness_ms, align_ms, " +
            "first_chapter, first_sentence, end_chapter, end_sentence, words FROM synced_chapters ORDER BY book_id, audio_chapter",
    ).use { c -> buildList { while (c.moveToNext()) add((0 until c.columnCount).map { if (c.isNull(it)) null else c.getString(it) }) } }

    @Test
    fun version25To26AddsTheLandmarkTableAndKeepsEveryRow() {
        val name = "migration-test-26.db"
        lateinit var countsBefore: Map<String, Int>
        lateinit var rowsBefore: List<List<String?>>
        lateinit var marksBefore: List<List<String?>>
        lateinit var syncedBefore: List<List<String?>>
        helper.createDatabase(name, 25).apply {
            fillVersion25(this)
            countsBefore = counts24(this); rowsBefore = bookRows(this); marksBefore = bookmarkRows(this); syncedBefore = syncedRows(this)
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 26, true, MIGRATION_25_26)
        assertEquals(countsBefore, counts24(db))
        assertEquals(rowsBefore, bookRows(db))
        assertEquals(marksBefore, bookmarkRows(db))
        assertEquals(syncedBefore, syncedRows(db))
        assertTrue("the test really filled synced chapters", syncedBefore.isNotEmpty())
        // The new table starts empty, and no chapter has been improved by landmarks yet
        db.query("SELECT COUNT(*) FROM auto_landmarks").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM synced_chapters WHERE landmark_version IS NOT NULL").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.execSQL("INSERT INTO auto_landmarks (book_id, audio_chapter, chapter, sentence, at_ms, heard_ms, inside, kept, reason, score, clip_start_ms, created_at) " +
            "VALUES ('b4', 0, 3, 7, 2486000, 2485930, 0, 1, NULL, 40, 2480000, 13)")
        db.query("SELECT COUNT(*) FROM auto_landmarks").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
    }

    /** The app's own way of opening a version-25 file: every row kept, foreign keys fine. */
    @Test
    fun theAppOpeningAVersion25DatabaseKeepsEveryRow() {
        val name = "migration-test-26-app.db"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(name)
        lateinit var countsBefore: Map<String, Int>
        lateinit var rowsBefore: List<List<String?>>
        lateinit var syncedBefore: List<List<String?>>
        helper.createDatabase(name, 25).apply {
            fillVersion25(this)
            countsBefore = counts24(this); rowsBefore = bookRows(this); syncedBefore = syncedRows(this)
            close()
        }
        val room = Room.databaseBuilder(context, ReedDatabase::class.java, name).addMigrations(*ALL_MIGRATIONS).build()
        try {
            val db = room.openHelper.writableDatabase
            assertEquals(countsBefore, counts24(db))
            assertEquals(rowsBefore, bookRows(db))
            assertEquals(syncedBefore, syncedRows(db))
            db.query("PRAGMA foreign_key_check").use { c -> assertFalse("no row points at a missing book", c.moveToFirst()) }
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }

    // ---- version 27 (Step 46: word timings) ----

    private fun fillVersion26(db: SupportSQLiteDatabase) = fillVersion25(db).apply {
        execSQL("UPDATE synced_chapters SET landmark_version = 1 WHERE book_id = 'b4'")
        execSQL("INSERT INTO auto_landmarks (book_id, audio_chapter, chapter, sentence, at_ms, heard_ms, inside, kept, reason, score, clip_start_ms, created_at) " +
            "VALUES ('b4', 0, 3, 7, 2486000, 2485930, 0, 1, NULL, 40, 2480000, 13)")
    }

    /** The version-24 counts plus the landmark table (version 26). */
    private fun counts26(db: SupportSQLiteDatabase) = counts24(db) +
        ("auto_landmarks" to db.query("SELECT COUNT(*) FROM auto_landmarks").use { c -> c.moveToFirst(); c.getInt(0) })

    private fun syncedRows26(db: SupportSQLiteDatabase) = db.query(
        "SELECT book_id, audio_chapter, start_ms, end_ms, engine_version, synced_at, sentence_count, loudness_ms, align_ms, " +
            "first_chapter, first_sentence, end_chapter, end_sentence, words, landmark_version FROM synced_chapters ORDER BY book_id, audio_chapter",
    ).use { c -> buildList { while (c.moveToNext()) add((0 until c.columnCount).map { if (c.isNull(it)) null else c.getString(it) }) } }

    @Test
    fun version26To27AddsTheWordTablesAndKeepsEveryRow() {
        val name = "migration-test-27.db"
        lateinit var countsBefore: Map<String, Int>
        lateinit var rowsBefore: List<List<String?>>
        lateinit var marksBefore: List<List<String?>>
        lateinit var syncedBefore: List<List<String?>>
        helper.createDatabase(name, 26).apply {
            fillVersion26(this)
            countsBefore = counts26(this); rowsBefore = bookRows(this); marksBefore = bookmarkRows(this); syncedBefore = syncedRows26(this)
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 27, true, MIGRATION_26_27)
        assertEquals(countsBefore, counts26(db))
        assertEquals(rowsBefore, bookRows(db))
        assertEquals(marksBefore, bookmarkRows(db))
        assertEquals(syncedBefore, syncedRows26(db))
        assertTrue("the test really filled synced chapters and landmarks", syncedBefore.isNotEmpty() && countsBefore.getValue("auto_landmarks") == 1)
        // The new tables start empty, and no chapter's word pass is done yet
        db.query("SELECT COUNT(*) FROM word_timings").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM word_pieces").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM synced_chapters WHERE word_version IS NOT NULL").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.execSQL("INSERT INTO word_timings (book_id, audio_chapter, chapter, sentence, char, start_ms, end_ms) VALUES ('b4', 0, 3, 7, 4, 2486250, NULL)")
        db.execSQL("INSERT INTO word_pieces (book_id, audio_chapter, start_ms, end_ms, words, failed, created_at) VALUES ('b4', 0, 2480000, 2494000, 31, NULL, 14)")
        db.query("SELECT COUNT(*) FROM word_timings").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
    }

    /** The app's own way of opening a version-26 file: every row kept, foreign keys fine. */
    @Test
    fun theAppOpeningAVersion26DatabaseKeepsEveryRow() {
        val name = "migration-test-27-app.db"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(name)
        lateinit var countsBefore: Map<String, Int>
        lateinit var rowsBefore: List<List<String?>>
        lateinit var syncedBefore: List<List<String?>>
        helper.createDatabase(name, 26).apply {
            fillVersion26(this)
            countsBefore = counts26(this); rowsBefore = bookRows(this); syncedBefore = syncedRows26(this)
            close()
        }
        val room = Room.databaseBuilder(context, ReedDatabase::class.java, name).addMigrations(*ALL_MIGRATIONS).build()
        try {
            val db = room.openHelper.writableDatabase
            assertEquals(countsBefore, counts26(db))
            assertEquals(rowsBefore, bookRows(db))
            assertEquals(syncedBefore, syncedRows26(db))
            db.query("PRAGMA foreign_key_check").use { c -> assertFalse("no row points at a missing book", c.moveToFirst()) }
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }

    // ---- version 28 (Step 47: sentence starts from the word times) ----

    private fun fillVersion27(db: SupportSQLiteDatabase) = fillVersion26(db).apply {
        execSQL("UPDATE synced_chapters SET word_version = 1 WHERE book_id = 'b4'")
        execSQL("INSERT INTO word_timings (book_id, audio_chapter, chapter, sentence, char, start_ms, end_ms) VALUES ('b4', 0, 3, 7, 4, 2486250, NULL)")
        execSQL("INSERT INTO word_pieces (book_id, audio_chapter, start_ms, end_ms, words, failed, created_at) VALUES ('b4', 0, 2480000, 2494000, 31, NULL, 14)")
    }

    private fun counts27(db: SupportSQLiteDatabase) = counts26(db) +
        ("word_timings" to db.query("SELECT COUNT(*) FROM word_timings").use { c -> c.moveToFirst(); c.getInt(0) }) +
        ("word_pieces" to db.query("SELECT COUNT(*) FROM word_pieces").use { c -> c.moveToFirst(); c.getInt(0) })

    private fun syncMapRows(db: SupportSQLiteDatabase) = db.query("SELECT book_id, chapter, sentence, start_ms FROM sync_map ORDER BY book_id, chapter, sentence")
        .use { c -> buildList { while (c.moveToNext()) add((0 until c.columnCount).map { if (c.isNull(it)) null else c.getString(it) }) } }

    private fun wordRows(db: SupportSQLiteDatabase) = db.query("SELECT book_id, audio_chapter, chapter, sentence, char, start_ms, end_ms FROM word_timings ORDER BY 1, 3, 4, 5")
        .use { c -> buildList { while (c.moveToNext()) add((0 until c.columnCount).map { if (c.isNull(it)) null else c.getString(it) }) } }

    @Test
    fun version27To28AddsTheStartColumnsAndKeepsEveryRow() {
        val name = "migration-test-28.db"
        lateinit var countsBefore: Map<String, Int>
        lateinit var rowsBefore: List<List<String?>>
        lateinit var marksBefore: List<List<String?>>
        lateinit var syncedBefore: List<List<String?>>
        lateinit var mapBefore: List<List<String?>>
        lateinit var wordsBefore: List<List<String?>>
        helper.createDatabase(name, 27).apply {
            fillVersion27(this)
            countsBefore = counts27(this); rowsBefore = bookRows(this); marksBefore = bookmarkRows(this); syncedBefore = syncedRows26(this)
            mapBefore = syncMapRows(this); wordsBefore = wordRows(this)
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 28, true, MIGRATION_27_28)
        assertEquals(countsBefore, counts27(db))
        assertEquals(rowsBefore, bookRows(db))
        assertEquals(marksBefore, bookmarkRows(db))
        assertEquals(syncedBefore, syncedRows26(db))
        assertEquals(mapBefore, syncMapRows(db))
        assertEquals(wordsBefore, wordRows(db))
        assertTrue("the test really filled the sync map and word times", mapBefore.isNotEmpty() && wordsBefore.size == 1)
        // the new columns start empty: no start corrected, no confidence (so those words are found again)
        db.query("SELECT COUNT(*) FROM sync_map WHERE aligned_ms IS NOT NULL").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM synced_chapters WHERE start_version IS NOT NULL").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM word_timings WHERE confidence IS NULL AND onset_ms IS NULL").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
    }

    /** The app's own way of opening a version-27 file: every row kept, foreign keys fine. */
    @Test
    fun theAppOpeningAVersion27DatabaseKeepsEveryRow() {
        val name = "migration-test-28-app.db"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(name)
        lateinit var countsBefore: Map<String, Int>
        lateinit var mapBefore: List<List<String?>>
        helper.createDatabase(name, 27).apply {
            fillVersion27(this)
            countsBefore = counts27(this); mapBefore = syncMapRows(this)
            close()
        }
        val room = Room.databaseBuilder(context, ReedDatabase::class.java, name).addMigrations(*ALL_MIGRATIONS).build()
        try {
            val db = room.openHelper.writableDatabase
            assertEquals(countsBefore, counts27(db))
            assertEquals(mapBefore, syncMapRows(db))
            db.query("PRAGMA foreign_key_check").use { c -> assertFalse("no row points at a missing book", c.moveToFirst()) }
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }

    // ---- version 29 (Step 48: comics) ----

    private fun fillVersion28(db: SupportSQLiteDatabase) = fillVersion27(db).apply {
        execSQL("UPDATE sync_map SET aligned_ms = start_ms - 40 WHERE book_id = 'b4'")
        execSQL("UPDATE synced_chapters SET start_version = 1 WHERE book_id = 'b4'")
    }

    @Test
    fun version28To29AddsComicsAndKeepsEveryRow() {
        val name = "migration-test-29.db"
        lateinit var countsBefore: Map<String, Int>
        lateinit var rowsBefore: List<List<String?>>
        lateinit var marksBefore: List<List<String?>>
        lateinit var syncedBefore: List<List<String?>>
        lateinit var mapBefore: List<List<String?>>
        lateinit var wordsBefore: List<List<String?>>
        helper.createDatabase(name, 28).apply {
            fillVersion28(this)
            countsBefore = counts27(this); rowsBefore = bookRows(this); marksBefore = bookmarkRows(this); syncedBefore = syncedRows26(this)
            mapBefore = syncMapRows(this); wordsBefore = wordRows(this)
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 29, true, MIGRATION_28_29)
        assertEquals(countsBefore, counts27(db))
        assertEquals(rowsBefore, bookRows(db))
        assertEquals(marksBefore, bookmarkRows(db))
        assertEquals(syncedBefore, syncedRows26(db))
        assertEquals(mapBefore, syncMapRows(db))
        assertEquals(wordsBefore, wordRows(db))
        assertTrue("the test really filled the books", rowsBefore.isNotEmpty())
        // every book so far is not a comic, has no comic place, and there are no pages yet
        db.query("SELECT COUNT(*) FROM books WHERE page_count = 0 AND comic_page IS NULL AND comic_fit IS NULL AND comic_direction IS NULL AND comic_sha256 IS NULL")
            .use { c -> c.moveToFirst(); assertEquals(rowsBefore.size, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM comic_pages").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        // the pages table takes a comic's pages, and removing the book removes them (the foreign key cascades)
        db.execSQL("PRAGMA foreign_keys = ON")
        db.execSQL("INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at, page_count) VALUES ('c1', 'Comic', '', NULL, NULL, '', 0, 1, 2)")
        db.execSQL("INSERT INTO comic_pages (book_id, page_index, path, width, height) VALUES ('c1', 0, 'books/c1/pages/0001.jpg', 800, 1200), ('c1', 1, 'books/c1/pages/0002.png', 800, 1200)")
        db.execSQL("DELETE FROM books WHERE id = 'c1'")
        db.query("SELECT COUNT(*) FROM comic_pages").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
    }

    /** The app's own way of opening a version-28 file: every row kept, foreign keys fine. */
    @Test
    fun theAppOpeningAVersion28DatabaseKeepsEveryRow() {
        val name = "migration-test-29-app.db"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(name)
        lateinit var countsBefore: Map<String, Int>
        lateinit var mapBefore: List<List<String?>>
        lateinit var rowsBefore: List<List<String?>>
        helper.createDatabase(name, 28).apply {
            fillVersion28(this)
            countsBefore = counts27(this); mapBefore = syncMapRows(this); rowsBefore = bookRows(this)
            close()
        }
        val room = Room.databaseBuilder(context, ReedDatabase::class.java, name).addMigrations(*ALL_MIGRATIONS).build()
        try {
            val db = room.openHelper.writableDatabase
            assertEquals(countsBefore, counts27(db))
            assertEquals(mapBefore, syncMapRows(db))
            assertEquals(rowsBefore, bookRows(db))
            db.query("PRAGMA foreign_key_check").use { c -> assertFalse("no row points at a missing book", c.moveToFirst()) }
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }

    /** A version-29 file with a comic in it (pages, a place), on top of everything before. */
    private fun fillVersion29(db: SupportSQLiteDatabase) = fillVersion28(db).apply {
        execSQL("INSERT INTO books (id, title, author, cover_path, epub_path, audio_paths, progress, added_at, page_count, comic_page, comic_sha256) VALUES ('c9', 'Comic', '', 'books/c9/cover.jpg', NULL, '', 0.5, 9, 2, 1, 'abc')")
        execSQL("INSERT INTO comic_pages (book_id, page_index, path, width, height) VALUES ('c9', 0, 'books/c9/pages/0001.jpg', 800, 1200), ('c9', 1, 'books/c9/pages/0002.png', 800, 1200)")
    }

    private fun comicPageRows(db: SupportSQLiteDatabase) = db.query("SELECT book_id, page_index, path, width, height FROM comic_pages ORDER BY 1, 2").use { c ->
        buildList { while (c.moveToNext()) add((0 until c.columnCount).map { c.getString(it) }) }
    }

    @Test
    fun version29To30AddsPageBookmarksAndKeepsEveryRow() {
        val name = "migration-test-30.db"
        lateinit var countsBefore: Map<String, Int>
        lateinit var rowsBefore: List<List<String?>>
        lateinit var marksBefore: List<List<String?>>
        lateinit var mapBefore: List<List<String?>>
        lateinit var wordsBefore: List<List<String?>>
        lateinit var pagesBefore: List<List<String?>>
        helper.createDatabase(name, 29).apply {
            fillVersion29(this)
            countsBefore = counts27(this); rowsBefore = bookRows(this); marksBefore = bookmarkRows(this)
            mapBefore = syncMapRows(this); wordsBefore = wordRows(this); pagesBefore = comicPageRows(this)
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 30, true, MIGRATION_29_30)
        assertEquals(countsBefore, counts27(db))
        assertEquals(rowsBefore, bookRows(db))
        assertEquals(marksBefore, bookmarkRows(db))
        assertEquals(mapBefore, syncMapRows(db))
        assertEquals(wordsBefore, wordRows(db))
        assertEquals(pagesBefore, comicPageRows(db))
        assertEquals(2, pagesBefore.size)
        // every book's cover is its first page, no page has a name yet, there are no page bookmarks
        db.query("SELECT COUNT(*) FROM books WHERE comic_cover_page = 0").use { c -> c.moveToFirst(); assertEquals(rowsBefore.size, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM comic_pages WHERE label IS NULL").use { c -> c.moveToFirst(); assertEquals(2, c.getInt(0)) }
        db.query("SELECT comic_page FROM books WHERE id = 'c9'").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM comic_bookmarks").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        // the bookmarks table takes page bookmarks, and removing the comic removes them (the foreign key cascades)
        db.execSQL("PRAGMA foreign_keys = ON")
        db.execSQL("INSERT INTO comic_bookmarks (book_id, page_index, created_at) VALUES ('c9', 0, 5), ('c9', 1, 6)")
        db.execSQL("DELETE FROM books WHERE id = 'c9'")
        db.query("SELECT COUNT(*) FROM comic_bookmarks").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM comic_pages").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
    }

    /** The app's own way of opening a version-29 file: every row kept, foreign keys fine. */
    @Test
    fun theAppOpeningAVersion29DatabaseKeepsEveryRow() {
        val name = "migration-test-30-app.db"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(name)
        lateinit var countsBefore: Map<String, Int>
        lateinit var mapBefore: List<List<String?>>
        lateinit var rowsBefore: List<List<String?>>
        lateinit var pagesBefore: List<List<String?>>
        helper.createDatabase(name, 29).apply {
            fillVersion29(this)
            countsBefore = counts27(this); mapBefore = syncMapRows(this); rowsBefore = bookRows(this); pagesBefore = comicPageRows(this)
            close()
        }
        val room = Room.databaseBuilder(context, ReedDatabase::class.java, name).addMigrations(*ALL_MIGRATIONS).build()
        try {
            val db = room.openHelper.writableDatabase
            assertEquals(countsBefore, counts27(db))
            assertEquals(mapBefore, syncMapRows(db))
            assertEquals(rowsBefore, bookRows(db))
            assertEquals(pagesBefore, comicPageRows(db))
            db.query("PRAGMA foreign_key_check").use { c -> assertFalse("no row points at a missing book", c.moveToFirst()) }
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }

    /** A version-30 file: everything before plus a page bookmark and a named page. */
    private fun fillVersion30(db: SupportSQLiteDatabase) = fillVersion29(db).apply {
        execSQL("UPDATE comic_pages SET label = 'Cover' WHERE book_id = 'c9' AND page_index = 0")
        execSQL("INSERT INTO comic_bookmarks (book_id, page_index, created_at) VALUES ('c9', 1, 7)")
    }

    /** Every row of every table, by the columns the table had BEFORE the migration (so new columns don't count). */
    private fun everyRow(db: SupportSQLiteDatabase, columns: Map<String, List<String>>) = columns.mapValues { (table, cols) ->
        db.query("SELECT ${cols.joinToString { "`$it`" }} FROM `$table` ORDER BY ${cols.indices.joinToString { "${it + 1}" }}").use { c ->
            buildList { while (c.moveToNext()) add((0 until c.columnCount).map { if (c.isNull(it)) null else c.getString(it) }) }
        }
    }

    private fun tableColumns(db: SupportSQLiteDatabase): Map<String, List<String>> {
        val tables = db.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' AND name NOT IN ('android_metadata', 'room_master_table') ORDER BY name")
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        return tables.associateWith { t -> db.query("PRAGMA table_info(`$t`)").use { c -> buildList { while (c.moveToNext()) add(c.getString(1)) } } }
    }

    @Test
    fun version30To31AddsThePictureTablesAndKeepsEveryRow() {
        val name = "migration-test-31.db"
        lateinit var columns: Map<String, List<String>>
        lateinit var before: Map<String, List<List<String?>>>
        helper.createDatabase(name, 30).apply {
            fillVersion30(this)
            columns = tableColumns(this); before = everyRow(this, columns)
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 31, true, MIGRATION_30_31)
        // every existing table: the same rows, value for value (sentence IDs, the sync map, word timings, comics…)
        assertEquals(before, everyRow(db, columns))
        assertTrue("the test file has sync map rows to compare", before.getValue("sync_map").isNotEmpty())
        android.util.Log.i("MigrationTest", "30 -> 31 rows per table: " + before.mapValues { it.value.size })
        // the new tables are empty, and no book's pictures have been read yet
        for (t in listOf("picture_lines", "picture_line_timings", "picture_chapters")) {
            db.query("SELECT COUNT(*) FROM $t").use { c -> c.moveToFirst(); assertEquals(t, 0, c.getInt(0)) }
        }
        db.query("SELECT COUNT(*) FROM books WHERE pictures_read_version = 0").use { c -> c.moveToFirst(); assertEquals(before.getValue("books").size, c.getInt(0)) }
        // the new tables take rows, and removing the book removes them (the foreign keys cascade)
        db.execSQL("PRAGMA foreign_keys = ON")
        val book = before.getValue("books").first()[columns.getValue("books").indexOf("id")]
        db.execSQL("INSERT INTO picture_lines VALUES ('$book', 3, 0, 0, 'images/map.png', 'TO THE SEA', 1, 2, 30, 12, 0.98, 4, 1, 1)")
        db.execSQL("INSERT INTO picture_line_timings VALUES ('$book', 3, 0, 0, 2, 61000, 62000, 1, '61000,61500,61800')")
        db.execSQL("INSERT INTO picture_chapters VALUES ('$book', 2, 1, 1, 1, 1, 1, 400, 380, 9)")
        db.execSQL("DELETE FROM books WHERE id = '$book'")
        for (t in listOf("picture_lines", "picture_line_timings", "picture_chapters")) {
            db.query("SELECT COUNT(*) FROM $t").use { c -> c.moveToFirst(); assertEquals(t, 0, c.getInt(0)) }
        }
    }

    /** The app's own way of opening a version-30 file: every row kept, foreign keys fine. */
    @Test
    fun theAppOpeningAVersion30DatabaseKeepsEveryRow() {
        val name = "migration-test-31-app.db"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(name)
        lateinit var columns: Map<String, List<String>>
        lateinit var before: Map<String, List<List<String?>>>
        helper.createDatabase(name, 30).apply {
            fillVersion30(this)
            columns = tableColumns(this); before = everyRow(this, columns)
            close()
        }
        val room = Room.databaseBuilder(context, ReedDatabase::class.java, name).addMigrations(*ALL_MIGRATIONS).build()
        try {
            val db = room.openHelper.writableDatabase
            assertEquals(before, everyRow(db, columns))
            db.query("PRAGMA foreign_key_check").use { c -> assertFalse("no row points at a missing book", c.moveToFirst()) }
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }

    /** A version-31 file: everything before plus a picture line, its timing and the chapter's picture marker. */
    private fun fillVersion31(db: SupportSQLiteDatabase) = fillVersion30(db).apply {
        val book = query("SELECT id FROM books ORDER BY id LIMIT 1").use { c -> c.moveToFirst(); c.getString(0) }
        execSQL("INSERT INTO picture_lines VALUES ('$book', 3, 0, 0, 'images/map.png', 'TO THE SEA', 1, 2, 30, 12, 0.98, 4, 1, 1)")
        execSQL("INSERT INTO picture_line_timings VALUES ('$book', 3, 0, 0, 2, 61000, 62000, 1, '61000,61500,61800')")
        execSQL("INSERT INTO picture_chapters VALUES ('$book', 2, 1, 1, 1, 1, 1, 400, 380, 9)")
    }

    @Test
    fun version31To32AddsPictureStartsAndKeepsEveryRow() {
        val name = "migration-test-32.db"
        lateinit var columns: Map<String, List<String>>
        lateinit var before: Map<String, List<List<String?>>>
        helper.createDatabase(name, 31).apply {
            fillVersion31(this)
            columns = tableColumns(this); before = everyRow(this, columns)
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 32, true, MIGRATION_31_32)
        // every existing table: the same rows, value for value (the sync map, word timings, picture lines…)
        assertEquals(before, everyRow(db, columns))
        assertTrue("the test file has sync map rows to compare", before.getValue("sync_map").isNotEmpty())
        assertTrue("the test file has picture lines to compare", before.getValue("picture_lines").isNotEmpty())
        android.util.Log.i("MigrationTest", "31 -> 32 rows per table: " + before.mapValues { it.value.size })
        db.query("SELECT COUNT(*) FROM picture_starts").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        // the new table takes rows, and removing the book removes them (the foreign key cascades)
        db.execSQL("PRAGMA foreign_keys = ON")
        val book = before.getValue("books").first()[columns.getValue("books").indexOf("id")]
        db.execSQL("INSERT INTO picture_starts VALUES ('$book', 3, 5, 2, 61000, 66300, 1)")
        db.execSQL("DELETE FROM books WHERE id = '$book'")
        db.query("SELECT COUNT(*) FROM picture_starts").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
    }

    /** A version-32 file: everything before plus a moved picture start. */
    private fun fillVersion32(db: SupportSQLiteDatabase) = fillVersion31(db).apply {
        val book = query("SELECT id FROM books ORDER BY id LIMIT 1").use { c -> c.moveToFirst(); c.getString(0) }
        execSQL("INSERT INTO picture_starts VALUES ('$book', 3, 5, 2, 61000, 66300, 1)")
    }

    @Test
    fun version32To33AddsSyncReportsAndKeepsEveryRow() {
        val name = "migration-test-33.db"
        lateinit var columns: Map<String, List<String>>
        lateinit var before: Map<String, List<List<String?>>>
        helper.createDatabase(name, 32).apply {
            fillVersion32(this)
            columns = tableColumns(this); before = everyRow(this, columns)
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 33, true, MIGRATION_32_33)
        // every existing table: the same rows, value for value (the sync map, word timings, picture starts…)
        assertEquals(before, everyRow(db, columns))
        assertTrue("the test file has sync map rows to compare", before.getValue("sync_map").isNotEmpty())
        assertTrue("the test file has picture starts to compare", before.getValue("picture_starts").isNotEmpty())
        android.util.Log.i("MigrationTest", "32 -> 33 rows per table: " + before.mapValues { it.value.size })
        for (t in listOf("sync_reports", "sync_log", "sync_logging")) {
            db.query("SELECT COUNT(*) FROM $t").use { c -> c.moveToFirst(); assertEquals(t, 0, c.getInt(0)) }
        }
        // the new tables take rows; removing the book removes its logging switch but keeps its reports and log
        db.execSQL("PRAGMA foreign_keys = ON")
        val book = before.getValue("books").first()[columns.getValue("books").indexOf("id")]
        db.execSQL(
            "INSERT INTO sync_reports VALUES (NULL, '$book', 'A Title', 7, 6, 5045000, 4, 112, 10, 11, 'ahead', '', " +
                "'listen,resync', NULL, NULL, 0, 'nothing', 'still_wrong')",
        )
        db.execSQL("INSERT INTO sync_log VALUES (NULL, '$book', 12, 'jump', 'to_ms=61000', 60)")
        db.execSQL("INSERT INTO sync_logging VALUES ('$book', 10, 1209600010, 1)")
        db.execSQL("DELETE FROM books WHERE id = '$book'")
        db.query("SELECT COUNT(*) FROM sync_logging").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM sync_reports").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM sync_log").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
    }

    /** The app's own way of opening a version-32 file: every row kept, foreign keys fine. */
    @Test
    fun theAppOpeningAVersion32DatabaseKeepsEveryRow() {
        val name = "migration-test-33-app.db"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(name)
        lateinit var columns: Map<String, List<String>>
        lateinit var before: Map<String, List<List<String?>>>
        helper.createDatabase(name, 32).apply {
            fillVersion32(this)
            columns = tableColumns(this); before = everyRow(this, columns)
            close()
        }
        val room = Room.databaseBuilder(context, ReedDatabase::class.java, name).addMigrations(*ALL_MIGRATIONS).build()
        try {
            val db = room.openHelper.writableDatabase
            assertEquals(before, everyRow(db, columns))
            db.query("PRAGMA foreign_key_check").use { c -> assertFalse("no row points at a missing book", c.moveToFirst()) }
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }

    /** The app's own way of opening a version-31 file: every row kept, foreign keys fine. */
    @Test
    fun theAppOpeningAVersion31DatabaseKeepsEveryRow() {
        val name = "migration-test-32-app.db"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(name)
        lateinit var columns: Map<String, List<String>>
        lateinit var before: Map<String, List<List<String?>>>
        helper.createDatabase(name, 31).apply {
            fillVersion31(this)
            columns = tableColumns(this); before = everyRow(this, columns)
            close()
        }
        val room = Room.databaseBuilder(context, ReedDatabase::class.java, name).addMigrations(*ALL_MIGRATIONS).build()
        try {
            val db = room.openHelper.writableDatabase
            assertEquals(before, everyRow(db, columns))
            db.query("PRAGMA foreign_key_check").use { c -> assertFalse("no row points at a missing book", c.moveToFirst()) }
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }
}
