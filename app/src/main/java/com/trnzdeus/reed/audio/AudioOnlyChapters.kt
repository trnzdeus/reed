package com.trnzdeus.reed.audio

import com.trnzdeus.reed.data.importing.AudioTagRules
import com.trnzdeus.reed.sync.chapters.AudioChapter

/**
 * The chapters of an audiobook with no text (Step 42b): what the chapter finder found (markers, or one per file), else one
 * chapter for the whole file. Names tidied: "1 - Into the Primitive" → "Into the Primitive". A file with no title tag is
 * named after the file as it was picked (Step 43: "03_The_Toil.mp3" → "The Toil"); books imported before Step 43 only
 * have Reed's own copy name ("audio-003.mp3"), so it's "Chapter 3".
 */
object AudioOnlyChapters {

    /**
     * @param found the finder's chapters, or null (one file without markers)
     * @param totalMs the whole audio's length
     * @param bookTitle the name of the one chapter when the whole file is one
     * @param pickedNames the files' names as picked, when [found] is one chapter per file (else empty)
     */
    fun of(found: List<AudioChapter>?, totalMs: Long, bookTitle: String, pickedNames: List<String> = emptyList()): List<AudioChapter> {
        if (found.isNullOrEmpty()) return if (totalMs > 0) listOf(AudioChapter(bookTitle, 0, totalMs)) else emptyList()
        val names = pickedNames.takeIf { it.size == found.size }
        return found.mapIndexed { i, c -> c.copy(title = nameOf(c.title, i + 1, names?.get(i))) }
    }

    /**
     * A tidy chapter name. With no title tag (empty, or only Reed's own copy name), the [picked] file name tidied
     * ("03_The_Toil.mp3" → "The Toil"), else "Chapter <number>".
     */
    fun nameOf(title: String?, number: Int, picked: String? = null): String {
        val raw = title?.trim().orEmpty()
        if (raw.isEmpty() || OWN_COPY.matches(raw)) {
            return picked?.trim()?.takeIf { it.isNotEmpty() }?.let(AudioTagRules::chapterName) ?: "Chapter $number"
        }
        return AudioTagRules.chapterName(raw)
    }

    private val OWN_COPY = Regex("audio-\\d{3}(\\.(mp3|m4a|m4b))?", RegexOption.IGNORE_CASE)
}
