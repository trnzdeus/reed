package com.trnzdeus.reed.sync

import kotlin.test.Test
import kotlin.test.assertEquals

class TimeLeftTest {
    @Test
    fun `60 seconds of audio at double speed takes 30 seconds`() {
        assertEquals(30.0, timeLeftSeconds(audioSecondsLeft = 60.0, speed = 2.0))
    }
}
