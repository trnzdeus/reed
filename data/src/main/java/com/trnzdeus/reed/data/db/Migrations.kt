package com.trnzdeus.reed.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Upgrades phones that already have a version-1 database, WITHOUT losing their books.
 * (Each time the tables change, the version number goes up and we add one of these.)
 */
internal val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // New columns for spotting duplicates. Existing books just get "no value" (NULL).
        db.execSQL("ALTER TABLE books ADD COLUMN epub_identifier TEXT")
        db.execSQL("ALTER TABLE books ADD COLUMN epub_sha256 TEXT")
        // Real import works now, so the 6 made-up sample books go away. Imported books are kept.
        db.execSQL("DELETE FROM books WHERE id LIKE 'fake-%'")
    }
}

/** Version 3: the shared bookmark (a sentence ID) and when it was last saved. Existing books start "not started". */
internal val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE books ADD COLUMN bookmark_chapter INTEGER")
        db.execSQL("ALTER TABLE books ADD COLUMN bookmark_sentence INTEGER")
        db.execSQL("ALTER TABLE books ADD COLUMN bookmark_updated_at INTEGER")
    }
}

/** Version 4: a table for the Reader's settings (one row). Nothing to copy: no settings existed before. */
internal val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS reader_settings (id INTEGER NOT NULL, text_size_sp INTEGER NOT NULL, theme TEXT, PRIMARY KEY(id))",
        )
    }
}

/** Version 5: where listening stopped (audio file + position), separate from the reading bookmark. */
internal val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE books ADD COLUMN audio_file_index INTEGER")
        db.execSQL("ALTER TABLE books ADD COLUMN audio_position_ms INTEGER")
        db.execSQL("ALTER TABLE books ADD COLUMN audio_updated_at INTEGER")
    }
}

/** Version 6: remember whether Reed has asked for the notification permission. */
internal val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE reader_settings ADD COLUMN asked_notifications INTEGER NOT NULL DEFAULT 0")
    }
}

/** Version 7: each book remembers its listening speed (existing books: normal speed). */
internal val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE books ADD COLUMN playback_speed REAL NOT NULL DEFAULT 1.0")
    }
}

/** Version 8: the audio chapters the chapter finder found (existing books: not looked for yet). */
internal val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE books ADD COLUMN chapters_version INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS audio_chapters (book_id TEXT NOT NULL, position INTEGER NOT NULL, title TEXT, " +
                "start_ms INTEGER NOT NULL, end_ms INTEGER NOT NULL, epub_chapter INTEGER, epub_title TEXT, " +
                "PRIMARY KEY(book_id, position), FOREIGN KEY(book_id) REFERENCES books(id) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
    }
}

/** Version 9: the sync map (a start time for each sentence) and which audio chapters are synced. */
internal val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS sync_map (book_id TEXT NOT NULL, chapter INTEGER NOT NULL, sentence INTEGER NOT NULL, " +
                "start_ms INTEGER NOT NULL, PRIMARY KEY(book_id, chapter, sentence), " +
                "FOREIGN KEY(book_id) REFERENCES books(id) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS synced_chapters (book_id TEXT NOT NULL, audio_chapter INTEGER NOT NULL, " +
                "start_ms INTEGER NOT NULL, end_ms INTEGER NOT NULL, engine_version INTEGER NOT NULL, synced_at INTEGER NOT NULL, " +
                "sentence_count INTEGER NOT NULL, loudness_ms INTEGER NOT NULL, align_ms INTEGER NOT NULL, " +
                "PRIMARY KEY(book_id, audio_chapter), FOREIGN KEY(book_id) REFERENCES books(id) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
    }
}

/** Version 10: the listening highlight style (existing settings get the default, Flow). */
internal val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE reader_settings ADD COLUMN highlight_style TEXT NOT NULL DEFAULT 'FLOW'")
    }
}

/**
 * Version 11: where each audio chapter's text ends (existing rows: not known until the chapters are looked at again,
 * which finder version 4 does), and whether the import help was seen.
 */
internal val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE audio_chapters ADD COLUMN epub_end INTEGER")
        db.execSQL("ALTER TABLE reader_settings ADD COLUMN import_help_seen INTEGER NOT NULL DEFAULT 0")
    }
}

/**
 * Version 12 (Step 31): how books are prepared. Existing books stay Automatic (what Reed did before); the battery
 * switches start as "only while charging" off, "pause below 20%" on; the ask-once panel hasn't been answered yet.
 */
internal val MIGRATION_11_12 = object : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE books ADD COLUMN prepare_mode TEXT NOT NULL DEFAULT 'AUTOMATIC'")
        db.execSQL("ALTER TABLE reader_settings ADD COLUMN prepare_mode TEXT NOT NULL DEFAULT 'AUTOMATIC'")
        db.execSQL("ALTER TABLE reader_settings ADD COLUMN prepare_asked INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE reader_settings ADD COLUMN only_while_charging INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE reader_settings ADD COLUMN pause_below_20 INTEGER NOT NULL DEFAULT 1")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `prepare_requests` (`book_id` TEXT NOT NULL, `audio_chapter` INTEGER NOT NULL, " +
                "`resync` INTEGER NOT NULL, PRIMARY KEY(`book_id`, `audio_chapter`), " +
                "FOREIGN KEY(`book_id`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
    }
}

/** Version 13 (Step 32): a new, empty bookmarks table. Nothing else changes, so every book, sync and setting is kept. */
internal val MIGRATION_12_13 = object : Migration(12, 13) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `bookmarks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `book_id` TEXT NOT NULL, " +
                "`chapter` INTEGER NOT NULL, `sentence` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, " +
                "FOREIGN KEY(`book_id`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_bookmarks_book_id_chapter_sentence` ON `bookmarks` (`book_id`, `chapter`, `sentence`)",
        )
    }
}

/** Version 14 (Step 33): a new, empty highlights table (highlights and their notes). Nothing else changes. */
internal val MIGRATION_13_14 = object : Migration(13, 14) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `highlights` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `book_id` TEXT NOT NULL, " +
                "`start_chapter` INTEGER NOT NULL, `start_sentence` INTEGER NOT NULL, `start_offset` INTEGER NOT NULL, " +
                "`end_chapter` INTEGER NOT NULL, `end_sentence` INTEGER NOT NULL, `end_offset` INTEGER NOT NULL, `note` TEXT, " +
                "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                "FOREIGN KEY(`book_id`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_highlights_book_id` ON `highlights` (`book_id`)")
    }
}

/** Version 15 (Step 34): the word index (two new, empty tables; filled on the phone). Nothing else changes. */
internal val MIGRATION_14_15 = object : Migration(14, 15) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `word_index` (`book_id` TEXT NOT NULL, `word` TEXT NOT NULL, `chapter` INTEGER NOT NULL, " +
                "`sentence` INTEGER NOT NULL, `start` INTEGER NOT NULL, `length` INTEGER NOT NULL, " +
                "PRIMARY KEY(`book_id`, `chapter`, `sentence`, `start`), " +
                "FOREIGN KEY(`book_id`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_word_index_book_id_word` ON `word_index` (`book_id`, `word`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `word_index_done` (`book_id` TEXT NOT NULL, `version` INTEGER NOT NULL, `words` INTEGER NOT NULL, " +
                "`took_ms` INTEGER NOT NULL, PRIMARY KEY(`book_id`), " +
                "FOREIGN KEY(`book_id`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
    }
}

/** Version 16 (Step 35): the Timing offsets per kind of audio output (a new, empty table; nothing else changes). */
internal val MIGRATION_15_16 = object : Migration(15, 16) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `output_offsets` (`key` TEXT NOT NULL, `offset_ms` INTEGER NOT NULL, PRIMARY KEY(`key`))")
    }
}

/**
 * 16 → 17: the Timing offsets per kind of output become earphone profiles (Step 36). The table is renamed, not copied,
 * so Step 35's values stay exactly as they were; the existing rows get their names. Plus "asked for Nearby devices".
 */
internal val MIGRATION_16_17 = object : Migration(16, 17) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `output_offsets` RENAME TO `output_profiles`")
        db.execSQL("ALTER TABLE `output_profiles` ADD COLUMN `name` TEXT")
        db.execSQL("ALTER TABLE `output_profiles` ADD COLUMN `last_used_at` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE `output_profiles` SET `name` = 'Phone speaker' WHERE `key` = 'speaker'")
        db.execSQL("UPDATE `output_profiles` SET `name` = 'Wired' WHERE `key` = 'wired'")
        db.execSQL("UPDATE `output_profiles` SET `name` = 'Bluetooth' WHERE `key` = 'bluetooth'")
        db.execSQL("ALTER TABLE `reader_settings` ADD COLUMN `asked_bluetooth` INTEGER NOT NULL DEFAULT 0")
    }
}

/** 17 → 18: the landmarks table ("Narrator is here", Step 38). Nothing else changes. */
internal val MIGRATION_17_18 = object : Migration(17, 18) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `landmarks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `book_id` TEXT NOT NULL, " +
                "`chapter` INTEGER NOT NULL, `sentence` INTEGER NOT NULL, `audio_ms` INTEGER NOT NULL, `source` TEXT NOT NULL, " +
                "`created_at` INTEGER NOT NULL, `replaced` TEXT, `removed` TEXT, `chapter_synced_at` INTEGER, " +
                "FOREIGN KEY(`book_id`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_landmarks_book_id` ON `landmarks` (`book_id`)")
    }
}

/** 18 → 19: whether each audio chapter's start was found or is still a guess (Step 39). Existing ones were all found. */
internal val MIGRATION_18_19 = object : Migration(18, 19) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `audio_chapters` ADD COLUMN `start_found` INTEGER NOT NULL DEFAULT 1")
    }
}

/** 19 → 20: the sync_clauses table (clause start times inside sentences, Step 40c). Nothing else changes. */
internal val MIGRATION_19_20 = object : Migration(19, 20) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sync_clauses` (`book_id` TEXT NOT NULL, `chapter` INTEGER NOT NULL, `sentence` INTEGER NOT NULL, " +
                "`char_start` INTEGER NOT NULL, `start_ms` INTEGER NOT NULL, PRIMARY KEY(`book_id`, `chapter`, `sentence`, `char_start`), " +
                "FOREIGN KEY(`book_id`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_clauses_book_id` ON `sync_clauses` (`book_id`)")
    }
}

/** 20 → 21: the narrator_habits table (each chapter's learned narrator habits, Step 41). Nothing else changes. */
internal val MIGRATION_20_21 = object : Migration(20, 21) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `narrator_habits` (`book_id` TEXT NOT NULL, `audio_chapter` INTEGER NOT NULL, " +
                "`sentence_pause` REAL NOT NULL, `paragraph_pause` REAL, `clause_pause` REAL, `breath_pause` REAL, " +
                "`frames_per_unit` REAL NOT NULL, `learned_from` INTEGER NOT NULL, PRIMARY KEY(`book_id`, `audio_chapter`), " +
                "FOREIGN KEY(`book_id`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
    }
}

/**
 * 21 → 22 (Step 41e): a chapter's text can start and end inside an EPUB file. audio_chapters + start_sentence (0 = the
 * file's start, as before) and end_sentence (null = the end file's start, as before); synced_chapters + the text range it
 * was synced with (null = before this version: whole files) and its word count (for the "Sync unsure" check). Only new columns: no saved place (bookmarks, highlights,
 * notes, reading place, corrections, sync rows) changes, because sentence IDs don't change.
 */
internal val MIGRATION_21_22 = object : Migration(21, 22) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `audio_chapters` ADD COLUMN `start_sentence` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `audio_chapters` ADD COLUMN `end_sentence` INTEGER")
        for (column in listOf("first_chapter", "first_sentence", "end_chapter", "end_sentence", "words")) {
            db.execSQL("ALTER TABLE `synced_chapters` ADD COLUMN `$column` INTEGER")
        }
    }
}

/**
 * 22 → 23 (Step 42): a book may have no EPUB (an audiobook-only book, Step 42b). SQLite can't loosen `epub_path`'s
 * NOT NULL in place, so the books table is rebuilt: a new table, every row copied column by column, the old one dropped,
 * the new one renamed. Nothing else changes; every other table keeps its rows (they point at books by id).
 *
 * The danger in a rebuild: if foreign keys were switched on, dropping the old table would delete every bookmark,
 * highlight, note, sync row and correction with it (ON DELETE CASCADE). So it refuses to run unless they're off (Room
 * switches them on only after migrating), and checks every book was copied before dropping anything.
 */
internal val MIGRATION_22_23 = object : Migration(22, 23) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val foreignKeysOn = db.query("PRAGMA foreign_keys").use { it.moveToFirst() && it.getInt(0) != 0 }
        check(!foreignKeysOn) { "Not rebuilding books while foreign keys are on: dropping it would delete its bookmarks" }
        val before = count(db, "books")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `books_new` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `author` TEXT NOT NULL, " +
                "`cover_path` TEXT, `epub_path` TEXT, `audio_paths` TEXT NOT NULL, `progress` REAL NOT NULL, `added_at` INTEGER NOT NULL, " +
                "`epub_identifier` TEXT, `epub_sha256` TEXT, `bookmark_chapter` INTEGER, `bookmark_sentence` INTEGER, " +
                "`bookmark_updated_at` INTEGER, `audio_file_index` INTEGER, `audio_position_ms` INTEGER, `audio_updated_at` INTEGER, " +
                "`playback_speed` REAL NOT NULL DEFAULT 1.0, `chapters_version` INTEGER NOT NULL DEFAULT 0, " +
                "`prepare_mode` TEXT NOT NULL DEFAULT 'AUTOMATIC', PRIMARY KEY(`id`))",
        )
        val columns = BOOK_COLUMNS_22.joinToString(", ") { "`$it`" }
        db.execSQL("INSERT INTO `books_new` ($columns) SELECT $columns FROM `books`")
        val copied = count(db, "books_new")
        check(copied == before) { "Copied $copied of $before books: not dropping the old table" }
        db.execSQL("DROP TABLE `books`")
        db.execSQL("ALTER TABLE `books_new` RENAME TO `books`")
    }

    private fun count(db: SupportSQLiteDatabase, table: String): Long =
        db.query("SELECT COUNT(*) FROM `$table`").use { it.moveToFirst(); it.getLong(0) }
}

/** Every column of books in version 22, so the rebuild copies all of them (a column left out would be lost). */
internal val BOOK_COLUMNS_22 = listOf(
    "id", "title", "author", "cover_path", "epub_path", "audio_paths", "progress", "added_at", "epub_identifier", "epub_sha256",
    "bookmark_chapter", "bookmark_sentence", "bookmark_updated_at", "audio_file_index", "audio_position_ms", "audio_updated_at",
    "playback_speed", "chapters_version", "prepare_mode",
)

/**
 * 23 → 24 (Step 42b): + audio_bookmarks, bookmarks at an audio time (audiobook-only books have no sentence to point at).
 * Only adds a new, empty table and its index; nothing that exists is changed, copied or rebuilt.
 */
internal val MIGRATION_23_24 = object : Migration(23, 24) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `audio_bookmarks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `book_id` TEXT NOT NULL, " +
                "`position_ms` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, " +
                "FOREIGN KEY(`book_id`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_audio_bookmarks_book_id_position_ms` ON `audio_bookmarks` (`book_id`, `position_ms`)")
    }
}

/**
 * 24 → 25 (Step 43): + books.audio_names (the picked audio files' original names; '' = not known) and
 * bookmarks.from_audio_ms (the audio time of a bookmark that began as an audio bookmark). Only two new columns:
 * nothing that exists is changed, copied or rebuilt.
 */
internal val MIGRATION_24_25 = object : Migration(24, 25) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `books` ADD COLUMN `audio_names` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `bookmarks` ADD COLUMN `from_audio_ms` INTEGER")
    }
}

/**
 * Version 26 (Step 45): what the speech model's landmark pass heard (a table of its own, apart from the user's own
 * corrections), and which chapters it has improved. Additive only: no row of any other table changes.
 */
internal val MIGRATION_25_26 = object : Migration(25, 26) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `auto_landmarks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `book_id` TEXT NOT NULL, " +
                "`audio_chapter` INTEGER NOT NULL, `chapter` INTEGER, `sentence` INTEGER, `at_ms` INTEGER, `heard_ms` INTEGER, " +
                "`inside` INTEGER NOT NULL, `kept` INTEGER NOT NULL, `reason` TEXT, `score` INTEGER NOT NULL, " +
                "`clip_start_ms` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, " +
                "FOREIGN KEY(`book_id`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_auto_landmarks_book_id_audio_chapter` ON `auto_landmarks` (`book_id`, `audio_chapter`)")
        db.execSQL("ALTER TABLE `synced_chapters` ADD COLUMN `landmark_version` INTEGER")
    }
}

/**
 * Version 27 (Step 46): word timings from the speech model (two tables of their own) and which chapters' word pass is
 * complete. Additive only: no row of any other table changes.
 */
internal val MIGRATION_26_27 = object : Migration(26, 27) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `word_timings` (`book_id` TEXT NOT NULL, `audio_chapter` INTEGER NOT NULL, " +
                "`chapter` INTEGER NOT NULL, `sentence` INTEGER NOT NULL, `char` INTEGER NOT NULL, `start_ms` INTEGER NOT NULL, " +
                "`end_ms` INTEGER, PRIMARY KEY(`book_id`, `chapter`, `sentence`, `char`), " +
                "FOREIGN KEY(`book_id`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_word_timings_book_id_audio_chapter` ON `word_timings` (`book_id`, `audio_chapter`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `word_pieces` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `book_id` TEXT NOT NULL, " +
                "`audio_chapter` INTEGER NOT NULL, `start_ms` INTEGER NOT NULL, `end_ms` INTEGER NOT NULL, `words` INTEGER NOT NULL, " +
                "`failed` TEXT, `created_at` INTEGER NOT NULL, " +
                "FOREIGN KEY(`book_id`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_word_pieces_book_id_audio_chapter` ON `word_pieces` (`book_id`, `audio_chapter`)")
        db.execSQL("ALTER TABLE `synced_chapters` ADD COLUMN `word_version` INTEGER")
    }
}

/**
 * Version 28 (Step 47): sentence starts corrected from the word times keep the aligner's start beside them
 * (`sync_map.aligned_ms`), the start rules' version per chapter, and each word's confidence and voice onset. Additive:
 * new nullable columns only, no row changes.
 */
internal val MIGRATION_27_28 = object : Migration(27, 28) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `sync_map` ADD COLUMN `aligned_ms` INTEGER")
        db.execSQL("ALTER TABLE `synced_chapters` ADD COLUMN `start_version` INTEGER")
        db.execSQL("ALTER TABLE `word_timings` ADD COLUMN `confidence` REAL")
        db.execSQL("ALTER TABLE `word_timings` ADD COLUMN `onset_ms` INTEGER")
    }
}

/**
 * Version 29 (Step 48): comics. The books table gains a comic's page count (0 for every book so far), its place (the page
 * it's at), how its pages fit and which way it reads (used from Step 48b) and its fingerprint; a new table holds each
 * comic's pages in reading order. Additive: new columns with defaults and one new table, no row changes.
 */
internal val MIGRATION_28_29 = object : Migration(28, 29) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `books` ADD COLUMN `page_count` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `books` ADD COLUMN `comic_page` INTEGER")
        db.execSQL("ALTER TABLE `books` ADD COLUMN `comic_updated_at` INTEGER")
        db.execSQL("ALTER TABLE `books` ADD COLUMN `comic_fit` TEXT")
        db.execSQL("ALTER TABLE `books` ADD COLUMN `comic_direction` TEXT")
        db.execSQL("ALTER TABLE `books` ADD COLUMN `comic_sha256` TEXT")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `comic_pages` (`book_id` TEXT NOT NULL, `page_index` INTEGER NOT NULL, " +
                "`path` TEXT NOT NULL, `width` INTEGER NOT NULL, `height` INTEGER NOT NULL, " +
                "PRIMARY KEY(`book_id`, `page_index`), " +
                "FOREIGN KEY(`book_id`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
    }
}

internal val MIGRATION_29_30 = object : Migration(29, 30) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `books` ADD COLUMN `comic_cover_page` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `comic_pages` ADD COLUMN `label` TEXT")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `comic_bookmarks` (`book_id` TEXT NOT NULL, `page_index` INTEGER NOT NULL, " +
                "`created_at` INTEGER NOT NULL, PRIMARY KEY(`book_id`, `page_index`), " +
                "FOREIGN KEY(`book_id`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
    }
}

/**
 * Version 31 (Step 52): words read in a book's pictures. Three new tables (the lines found, the times of the lines the
 * narrator reads, and which chapters are done) and one books column with a default. Additive: no existing row changes,
 * sentence IDs and the sync map untouched.
 */
internal val MIGRATION_30_31 = object : Migration(30, 31) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `books` ADD COLUMN `pictures_read_version` INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `picture_lines` (`book_id` TEXT NOT NULL, `file_index` INTEGER NOT NULL, " +
                "`picture_index` INTEGER NOT NULL, `line_index` INTEGER NOT NULL, `picture_path` TEXT NOT NULL, `text` TEXT NOT NULL, " +
                "`x0` REAL NOT NULL, `y0` REAL NOT NULL, `x1` REAL NOT NULL, `y1` REAL NOT NULL, `conf` REAL NOT NULL, " +
                "`after_sentence` INTEGER, `tried` INTEGER NOT NULL, `ocr_version` INTEGER NOT NULL, " +
                "PRIMARY KEY(`book_id`, `file_index`, `picture_index`, `line_index`), " +
                "FOREIGN KEY(`book_id`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `picture_line_timings` (`book_id` TEXT NOT NULL, `file_index` INTEGER NOT NULL, " +
                "`picture_index` INTEGER NOT NULL, `line_index` INTEGER NOT NULL, `audio_chapter` INTEGER NOT NULL, " +
                "`start_ms` INTEGER NOT NULL, `end_ms` INTEGER, `rule_version` INTEGER NOT NULL, `words` TEXT NOT NULL, " +
                "PRIMARY KEY(`book_id`, `file_index`, `picture_index`, `line_index`), " +
                "FOREIGN KEY(`book_id`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `picture_chapters` (`book_id` TEXT NOT NULL, `audio_chapter` INTEGER NOT NULL, " +
                "`ocr_version` INTEGER NOT NULL, `rule_version` INTEGER NOT NULL, `pictures` INTEGER NOT NULL, " +
                "`lines_found` INTEGER NOT NULL, `lines_placed` INTEGER NOT NULL, `ocr_ms` INTEGER NOT NULL, " +
                "`slowest_picture_ms` INTEGER NOT NULL, `done_at` INTEGER NOT NULL, PRIMARY KEY(`book_id`, `audio_chapter`), " +
                "FOREIGN KEY(`book_id`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
    }
}

/**
 * Version 32 (Step 52c, docs/plan-step-52c.md): the sentence starts the picture pass moved next to read pictures
 * (`picture_starts`). Additive only: every existing row stays as it was.
 */
internal val MIGRATION_31_32 = object : Migration(31, 32) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `picture_starts` (`book_id` TEXT NOT NULL, `chapter` INTEGER NOT NULL, " +
                "`sentence` INTEGER NOT NULL, `audio_chapter` INTEGER NOT NULL, `from_ms` INTEGER NOT NULL, `to_ms` INTEGER NOT NULL, " +
                "`rule_version` INTEGER NOT NULL, PRIMARY KEY(`book_id`, `chapter`, `sentence`), " +
                "FOREIGN KEY(`book_id`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
    }
}

/**
 * Version 33 (W10, docs/plan-sync-reports.md): sync problem reports, the detailed sync log and the per-book logging
 * switch. Additive only: every existing row stays as it was.
 */
internal val MIGRATION_32_33 = object : Migration(32, 33) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sync_reports` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `book_id` TEXT NOT NULL, " +
                "`book_title` TEXT NOT NULL, `section` INTEGER NOT NULL, `audio_chapter` INTEGER, `audio_ms` INTEGER, " +
                "`sentence_chapter` INTEGER, `sentence` INTEGER, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                "`choice` TEXT NOT NULL, `note` TEXT NOT NULL, `tried` TEXT NOT NULL, `repaired_from` INTEGER, `repaired_to` INTEGER, " +
                "`starts_moved` INTEGER, `outcome` TEXT, `status` TEXT NOT NULL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_reports_book_id` ON `sync_reports` (`book_id`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sync_log` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `book_id` TEXT NOT NULL, " +
                "`at_ms` INTEGER NOT NULL, `kind` TEXT NOT NULL, `data` TEXT NOT NULL, `bytes` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_log_book_id_id` ON `sync_log` (`book_id`, `id`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sync_logging` (`book_id` TEXT NOT NULL, `started_at` INTEGER NOT NULL, " +
                "`until_ms` INTEGER NOT NULL, `report_id` INTEGER, PRIMARY KEY(`book_id`), " +
                "FOREIGN KEY(`book_id`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
    }
}

internal val ALL_MIGRATIONS = arrayOf(
    MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
    MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16,
    MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21, MIGRATION_21_22,
    MIGRATION_22_23, MIGRATION_23_24, MIGRATION_24_25, MIGRATION_25_26, MIGRATION_26_27, MIGRATION_27_28,
    MIGRATION_28_29, MIGRATION_29_30, MIGRATION_30_31, MIGRATION_31_32, MIGRATION_32_33,
)
