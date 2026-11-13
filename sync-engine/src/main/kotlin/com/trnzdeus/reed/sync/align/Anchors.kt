package com.trnzdeus.reed.sync.align

/**
 * Keeping fixed points in order (Step 38). A fixed point says "sentence [position] was being said at [atMs]"; two of them
 * contradict each other when their sentences and their moments are in opposite orders (or they're for the same sentence).
 */
object Anchors {
    /** One fixed point: [position] orders sentences through the book, [createdAt] says which is newer. */
    data class Point<T>(val item: T, val position: Long, val atMs: Long, val createdAt: Long)

    /**
     * The points that can all be true together: the newest wins, and any older one that contradicts a newer one kept is
     * dropped (Terry's rule for his own corrections). Returns (kept, dropped).
     */
    fun <T> consistent(points: List<Point<T>>): Pair<List<Point<T>>, List<Point<T>>> {
        val kept = ArrayList<Point<T>>()
        val dropped = ArrayList<Point<T>>()
        for (p in points.sortedByDescending { it.createdAt }) {
            val fits = kept.all { k ->
                (p.position < k.position && p.atMs < k.atMs) || (p.position > k.position && p.atMs > k.atMs)
            }
            if (fits) kept += p else dropped += p
        }
        return kept.sortedBy { it.position } to dropped
    }
}
