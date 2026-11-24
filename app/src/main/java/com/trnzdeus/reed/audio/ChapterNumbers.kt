package com.trnzdeus.reed.audio

/**
 * Step 48: which parts of a book are real chapters, and their numbers, the same on every screen (pure, tested on the Mac).
 * The title page, contents, copyright, dedication, "Also by", a licence, credits, a preface, a prologue… get no number:
 * they're shown by their name. Real chapters are numbered by the number in their name ("Chapter 18", "Stave Three", "18"),
 * else by their place among the real chapters only (Jekyll's "Story of the Door" is chapter 1, not 3).
 * Nothing here changes what a chapter is (sentence IDs, sections, sync): only how it's labelled.
 */
object ChapterNumbers {

    /** One part of the book: its names (contents entry, own heading, audio title), whether it has any text or audio. */
    data class Part(val names: List<String>, val hasContent: Boolean = true, val words: Int? = null)

    /** Each part's chapter number; null = not a chapter (show its name). */
    fun of(parts: List<Part>): List<Int?> {
        val real = isChapter(parts)
        var count = 0
        return parts.mapIndexed { i, p ->
            if (!real[i]) null else {
                count++
                p.names.firstNotNullOfOrNull { numberIn(it) } ?: count
            }
        }
    }

    /** How many of [parts] are real chapters ("CHAPTER 3 OF 10"). */
    fun count(parts: List<Part>): Int = isChapter(parts).count { it }

    /** Whether each part is a real chapter (see the class). */
    fun isChapter(parts: List<Part>): List<Boolean> {
        val named = parts.map { p -> p.names.any { NUMBERED.containsMatchIn(it.trim()) } }
        val notChapter = parts.mapIndexed { i, p ->
            !p.hasContent || (!named[i] && p.names.any { NOT_A_CHAPTER.containsMatchIn(it) })
        }
        // By place: in a book whose chapters are numbered in their names, what comes before the first or after the last
        // is front or back matter (Pride and Prejudice's untitled preface, The Call of the Wild's title page)
        val numbered = parts.indices.filter { named[it] && !notChapter[it] }
        val first = numbered.firstOrNull()?.takeIf { numbered.size >= MIN_NUMBERED }
        val last = numbered.lastOrNull()
        // Short pieces at either end (Jekyll's title page, 13 words; Carol's "In Prose") aren't chapters either
        val long = parts.indices.filter { !notChapter[it] && (parts[it].words ?: SHORT) >= SHORT }
        val firstLong = long.firstOrNull()
        val lastLong = long.lastOrNull()
        return parts.indices.map { i ->
            val p = parts[i]
            val byPlace = first != null && (i < first || i > last!!)
            val short = p.words != null && p.words < SHORT && (firstLong == null || i < firstLong || i > lastLong!!)
            !notChapter[i] && !byPlace && !short
        }
    }

    /** The parts of the audio's chapter list (their EPUB and audio names; empty ones have no audio). */
    fun parts(chapters: List<com.trnzdeus.reed.data.BookChapter>): List<Part> =
        chapters.map { c -> Part(listOfNotNull(c.epubTitle, c.audioTitle).filter(String::isNotBlank), c.endMs > c.startMs) }

    /** "Chapter 14", "14", "Chapter XIV", "Stave Three" → 14 / 14 / 14 / 3; null if the name has no number. */
    fun numberIn(name: String): Int? {
        DIGITS.find(name)?.value?.toIntOrNull()?.let { return it }
        val words = name.split(Regex("[\\s.:,]+")).filter(String::isNotBlank)
        for ((i, w) in words.withIndex()) {
            val after = words.getOrNull(i + 1) ?: continue
            if (w.lowercase() !in LABELS) continue
            roman(after)?.let { return it }
            SPELLED.indexOf(after.lowercase()).takeIf { it >= 0 }?.let { return it + 1 }
        }
        return null
    }

    private fun roman(word: String): Int? {
        if (word.isEmpty() || word.any { it.uppercaseChar() !in ROMAN }) return null
        var total = 0
        var previous = 0
        for (c in word.uppercase().reversed()) {
            val v = ROMAN.getValue(c)
            if (v < previous) total -= v else { total += v; previous = v }
        }
        return total.takeIf { it > 0 }
    }

    private const val SHORT = 200
    private const val MIN_NUMBERED = 3
    private val DIGITS = Regex("\\d+")
    private val LABELS = setOf("chapter", "stave", "book", "part", "letter", "section")
    private val SPELLED = listOf(
        "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "thirteen",
        "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen", "twenty",
    )
    private val ROMAN = mapOf('I' to 1, 'V' to 5, 'X' to 10, 'L' to 50, 'C' to 100, 'D' to 500, 'M' to 1000)

    /** A name that says it's a chapter: "Chapter 3", "Stave One", "Book II", or a bare number ("12", "12. The Storm"). */
    private val NUMBERED = Regex("""(?i)^(chapter|stave|book|part|letter|section)\s+\S|^\d+\b(?![,/])""")

    /**
     * Names of parts that aren't chapters (shown by name, not counted): the WHOLE name ("Contents", "Table of Contents",
     * "Prologue."), or how it starts ("Also by Brandon Sanderson", "Copyright Notice"), so a chapter called "The Map" or
     * "Notes from the Underground" keeps its number.
     */
    private val NOT_A_CHAPTER = Regex(
        """(?i)^\s*(title page|half[- ]title|cover|(table of\s+)?contents|copyright|dedication|acknowledg(e)?ments?|""" +
            """epigraph|colophon|credits|opening credits|end credits|closing credits|preface|foreword|introduction|prologue|""" +
            """epilogue|interlude|afterword|postscript|notes|endnotes|footnotes|appendix|glossary|bibliography|index|""" +
            """illustrations|list of illustrations|maps?|licen[cs]e|translator'?s note|editor'?s note|author'?s note)""" +
            """\s*[.:]?\s*$|^\s*(prologue|epilogue|interlude)\b|^\s*(also by|other books by|books by|about the (author|publisher|narrator)|copyright|praise for|""" +
            """acknowledg)|project gutenberg""",
    )
}
