package com.trnzdeus.reed.data

import com.trnzdeus.reed.data.SyncLogRules.FixToast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncLogRulesTest {

    @Test
    fun anEventHoldsNamedNumbersOnly() {
        val e = SyncLogEvent.of(SyncLogKind.JUMP, "from_ch" to 3, "from_s" to 12, "to_ms" to 61_000L, "score" to 0.875, "none" to null)
        assertEquals("from_ch=3;from_s=12;to_ms=61000;score=0.875", e.encode())
        assertEquals(mapOf("from_ch" to 3.0, "from_s" to 12.0, "to_ms" to 61000.0, "score" to 0.875), SyncLogEvent.decode(e.encode()))
    }

    @Test
    fun keysCantCarryText() {
        // a key is a short code name: spaces, capitals, punctuation or long words (a sentence) are refused
        for (bad in listOf("It was a dark night", "Chapter", "a b", "x;y", "w=1", "", "a".repeat(25))) {
            assertThrows(bad, IllegalArgumentException::class.java) { SyncLogEvent.of(SyncLogKind.FIX, bad to 1) }
        }
    }

    @Test
    fun oddNumbersStayNumbers() {
        assertEquals("a=0;b=2;c=-1.5", SyncLogEvent.of(SyncLogKind.TIMING, "a" to Double.NaN, "b" to 2.0f, "c" to -1.5).encode())
    }

    @Test
    fun loggingEndsAfterFourteenDays() {
        val start = 1_000_000L
        val until = start + SyncLogRules.LOGGING_MS
        assertTrue(SyncLogRules.isOn(until, start))
        assertTrue(SyncLogRules.isOn(until, until - 1))
        assertFalse(SyncLogRules.isOn(until, until))
        assertFalse(SyncLogRules.isOn(null, start))
        assertEquals(14L * 86_400_000L, SyncLogRules.LOGGING_MS)
    }

    @Test
    fun overTheCapTheOldestGoFirst() {
        val oldest = (1L..10L).map { it to 100 } // ten entries of 100 bytes, total 1000
        assertNull(SyncLogRules.trimUpTo(oldest, total = 1000, cap = 1000))
        // 1100 > 1000: down to 900 → drop the two oldest
        assertEquals(2L, SyncLogRules.trimUpTo(oldest, total = 1100, cap = 1000))
        assertEquals(20L * 1024 * 1024, SyncLogRules.CAP_BYTES)
    }

    @Test
    fun statusRules() {
        assertEquals(SyncReportStatus.FIXED, SyncLogRules.statusAfterFix(SyncReportOutcome.CHANGED, stillWrongTapped = false))
        assertEquals(SyncReportStatus.STILL_WRONG, SyncLogRules.statusAfterFix(SyncReportOutcome.CHANGED, stillWrongTapped = true))
        assertEquals(SyncReportStatus.STILL_WRONG, SyncLogRules.statusAfterFix(SyncReportOutcome.NOTHING, stillWrongTapped = false))
        assertEquals(SyncReportStatus.STILL_WRONG, SyncLogRules.statusAfterFix(SyncReportOutcome.FAILED, stillWrongTapped = false))
        assertEquals(SyncReportStatus.FIXED, SyncLogRules.statusAfterExport(SyncReportStatus.FIXED))
        assertEquals(SyncReportStatus.EXPORTED, SyncLogRules.statusAfterExport(SyncReportStatus.STILL_WRONG))
        assertEquals("reed-sync-reports-2026-12-06.zip", SyncLogRules.exportName("2026-12-06"))
    }

    @Test
    fun howAFixEndsAndWhatItsToastOffers() {
        assertEquals(SyncReportOutcome.CHANGED, SyncLogRules.outcomeOf(repaired = true, startsMoved = null, resyncFailed = true))
        assertEquals(SyncReportOutcome.CHANGED, SyncLogRules.outcomeOf(repaired = false, startsMoved = 3, resyncFailed = false))
        assertEquals(SyncReportOutcome.NOTHING, SyncLogRules.outcomeOf(repaired = false, startsMoved = 0, resyncFailed = false))
        assertEquals(SyncReportOutcome.FAILED, SyncLogRules.outcomeOf(repaired = false, startsMoved = null, resyncFailed = true))
        val t = SyncLogRules
        assertEquals(FixToast.OFFER_TAP, t.toastFor(SyncReportChoice.AHEAD, SyncReportOutcome.CHANGED))
        assertEquals(FixToast.OFFER_TAP, t.toastFor(SyncReportChoice.BEHIND, SyncReportOutcome.CHANGED))
        assertEquals(FixToast.OFFER_STILL_WRONG, t.toastFor(SyncReportChoice.WRONG_TEXT, SyncReportOutcome.CHANGED))
        assertEquals(FixToast.OFFER_STILL_WRONG, t.toastFor(SyncReportChoice.OTHER, SyncReportOutcome.CHANGED))
        assertEquals(FixToast.NOTHING_TO_FIX, t.toastFor(SyncReportChoice.AHEAD, SyncReportOutcome.NOTHING))
        assertEquals(FixToast.FAILED, t.toastFor(SyncReportChoice.OTHER, SyncReportOutcome.FAILED))
    }

    @Test
    fun movedStartsCountByOver50ms() {
        val before = mapOf(1L to 1000L, 2L to 2000L, 3L to 3000L)
        assertEquals(0, SyncLogRules.startsMoved(before, mapOf(1L to 1040L, 2L to 2000L, 3L to 2950L)))
        // sentence 2 moved 600 ms, sentence 5 is new: 2
        assertEquals(2, SyncLogRules.startsMoved(before, mapOf(1L to 1000L, 2L to 2600L, 3L to 3000L, 5L to 1L)))
    }
}
