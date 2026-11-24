package com.trnzdeus.reed.data

import com.trnzdeus.reed.data.db.ComicBookmarkDao
import com.trnzdeus.reed.data.db.ComicBookmarkEntity
import kotlinx.coroutines.flow.Flow

/** A comic's page bookmarks (Step 48b): one per page, saved at once; the Bookmarks tab and the ribbon follow [pages]. */
class ComicBookmarkStore internal constructor(private val dao: ComicBookmarkDao, private val now: () -> Long = System::currentTimeMillis) {

    /** The bookmarked pages (0 = the first), in page order. */
    fun pages(bookId: String): Flow<List<Int>> = dao.pages(bookId)

    suspend fun add(bookId: String, page: Int) = dao.insert(ComicBookmarkEntity(bookId, page, now()))

    suspend fun remove(bookId: String, page: Int) = dao.delete(bookId, page)
}
