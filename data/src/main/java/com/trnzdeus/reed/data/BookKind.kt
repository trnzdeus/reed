package com.trnzdeus.reed.data

/**
 * What a book is made of (Step 42, design.md "More kinds of books"): an ebook only, an audiobook only, or both (the normal
 * case). Never saved as a setting: it always follows from which files the book has, so adding the missing half later
 * changes it by itself.
 */
enum class BookKind {
    EBOOK, AUDIOBOOK, BOTH;

    val hasEbook: Boolean get() = this != AUDIOBOOK
    val hasAudio: Boolean get() = this != EBOOK

    companion object {
        /** The kind of a book with these files; null if it has neither (never saved like that). */
        fun of(hasEbook: Boolean, hasAudio: Boolean): BookKind? = when {
            hasEbook && hasAudio -> BOTH
            hasEbook -> EBOOK
            hasAudio -> AUDIOBOOK
            else -> null
        }
    }
}
