package com.trnzdeus.reed.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Insert
import androidx.room.Query

/**
 * One page of a comic (Step 48, version 29), in reading order. The picture is Reed's own copy inside the book's folder
 * ("books/<id>/pages/0001.jpg"); its width and height were read from the picture's header at import, so the page reader
 * can lay a page out (and the cover can fly to it) before the picture is decoded. Removing the book removes its pages.
 */
@Entity(
    tableName = "comic_pages",
    primaryKeys = ["book_id", "page_index"],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE)],
)
data class ComicPageEntity(
    @ColumnInfo(name = "book_id") val bookId: String,
    /** 0 = the first page. */
    @ColumnInfo(name = "page_index") val pageIndex: Int,
    /** The picture inside the app's storage, relative to filesDir (like books.cover_path). */
    val path: String,
    val width: Int,
    val height: Int,
    /** The page's name from the comic's ComicInfo.xml "Bookmark" (Step 48b, version 30): the note in the Bookmarks tab. */
    val label: String? = null,
)

@Dao
interface ComicPageDao {

    /** A comic's pages in reading order. */
    @Query("SELECT * FROM comic_pages WHERE book_id = :bookId ORDER BY page_index")
    suspend fun pages(bookId: String): List<ComicPageEntity>

    @Insert
    suspend fun insertAll(pages: List<ComicPageEntity>)

    @Query("SELECT COUNT(*) FROM comic_pages WHERE book_id = :bookId")
    suspend fun count(bookId: String): Int
}
