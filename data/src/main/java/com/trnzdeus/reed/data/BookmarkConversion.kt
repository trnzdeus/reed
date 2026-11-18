package com.trnzdeus.reed.data

import com.trnzdeus.reed.epub.SentenceId

/**
 * Step 43: when an audiobook gains its text, its audio-time bookmarks become sentence bookmarks, one chapter at a time
 * as each chapter is synced. Pure, so it's tested on the Mac.
 */
object BookmarkConversion {

    /** A chapter's audio span (whole-book ms, end exclusive) and whether its sentence times can be trusted yet. */
    data class Span(val startMs: Long, val endMs: Long, val synced: Boolean)

    data class Conversion(val bookmark: AudioBookmark, val sentence: SentenceId)

    /**
     * Which of [bookmarks] can become sentence bookmarks now: those inside a chapter that is [Span.synced] (synced and
     * not "sync unsure") and for which [sentenceAt] (the sentence whose start is at or before a time) knows a sentence.
     * Every other one stays an audio bookmark (it keeps working) until a later call.
     */
    fun plan(bookmarks: List<AudioBookmark>, spans: List<Span>, sentenceAt: (Long) -> SentenceId?): List<Conversion> =
        bookmarks.mapNotNull { mark ->
            val span = spans.firstOrNull { mark.positionMs >= it.startMs && mark.positionMs < it.endMs } ?: return@mapNotNull null
            if (!span.synced) return@mapNotNull null
            sentenceAt(mark.positionMs)?.let { Conversion(mark, it) }
        }
}
