package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.SyncedChapter
import com.trnzdeus.reed.data.TextRange
import com.trnzdeus.reed.epub.Block
import com.trnzdeus.reed.epub.Chapter
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.epub.TocEntry
import com.trnzdeus.reed.sync.align.PauseRhythmAligner
import com.trnzdeus.reed.sync.align.Clauses
import com.trnzdeus.reed.sync.align.SentenceToAlign
import com.trnzdeus.reed.sync.align.SpokenLength
import com.trnzdeus.reed.sync.align.Syllables
import com.trnzdeus.reed.sync.chapters.SectionCheck

/** One sentence of the book with its text (for the aligner and the developer screen's list). */
data class BookSentence(val id: SentenceId, val text: String, val endsParagraph: Boolean, val isHeading: Boolean = false)

/** Which text belongs to an audio chapter, and when a chapter needs syncing. Pure, so it's tested on the Mac. */
object ChapterText {

    /**
     * Pages the contents list leaves out but that have a name of their own (a Dedication page): they count as sections
     * of their own (the chapter loader matches them, and they're never part of another chapter's text).
     */
    fun unlistedNamedPages(chapters: List<Chapter>, toc: List<TocEntry>): List<Chapter> {
        val listed = toc.map { it.chapterIndex }.toSet()
        return chapters.filter { it.index !in listed && it.label != null && it.sentenceCount > 0 }
    }

    /**
     * The sentences of [range] in reading order (Step 41e: a chapter's text can start and end inside a file). The last
     * sentence of each paragraph or heading "ends a paragraph" (narrators pause longer there, and after a heading).
     */
    fun sentences(chapters: List<Chapter>, range: TextRange): List<BookSentence> = buildList {
        val pages = range.pages
        for (chapter in chapters) {
            if (chapter.index !in pages) continue
            for (block in chapter.blocks) {
                val (text, sentences) = when (block) {
                    is Block.Heading -> block.text to block.sentences
                    is Block.Paragraph -> block.text to block.sentences
                    else -> continue
                }
                sentences.forEachIndexed { i, s ->
                    if (s.id in range) add(BookSentence(s.id, text.substring(s.start, s.end).trim(), endsParagraph = i == sentences.lastIndex, isHeading = block is Block.Heading))
                }
            }
        }
    }

    /**
     * The sentences as the aligner gets them. A heading that's only a number ("12") is read aloud as "Chapter 12", so it's
     * counted that way (otherwise it looks like a tiny sentence and the aligner places it wrongly). [length]: how long
     * each sentence takes to say (Step 40: from its phonemes, see [WordLengths]); null = syllables.
     */
    fun forAligner(sentences: List<BookSentence>, length: SpokenLength? = null): List<SentenceToAlign<SentenceId>> =
        sentences.map { s ->
            val spoken = spoken(s)
            // Step 40c: clauses after ; and : are placed as pieces of their own (sentence IDs don't change)
            val pieces = Clauses.pieces(spoken) { part -> length?.units(part) ?: Syllables.units(part) }
            SentenceToAlign(s.id, spoken, s.endsParagraph, length?.units(spoken), pieces, isHeading = s.isHeading)
        }

    /** What the narrator says for a sentence (a bare-number heading is "Chapter N"). */
    fun spoken(s: BookSentence): String =
        if (s.isHeading && s.text.isNotEmpty() && s.text.all(Char::isDigit)) "Chapter ${s.text}" else s.text

    /**
     * How far after the chapter's first sound its first sentence may start. Chapters inside one file (from markers or
     * found) start talking at once: a few seconds (a wider window put Dawnshard's first sentences 4–13 s late). An intro
     * is possible only where audio starts afresh: the book's first narrated chapter, and (Step 39c) a chapter that is the
     * start of its own file ([fileStartsMs]: where each audio file starts, whole-book time). LibriVox reads a ~25 s
     * notice at the start of every file ("Chapter 2 of … This is a LibriVox recording …"): the aligner's usual 60 s.
     */
    fun firstStartWindowMs(chapters: List<BookChapter>, audioChapter: Int, fileStartsMs: List<Long> = emptyList()): Long {
        val firstNarrated = chapters.indexOfFirst { it.epubChapter != null }
        val startsAFile = fileStartsMs.size > 1 && fileStartsMs.any { kotlin.math.abs(it - chapters[audioChapter].startMs) <= FILE_START_SLACK_MS }
        return if (audioChapter == firstNarrated || startsAFile) PauseRhythmAligner.DEFAULT_FIRST_START_WINDOW_MS else CHAPTER_START_WINDOW_MS
    }

    private const val FILE_START_SLACK_MS = 500L

    const val CHAPTER_START_WINDOW_MS = 3_000L

    /**
     * Is this chapter's saved sync still good? Only if it was made by the current engine version, for the same stretch
     * of audio (if the chapter finder later moves a chapter, its old times no longer fit) and the same text ([text]: the
     * range it reads, Step 41e).
     */
    fun isUpToDate(
        synced: SyncedChapter?,
        chapter: BookChapter,
        engineVersion: Int = PauseRhythmAligner.ENGINE_VERSION,
        text: TextRange? = chapter.text,
    ): Boolean =
        synced != null && synced.engineVersion == engineVersion && samePairing(synced, chapter, text)

    /**
     * W8d (6 Dec 2026): was [synced] made for THIS pairing of [chapter]: the same stretch of audio AND the same text?
     * The one rule for the pill, the highlight and the background queue (the queue once checked the audio only, so a
     * chapter whose text changed looked done to it while the pill waited for it: "PREPARING SYNC" forever).
     */
    fun samePairing(synced: SyncedChapter, chapter: BookChapter, text: TextRange? = chapter.text): Boolean =
        synced.startMs == chapter.startMs && synced.endMs == chapter.endMs && sameText(synced.text, text)

    /**
     * R2 (5 Dec 2026): may the sentence highlight use [synced]'s saved times for [chapter]? Only if they were made for
     * THIS pairing: the same audio stretch and the same text. An older engine's sync of the same pairing is fine (kept
     * on purpose while it's redone, Step 40); a sync of a different pairing (the chapters were found again and the
     * sentences now belong to other audio), no sync yet (still preparing), or an unsure one is not: no sweep there.
     */
    fun mayHighlight(synced: SyncedChapter?, chapter: BookChapter?): Boolean =
        synced != null && chapter != null && samePairing(synced, chapter) && statusOf(synced, chapter) is SyncStatus.Synced

    /** The words of [sentences] (Step 41e: the "Sync unsure" check compares them with the chapter's audio). */
    fun words(sentences: List<BookSentence>): Int = sentences.sumOf { s -> s.text.split(WHITESPACE).count { it.isNotEmpty() } }

    private val WHITESPACE = Regex("\\s+")

    /**
     * What a synced, up-to-date chapter's status is: [SyncStatus.Synced], or [SyncStatus.Unsure] when its text and audio
     * don't fit at any narrator's pace (Step 41e, SectionCheck). A sync saved before database 22 (no word count) is Synced.
     */
    fun statusOf(synced: SyncedChapter?, chapter: BookChapter): SyncStatus {
        val words = synced?.words ?: return SyncStatus.Synced
        val check = SectionCheck.check(words, chapter.endMs - chapter.startMs)
        return if (check.unsure) SyncStatus.Unsure(check.describe()) else SyncStatus.Synced
    }

    /**
     * Was a sync made for [current]'s text? A sync saved before database version 22 has no range ([saved] null): back
     * then every chapter read whole files, so it still fits a chapter that reads whole files.
     */
    fun sameText(saved: TextRange?, current: TextRange?): Boolean = if (saved == null) current == null || current.wholeFiles else saved == current
}
