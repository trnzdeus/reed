package com.trnzdeus.reed.player

/**
 * The developer screen's live readout (Step 30, for the phone round's lag check): where the audio is, which sentence
 * the highlight shows, and how far the audio is past that sentence's start. Pure, so it's tested on the Mac.
 */
data class LiveLine(
    /** The predicted audio position (the same prediction the highlight uses, without its lead). */
    val positionMs: Long,
    /** The sentence the highlight shows (it looks [leadMs] ahead), or null before the first one / without a sync. */
    val sentence: DevSentence?,
    /** position − that sentence's start: how far into the sentence the voice is (negative = the lead, not reached yet). */
    val gapMs: Long?,
)

fun liveLine(positionMs: Long, leadMs: Long, sentences: List<DevSentence>): LiveLine {
    val at = positionMs + leadMs
    val shown = sentences.lastOrNull { it.startMs != null && it.startMs <= at }
    return LiveLine(positionMs, shown, shown?.startMs?.let { positionMs - it })
}
