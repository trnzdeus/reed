package com.trnzdeus.reed.data

/**
 * Made-up books (all titles and authors invented) for screen PREVIEWS in Android Studio only.
 * They are no longer put into the database: real import works now.
 */
object SampleBooks {
    val books: List<Book> = listOf(
        Book(id = "fake-1", title = "The Lantern Keeper's Daughter", author = "Mara Ellison", progress = 0.42f),
        Book(id = "fake-2", title = "Salt and Starlight", author = "Theo Brandt", progress = 0f),
        Book(id = "fake-3", title = "A Quiet Map of Rivers", author = "Ines Okafor", progress = 1f),
        Book(id = "fake-4", title = "The Clockmaker's Rain", author = "Jonah Pryce", progress = 0.73f),
        Book(id = "fake-5", title = "Northwind Letters", author = "Ada Lindqvist", progress = 0.15f),
        Book(id = "fake-6", title = "Under the Paper Moon", author = "Ravi Menon", progress = 0.88f),
    ).map { it.copy(started = it.progress > 0f) } // one book stays "New"
}
