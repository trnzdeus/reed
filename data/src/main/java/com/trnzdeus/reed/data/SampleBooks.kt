package com.trnzdeus.reed.data

import com.trnzdeus.reed.data.db.BookEntity

/**
 * The 6 made-up sample books (all titles and authors are invented).
 * Used to seed the database on first run, and by FakeLibraryRepository for screen previews.
 *
 * The file paths are placeholders: these books have no real EPUB or audio files.
 */
object SampleBooks {

    /** A fixed "imported on" date for the newest sample book: 1 Nov 2026, 12:00 UTC. */
    private const val NEWEST_ADDED_AT = 1_793_534_400_000L
    private const val ONE_DAY_MS = 24L * 60 * 60 * 1000

    private data class Sample(val id: String, val title: String, val author: String, val progress: Float, val slug: String)

    // Order matters: the first one is the newest, so "newest first" shows them in this order.
    private val samples = listOf(
        Sample("fake-1", "The Lantern Keeper's Daughter", "Mara Ellison", 0.42f, "lantern-keepers-daughter"),
        Sample("fake-2", "Salt and Starlight", "Theo Brandt", 0f, "salt-and-starlight"),
        Sample("fake-3", "A Quiet Map of Rivers", "Ines Okafor", 1f, "quiet-map-of-rivers"),
        Sample("fake-4", "The Clockmaker's Rain", "Jonah Pryce", 0.73f, "clockmakers-rain"),
        Sample("fake-5", "Northwind Letters", "Ada Lindqvist", 0.15f, "northwind-letters"),
        Sample("fake-6", "Under the Paper Moon", "Ravi Menon", 0.88f, "under-the-paper-moon"),
    )

    /** Database rows for the seed. */
    val entities: List<BookEntity> = samples.mapIndexed { index, s ->
        BookEntity(
            id = s.id,
            title = s.title,
            author = s.author,
            coverPath = null,
            epubPath = "samples/${s.slug}.epub",
            audioPaths = listOf("samples/${s.slug}.mp3"),
            progress = s.progress,
            addedAt = NEWEST_ADDED_AT - index * ONE_DAY_MS,
        )
    }

    /** Screen-ready versions of the same books. */
    val books: List<Book> = entities.map { it.toBook() }
}
