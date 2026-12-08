package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.data.TextRange
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.sync.chapters.ChapterMatcher
import com.trnzdeus.reed.sync.chapters.AudioChapter
import com.trnzdeus.reed.sync.chapters.OpeningCheck
import com.trnzdeus.reed.sync.chapters.TextSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** RW2: the reader's own pairings ("Move the sync here"): saved form, and they beat what the listening check heard. */
class UserPairingRulesTest {
    private val sections = listOf(
        TextRange(SentenceId(2, 0), SentenceId(3, 0)),
        TextRange(SentenceId(3, 0), SentenceId(3, 40)),
        TextRange(SentenceId(3, 40), SentenceId(5, 0)),
        TextRange(SentenceId(5, 0), null),
    )

    @Test
    fun theSavedFileReadsBackAndANewerPairingOfTheSameAudioReplacesTheOlder() {
        val pairs = listOf(UserPairing(600_000, SentenceId(3, 12), 111), UserPairing(0, SentenceId(2, 4), 222))
        assertEquals(pairs.sortedBy { it.audioStartMs }, UserPairingRules.read(UserPairingRules.format(pairs)))
        assertEquals(emptyList<UserPairing>(), UserPairingRules.read("# something else\n1\t2\t3\t4\n"))
        assertEquals(emptyList<UserPairing>(), UserPairingRules.read(""))
        val newer = UserPairingRules.with(pairs, UserPairing(600_000, SentenceId(3, 50), 333))
        assertEquals(listOf(UserPairing(0, SentenceId(2, 4), 222), UserPairing(600_000, SentenceId(3, 50), 333)), newer.sortedBy { it.audioStartMs })
    }

    @Test
    fun theReadersPairingBeatsTheListeningCheckAndFindsItsSectionByTheSentence() {
        val heard = OpeningCheck.Verdict(OpeningCheck.Kind.CLEAR, 1, 0.9, 0, 0.1, 40)
        val other = OpeningCheck.Verdict(OpeningCheck.Kind.UNSURE, 2, 0.4, 3, 0.35, 30)
        val listened = mapOf(0L to other, 600_000L to heard)
        val merged = UserPairingRules.merge(listOf(0L, 600_000L, 1_200_000L), listened, listOf(UserPairing(600_000, SentenceId(4, 7), 1)), sections)
        assertEquals(other, merged[0]) // untouched
        assertEquals(UserPairingRules.verdict(2), merged[1]) // the sentence (4, 7) is in section 2
        assertEquals(null, merged[2]) // nothing heard, no pairing
        // A sentence no section holds is ignored: the listening check's verdict stays
        assertEquals(heard, UserPairingRules.merge(listOf(600_000L), listened, listOf(UserPairing(600_000, SentenceId(1, 0), 1)), sections)[0])
    }

    @Test
    fun theMatcherPairsTheAudioAsTheReaderSaid() {
        // Four equal chapters, four equal sections: in order by length; the reader says audio 1 reads section 2 and audio 2
        // section 3 (the narrator skipped section 1)
        val audio = (0 until 4).map { AudioChapter("Track ${it + 1}", it * 600_000L, (it + 1) * 600_000L) }
        val text = (0 until 4).map { TextSection("Chapter ${it + 1}", 1_300) }
        val plain = ChapterMatcher.match(audio, text)
        assertEquals(listOf(0, 1, 2, 3), plain.map { it.textIndex })
        val ranges = (0 until 4).map { TextRange(SentenceId(it, 0), SentenceId(it + 1, 0)) }
        val users = listOf(UserPairing(600_000, SentenceId(2, 3), 1), UserPairing(1_200_000, SentenceId(3, 0), 2))
        val heard = UserPairingRules.merge(audio.map { it.startMs }, emptyMap(), users, ranges)
        val paired = ChapterMatcher.match(audio, text, heard)
        assertEquals(2, paired[1].textIndex)
        assertEquals(3, paired[2].textIndex)
        assertTrue(paired.map { it.textIndex }.filterNotNull().zipWithNext().all { (a, b) -> a < b })
    }
}
