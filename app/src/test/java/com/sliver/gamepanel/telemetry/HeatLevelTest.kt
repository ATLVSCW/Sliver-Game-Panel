package com.sliver.gamepanel.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HeatLevelTest {

    @Test
    fun headroomToPercent_scalesAndRejectsBadValues() {
        assertEquals(42f, HeatLevel.headroomToPercent(0.42f)!!, 0.001f)
        assertEquals(110f, HeatLevel.headroomToPercent(1.1f)!!, 0.001f)
        assertNull(HeatLevel.headroomToPercent(null))
        assertNull(HeatLevel.headroomToPercent(Float.NaN))
        assertNull(HeatLevel.headroomToPercent(-0.1f))
    }

    @Test
    fun startPercents_usesDeviceValuesAndFillsGapsWithBackup() {
        val device = floatArrayOf(Float.NaN, 0.5f, 0.75f, 1.0f, Float.NaN, Float.NaN, Float.NaN)
        assertEquals(listOf(50f, 75f, 100f, 120f, 140f, 160f), HeatLevel.startPercents(device))
        assertEquals(HeatLevel.BACKUP_START_PERCENT, HeatLevel.startPercents(null))
    }

    @Test
    fun labelFor_prefersAndroidStatus() {
        val lines = HeatLevel.BACKUP_START_PERCENT
        assertEquals("Normal", HeatLevel.labelFor(0, 95f, lines))
        assertEquals("Shutting parts off", HeatLevel.labelFor(5, null, lines))
    }

    @Test
    fun labelFor_fallsBackToPercentLines() {
        val lines = HeatLevel.BACKUP_START_PERCENT
        assertEquals("Normal", HeatLevel.labelFor(null, 30f, lines))
        assertEquals("Some slowdown", HeatLevel.labelFor(-1, 85f, lines))
        assertEquals("Heavy slowdown", HeatLevel.labelFor(null, 100f, lines))
        assertEquals("Shutting down", HeatLevel.labelFor(null, 200f, lines))
        assertNull(HeatLevel.labelFor(null, null, lines))
    }
}
