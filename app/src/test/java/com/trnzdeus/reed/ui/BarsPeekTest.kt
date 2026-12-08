package com.trnzdeus.reed.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F2: when the phone's own bars come up while reading. */
class BarsPeekTest {

    @Test
    fun openingWithTheTopBarShowingKeepsThePhonesBarsHidden() {
        val rule = BarsPeek(controlsShown = true)
        assertFalse("still shown, no change", rule.onControls(true))
    }

    @Test
    fun onlyAChangeFromHiddenToShownBringsThemUp() {
        val rule = BarsPeek(controlsShown = true)
        assertFalse("hiding the top bar", rule.onControls(false))
        assertTrue("a tap shows it again", rule.onControls(true))
        assertFalse("staying shown (the auto-hide timer restarting) doesn't", rule.onControls(true))
    }

    @Test
    fun startingHiddenTheFirstShowPeeks() {
        val rule = BarsPeek(controlsShown = false)
        assertTrue(rule.onControls(true))
    }

    @Test
    fun thePeekLastsFourSeconds() {
        assertEquals(4_000L, BarsPeek.PEEK_MS)
    }
}
