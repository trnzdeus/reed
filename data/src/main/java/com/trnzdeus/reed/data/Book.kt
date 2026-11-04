package com.trnzdeus.reed.data

/**
 * One book in the library. Plain information only: no colours, sizes or layout
 * (those belong to the screen).
 *
 * @param author author(s) as one line; empty if unknown (the screen shows "Unknown author").
 * @param progress how far through the book the shared bookmark is, from 0f (not started) to 1f (finished).
 * @param coverImagePath full path of the book's cover picture on the phone, or null to use a generated cover.
 * @param started true once the book has been opened (it has a bookmark). Not started = "New".
 */
data class Book(
    val id: String,
    val title: String,
    val author: String,
    val progress: Float,
    val coverImagePath: String? = null,
    val started: Boolean = false,
) {
    init {
        require(progress in 0f..1f) { "progress must be between 0 and 1, was $progress" }
    }
}
