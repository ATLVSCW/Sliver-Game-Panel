package com.sliver.gamepanel.data.model

import org.junit.Assert.assertEquals
import org.junit.Test

class TurboSettingsTest {

    @Test
    fun speed_staysBetweenOneAndEleven() {
        assertEquals(1, TurboSettings.nextSpeed(1, -1))
        assertEquals(2, TurboSettings.nextSpeed(1, 1))
        assertEquals(11, TurboSettings.nextSpeed(11, 1))
        assertEquals(10, TurboSettings.nextSpeed(11, -1))
    }

    @Test
    fun period_isOneSecondDividedByTapsPerSecond() {
        assertEquals(1000L, TurboSettings.periodMs(1))
        assertEquals(166L, TurboSettings.periodMs(6))
        assertEquals(90L, TurboSettings.periodMs(11))
        assertEquals(90L, TurboSettings.periodMs(50))
        assertEquals(1000L, TurboSettings.periodMs(0))
    }
}
