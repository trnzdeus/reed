package com.trnzdeus.reed.data

/**
 * One book in the library. Plain information only: no colours, sizes or layout
 * (those belong to the screen).
 *
 * @param progress how far through the book the shared bookmark is, from 0f (not started) to 1f (finished).
 */
data class Book(
    val id: String,
    val title: String,
    val author: String,
    val progress: Float,
) {
    init {
        require(progress in 0f..1f) { "progress must be between 0 and 1, was $progress" }
    }
}
