package com.trnzdeus.reed.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * A page bookmark in a comic (Step 48b, version 30): the page (0 = the first) and when it was added. One per page. Its
 * note in the Bookmarks tab is the page's own [ComicPageEntity.label]. Removing the comic removes its bookmarks.
 */
@Entity(
    tableName = "comic_bookmarks",
    primaryKeys = ["book_id", "page_index"],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE)],
)
data class ComicBookmarkEntity(
    @ColumnInfo(name = "book_id") val bookId: String,
    @ColumnInfo(name = "page_index") val pageIndex: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Dao
interface ComicBookmarkDao {

    /** A comic's bookmarked pages, in page order. */
    @Query("SELECT page_index FROM comic_bookmarks WHERE book_id = :bookId ORDER BY page_index")
    fun pages(bookId: String): Flow<List<Int>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(bookmark: ComicBookmarkEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(bookmarks: List<ComicBookmarkEntity>)

    @Query("DELETE FROM comic_bookmarks WHERE book_id = :bookId AND page_index = :page")
    suspend fun delete(bookId: String, page: Int)

    @Query("SELECT COUNT(*) FROM comic_bookmarks WHERE book_id = :bookId")
    suspend fun count(bookId: String): Int
}
