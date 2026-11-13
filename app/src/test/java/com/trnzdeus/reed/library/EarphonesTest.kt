package com.trnzdeus.reed.library

import com.trnzdeus.reed.data.OutputProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.util.Locale

/** Settings → Earphones: which rows, in which order, and how "last used" reads. */
class EarphonesTest {

    @Test
    fun speakerAndWiredAreAlwaysListedFirstAndCantBeRemoved() {
        val rows = earphoneRows(emptyList())
        assertEquals(listOf("speaker", "wired"), rows.map { it.key })
        assertEquals(listOf("Phone speaker", "Wired"), rows.map { it.name })
        assertEquals(listOf(0, 0), rows.map { it.offsetMs })
        assertEquals(listOf(false, false), rows.map { it.removable })
    }

    @Test
    fun theOthersFollowMostRecentlyUsedFirst() {
        val rows = earphoneRows(
            listOf(
                OutputProfile("bt:A", "Sim Buds A", 200, 1_000),
                OutputProfile("speaker", "Phone speaker", -30, 5_000),
                OutputProfile("bluetooth", "Bluetooth", 160, 0),
                OutputProfile("bt:B", "Sim Buds B", 120, 3_000),
            ),
        )
        assertEquals(listOf("speaker", "wired", "bt:B", "bt:A", "bluetooth"), rows.map { it.key })
        assertEquals(-30, rows[0].offsetMs)
        assertEquals(listOf(false, false, true, true, true), rows.map { it.removable })
    }

    @Test
    fun lastUsedReadsLikeTheDesign() {
        val utc = ZoneId.of("UTC")
        assertEquals("12 NOV", lastUsedDay(1_762_905_600_000, Locale.ENGLISH, utc)) // 12 Nov 2025
        assertNull(lastUsedDay(0))
    }

    @Test
    fun onlyTheConnectedBluetoothRowCanCheckItsTiming() {
        val rows = earphoneRows(
            listOf(OutputProfile("bt:A", "Sim Buds A", 200, 2), OutputProfile("bt:B", "Sim Buds B", 120, 1), OutputProfile("bluetooth", "Bluetooth", 0, 0)),
            currentKey = "bt:A",
        )
        assertEquals(listOf(false, false, true, true, true), rows.map { it.bluetooth })
        assertEquals(listOf("bt:A"), rows.filter { it.connected }.map { it.key })
        assertEquals(listOf("speaker"), earphoneRows(emptyList(), "speaker").filter { it.connected }.map { it.key })
    }
}
