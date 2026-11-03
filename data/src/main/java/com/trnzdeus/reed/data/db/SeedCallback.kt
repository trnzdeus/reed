package com.trnzdeus.reed.data.db

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.trnzdeus.reed.data.SampleBooks

/**
 * Puts the sample books into the database the very first time it is created.
 *
 * onCreate runs exactly once: when the database file doesn't exist yet (first launch, or after
 * "Clear storage"). It runs inside the creation step, so the books are already there for the
 * first query and the Library never flashes "No books yet".
 */
internal class SeedCallback(
    private val seed: List<BookEntity> = SampleBooks.entities,
) : RoomDatabase.Callback() {

    override fun onCreate(db: SupportSQLiteDatabase) {
        super.onCreate(db)
        val converters = Converters()
        seed.forEach { book ->
            val row = ContentValues().apply {
                put("id", book.id)
                put("title", book.title)
                put("author", book.author)
                put("cover_path", book.coverPath)
                put("epub_path", book.epubPath)
                put("audio_paths", converters.pathsToText(book.audioPaths))
                put("progress", book.progress)
                put("added_at", book.addedAt)
            }
            db.insert("books", SQLiteDatabase.CONFLICT_REPLACE, row)
        }
    }
}
