package com.trnzdeus.reed.audio

import com.trnzdeus.reed.data.importing.AudioTagRules
import com.trnzdeus.reed.sync.chapters.AudioChapter

/**
 * The chapters of an audiobook with no text (Step 42b): what the chapter finder found (markers, or one per file), else one
 * chapter for the whole file. Names tidied: "1 - Into the Primitive" → "Into the Primitive". A file with no title tag
 * would only have Reed's own copy name ("audio-003.mp3": the picked file's name isn't kept), so it's "Chapter 3".
 */
object AudioOnlyChapters {

    /**
     * @param found the finder's chapters, or null (one file without markers)
     * @param totalMs the whole audio's length
     * @param bookTitle the name of the one chapter when the whole file is one
     */
    fun of(found: List<AudioChapter>?, totalMs: Long, bookTitle: String): List<AudioChapter> {
        if (found.isNullOrEmpty()) return if (totalMs > 0) listOf(AudioChapter(bookTitle, 0, totalMs)) else emptyList()
        return found.mapIndexed { i, c -> c.copy(title = nameOf(c.title, i + 1)) }
    }

    /** A tidy chapter name; Reed's own copy names and empty titles become "Chapter <number>". */
    fun nameOf(title: String?, number: Int): String {
        val raw = title?.trim().orEmpty()
        if (raw.isEmpty() || OWN_COPY.matches(raw)) return "Chapter $number"
        return AudioTagRules.chapterName(raw)
    }

    private val OWN_COPY = Regex("audio-\\d{3}(\\.(mp3|m4a|m4b))?", RegexOption.IGNORE_CASE)
}
