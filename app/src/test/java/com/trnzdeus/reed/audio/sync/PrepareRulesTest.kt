package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.data.PrepareSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrepareRulesTest {
    private val defaults = PrepareSettings() // pause below 20% on, only while charging off

    @Test
    fun byDefaultItPausesBelowTwentyPercentUnlessCharging() {
        assertTrue(PrepareRules.aheadAllowed(defaults, 20, charging = false))
        assertFalse(PrepareRules.aheadAllowed(defaults, 19, charging = false))
        assertTrue("charging", PrepareRules.aheadAllowed(defaults, 19, charging = true))
        assertTrue("level unknown", PrepareRules.aheadAllowed(defaults, null, charging = false))
        assertEquals("the battery to be above 20%", PrepareRules.waitingFor(defaults, 5, false))
    }

    @Test
    fun onlyWhileChargingWaitsForTheCharger() {
        val s = defaults.copy(onlyWhileCharging = true)
        assertFalse(PrepareRules.aheadAllowed(s, 90, charging = false))
        assertTrue(PrepareRules.aheadAllowed(s, 10, charging = true))
        assertEquals("the charger", PrepareRules.waitingFor(s, 90, false))
        assertNull(PrepareRules.waitingFor(s, 90, true))
    }

    @Test
    fun withBothSwitchesOffItAlwaysRuns() {
        assertTrue(PrepareRules.aheadAllowed(PrepareSettings(pauseBelow20 = false), 3, charging = false))
    }
}
