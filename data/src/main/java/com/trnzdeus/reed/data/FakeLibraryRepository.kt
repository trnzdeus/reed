package com.trnzdeus.reed.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Made-up books for building and testing screens before the real database exists.
 * All titles and authors are invented.
 */
class FakeLibraryRepository : LibraryRepository {

    private val library = MutableStateFlow(sampleBooks)

    override fun books(): Flow<List<Book>> = library.asStateFlow()

    companion object {
        val sampleBooks: List<Book> = listOf(
            Book(id = "fake-1", title = "The Lantern Keeper's Daughter", author = "Mara Ellison", progress = 0.42f),
            Book(id = "fake-2", title = "Salt and Starlight", author = "Theo Brandt", progress = 0f),
            Book(id = "fake-3", title = "A Quiet Map of Rivers", author = "Ines Okafor", progress = 1f),
            Book(id = "fake-4", title = "The Clockmaker's Rain", author = "Jonah Pryce", progress = 0.73f),
            Book(id = "fake-5", title = "Northwind Letters", author = "Ada Lindqvist", progress = 0.15f),
            Book(id = "fake-6", title = "Under the Paper Moon", author = "Ravi Menon", progress = 0.88f),
        )
    }
}
