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
        if (isMachineName(raw)) return "Chapter ${numberIn(raw) ?: number}"
        return AudioTagRules.chapterName(raw)
    }

    /**
     * W9a: a title tag that is a machine's file name, not a title ("just_so_stories_05_kipling_reynard_64kb", as some
     * LibriVox tracks carry): words joined by "_", no spaces, no capital letters. "03_The_Toil" has capitals: it's a
     * title ("The Toil").
     */
    fun isMachineName(raw: String): Boolean {
        val name = withoutExtension(raw)
        return ' ' !in name && '_' in name && name.none(Char::isUpperCase) && name.any(Char::isLetter)
    }

    /** The first number standing alone in a machine name: "just_so_stories_05_kipling_reynard_64kb" → 5 (never 64). */
    private fun numberIn(raw: String): Int? =
        withoutExtension(raw).split('_', '-').firstOrNull { it.isNotEmpty() && it.all(Char::isDigit) }?.toIntOrNull()?.takeIf { it > 0 }

    private fun withoutExtension(raw: String) =
        if (raw.substringAfterLast('.', "").lowercase() in AUDIO) raw.substringBeforeLast('.') else raw

    private val AUDIO = setOf("mp3", "m4a", "m4b")
    private val OWN_COPY = Regex("audio-\\d{3}(\\.(mp3|m4a|m4b))?", RegexOption.IGNORE_CASE)
}
