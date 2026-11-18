package com.trnzdeus.reed.data.importing

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SameAudiobookTest {

    private val hour = 3_600_000L

    @Test
    fun sameTitleAuthorAndLengthIsADuplicate() {
        assertTrue(AudioTagRules.sameAudiobook("The Call of the Wild", "Jack London", 3 * hour, "the call of  the wild", "JACK LONDON", 3 * hour + 50_000))
    }

    @Test
    fun aDifferentLengthIsADifferentRecording() {
        // 2% of 3 h = 3.6 min: 10 minutes longer is another reading
        assertFalse(AudioTagRules.sameAudiobook("The Call of the Wild", "Jack London", 3 * hour, "The Call of the Wild", "Jack London", 3 * hour + 600_000))
    }

    @Test
    fun shortBooksAllowAtLeastAMinute() {
        assertTrue(AudioTagRules.sameAudiobook("Story", "A", 10 * 60_000L, "Story", "A", 10 * 60_000L + 55_000))
    }

    @Test
    fun aDifferentTitleOrAuthorIsNotADuplicate() {
        assertFalse(AudioTagRules.sameAudiobook("The Call of the Wild", "Jack London", hour, "White Fang", "Jack London", hour))
        assertFalse(AudioTagRules.sameAudiobook("Poems", "Jack London", hour, "Poems", "Emily Dickinson", hour))
    }

    @Test
    fun anUnknownLengthIsNeverADuplicate() {
        assertFalse(AudioTagRules.sameAudiobook("X", "Y", null, "X", "Y", hour))
    }
}
