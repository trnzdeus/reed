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
    val author: String,
    /** Cover image inside the app's storage, or null if the book has none (then a cover is generated). */
    @ColumnInfo(name = "cover_path") val coverPath: String?,
    /** The EPUB file inside the app's storage. */
    @ColumnInfo(name = "epub_path") val epubPath: String,
    /** One or more audio files, in playing order (one file, or one per chapter). */
    @ColumnInfo(name = "audio_paths") val audioPaths: List<String>,
    /** How far through the book the shared bookmark is: 0 = not started, 1 = finished. */
    val progress: Float,
    /** When the book was imported, in milliseconds since 1 Jan 1970 (the usual computer clock format). */
    @ColumnInfo(name = "added_at") val addedAt: Long,
)
