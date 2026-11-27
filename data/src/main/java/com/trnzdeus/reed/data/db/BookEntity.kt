package com.trnzdeus.reed.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One row in the "books" table. Each property below is a column.
 *
 * This is the database's version of a book: it includes file paths and dates the screens don't need.
 * Screens use the smaller [com.trnzdeus.reed.data.Book] instead.
 */
@Entity(tableName = "books")
data class BookEntity(
    /** Unique id for the book; never changes, even if the title is edited. */
    @PrimaryKey val id: String,
    val title: String,
    /** Author(s) as one line, e.g. "Brandon Sanderson" or "First Author, Second Author". Empty if unknown. */
    val author: String,
    /** Cover image inside the app's storage, or null if the book has none (then a cover is generated). */
    @ColumnInfo(name = "cover_path") val coverPath: String?,
    /** The EPUB file inside the app's storage; null = an audiobook-only book (Step 42, version 23: may be missing). */
    @ColumnInfo(name = "epub_path") val epubPath: String?,
    /** The audio files, in playing order (one file, or one per chapter); empty = an ebook-only book (Step 42). */
    @ColumnInfo(name = "audio_paths") val audioPaths: List<String>,
    /** How far through the book the shared bookmark is: 0 = not started, 1 = finished. */
    val progress: Float,
    /** When the book was imported, in milliseconds since 1 Jan 1970 (the usual computer clock format). */
    @ColumnInfo(name = "added_at") val addedAt: Long,
    /** The book's own ID from inside the EPUB (UUID, ISBN…), used to spot duplicates. Added in version 2. */
    @ColumnInfo(name = "epub_identifier") val epubIdentifier: String? = null,
    /** A fingerprint (SHA-256) of the EPUB file, used to spot the exact same file imported twice. Added in version 2. */
    @ColumnInfo(name = "epub_sha256") val epubSha256: String? = null,
    /**
     * The ONE shared bookmark (CLAUDE.md): the sentence you're at, as chapter + sentence number.
     * Both null = not started yet. Added in version 3.
     */
    @ColumnInfo(name = "bookmark_chapter") val bookmarkChapter: Int? = null,
    @ColumnInfo(name = "bookmark_sentence") val bookmarkSentence: Int? = null,
    /** When the bookmark last moved (ms since 1970). Later, reading and listening both move it: the newest wins. */
    @ColumnInfo(name = "bookmark_updated_at") val bookmarkUpdatedAt: Long? = null,
    /**
     * Where listening stopped: which audio file (0 = the first) and how far into it, in ms of AUDIO time.
     * Kept apart from the reading bookmark until sync links them. Null = never listened. Added in version 5.
     */
    @ColumnInfo(name = "audio_file_index") val audioFileIndex: Int? = null,
    @ColumnInfo(name = "audio_position_ms") val audioPositionMs: Long? = null,
    @ColumnInfo(name = "audio_updated_at") val audioUpdatedAt: Long? = null,
    /** Listening speed for this book (1.0 = normal). Remembered per book. Added in version 7. */
    @ColumnInfo(name = "playback_speed", defaultValue = "1.0") val playbackSpeed: Float = 1f,
    /**
     * Which version of the chapter finder produced this book's rows in audio_chapters (0 = not looked for yet).
     * A newer finder looks again. Added in version 8.
     */
    @ColumnInfo(name = "chapters_version", defaultValue = "0") val chaptersVersion: Int = 0,
    /** How this book's chapters are prepared: "AUTOMATIC" or "PICK" (Step 31). Added in version 12. */
    @ColumnInfo(name = "prepare_mode", defaultValue = "AUTOMATIC") val prepareMode: String = "AUTOMATIC",
    /**
     * The audio files' names as picked (e.g. "03_The_Toil.mp3"), in the same order as [audioPaths]; Reed's own copies are
     * "audio-003.mp3". Empty = not known (books imported before Step 43, version 25).
     */
    @ColumnInfo(name = "audio_names", defaultValue = "") val audioNames: List<String> = emptyList(),
    /** A comic's number of pages (Step 48, version 29); 0 = not a comic. The pages are in [ComicPageEntity]. */
    @ColumnInfo(name = "page_count", defaultValue = "0") val pageCount: Int = 0,
    /** A comic's place: the page it's at (0 = the first); null = never opened (version 29). */
    @ColumnInfo(name = "comic_page") val comicPage: Int? = null,
    @ColumnInfo(name = "comic_updated_at") val comicUpdatedAt: Long? = null,
    /** How a comic's pages fit the screen: "SCREEN" / "WIDTH" / "HEIGHT"; null = Screen (version 29, used from Step 48b). */
    @ColumnInfo(name = "comic_fit") val comicFit: String? = null,
    /** A comic's reading direction: "LTR" / "RTL"; null = left to right (version 29, used from Step 48b). */
    @ColumnInfo(name = "comic_direction") val comicDirection: String? = null,
    /**
     * A fingerprint of a comic, to spot the same one imported twice (version 29): the CBZ file's SHA-256, or for a set of
     * pictures the SHA-256 of their own fingerprints in page order.
     */
    @ColumnInfo(name = "comic_sha256") val comicSha256: String? = null,
    /** Which page a comic's cover is (0 = the first; ComicInfo.xml's FrontCover; Step 48b, version 30). */
    @ColumnInfo(name = "comic_cover_page", defaultValue = "0") val comicCoverPage: Int = 0,
    /** Which OCR version has read this book's pictures (Step 52, version 31); 0 = not yet. */
    @ColumnInfo(name = "pictures_read_version", defaultValue = "0") val picturesReadVersion: Int = 0,
)
