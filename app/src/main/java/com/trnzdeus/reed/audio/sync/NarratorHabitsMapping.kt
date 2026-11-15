package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.data.ChapterHabits
import com.trnzdeus.reed.sync.align.NarratorHabits

/** Step 41: the engine's learned narrator habits ↔ the stored ones (one row per audio chapter). Pure. */
object NarratorHabitsMapping {
    fun toStore(audioChapter: Int, h: NarratorHabits) =
        ChapterHabits(audioChapter, h.sentencePause, h.paragraphPause, h.clausePause, h.breathPause, h.framesPerUnit, h.learnedFrom)

    fun fromStore(c: ChapterHabits) =
        NarratorHabits(c.sentencePause, c.paragraphPause, c.clausePause, c.breathPause, c.framesPerUnit, c.learnedFrom)

    /** For the log: pauses in ms. */
    fun describe(h: NarratorHabits): String =
        "sentence pause ${(h.sentencePause * 10).toInt()} ms, paragraph ${h.paragraphPause?.let { "${(it * 10).toInt()} ms" } ?: "-"}, " +
            "clause ${h.clausePause?.let { "${(it * 10).toInt()} ms" } ?: "-"}, comma ${h.breathPause?.let { "${(it * 10).toInt()} ms" } ?: "-"}, " +
            "pace %.1f frames/unit (from ${h.learnedFrom})".format(h.framesPerUnit)
}
