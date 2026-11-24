package com.trnzdeus.reed.data

/**
 * The parts a book can be made of (Step 42). A book's [BookKind] is the set of parts it has.
 *
 * Built to grow: a later kind (e.g. a comic, planned for the comics stage) is a new part here plus a new [BookKind] entry;
 * the badge, the Shelf's kind filter and the "Add a book" panel all work from these lists, so they pick it up with only
 * its icon and words added (see app/library/BookKinds.kt).
 */
enum class BookPart {
    TEXT,
    AUDIO,

    /** A comic's pages (Step 48): always on its own, never with text or audio. */
    PAGES,
}

/**
 * What a book is made of (Step 42, design.md "More kinds of books"): an ebook only, an audiobook only, or both (the normal
 * case). Never saved as a setting: it always follows from which files the book has, so adding the missing half later
 * changes it by itself. Entries are in the order the Shelf's kind filter shows them.
 */
enum class BookKind(val parts: Set<BookPart>) {
    EBOOK(setOf(BookPart.TEXT)),
    AUDIOBOOK(setOf(BookPart.AUDIO)),
    BOTH(setOf(BookPart.TEXT, BookPart.AUDIO)),

    /** A comic (Step 48, design.md "Comics"): a book made of pages, read in the page reader. */
    COMIC(setOf(BookPart.PAGES));

    val hasEbook: Boolean get() = BookPart.TEXT in parts
    val hasAudio: Boolean get() = BookPart.AUDIO in parts
    val isComic: Boolean get() = BookPart.PAGES in parts

    companion object {
        /** The kind made of exactly these parts; null if none is (nothing picked, or a mix no kind has yet). */
        fun of(parts: Set<BookPart>): BookKind? = entries.firstOrNull { it.parts == parts }

        /** The kind of a book with these files; null if it has neither (never saved like that). */
        fun of(hasEbook: Boolean, hasAudio: Boolean, hasPages: Boolean = false): BookKind? = of(
            buildSet {
                if (hasEbook) add(BookPart.TEXT)
                if (hasAudio) add(BookPart.AUDIO)
                if (hasPages) add(BookPart.PAGES)
            },
        )
    }
}
