package com.peteybytes.sliver.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TempAlertMathTest {

    // ---- shouldPulse: disabled always false ("disabling stops it") ----

    @Test
    fun `disabled with all readings past threshold does not pulse`() {
        assertFalse(
            TempAlertMath.shouldPulse(
                enabled = false,
                thresholdCelsius = 45f,
                cpuTempCelsius = 90f,
                gpuTempCelsius = 90f,
                batteryTempCelsius = 90f,
            ),
        )
    }

    @Test
    fun `disabling after being past threshold stops the pulse`() {
        val stillEnabled = TempAlertMath.shouldPulse(
            enabled = true,
            thresholdCelsius = 45f,
            cpuTempCelsius = 50f,
            gpuTempCelsius = null,
            batteryTempCelsius = 30f,
        )
        assertTrue(stillEnabled)

        val nowDisabled = TempAlertMath.shouldPulse(
            enabled = false,
            thresholdCelsius = 45f,
            cpuTempCelsius = 50f,
            gpuTempCelsius = null,
            batteryTempCelsius = 30f,
        )
        assertFalse(nowDisabled)
    }

    // ---- shouldPulse: raising a value past the threshold pulses ----

    @Test
    fun `enabled and below threshold does not pulse`() {
        assertFalse(
            TempAlertMath.shouldPulse(
                enabled = true,
                thresholdCelsius = 45f,
                cpuTempCelsius = 40f,
                gpuTempCelsius = 38f,
                batteryTempCelsius = 30f,
            ),
        )
    }

    @Test
    fun `enabled and exactly at threshold pulses (crossing is inclusive)`() {
        assertTrue(
            TempAlertMath.shouldPulse(
                enabled = true,
                thresholdCelsius = 45f,
                cpuTempCelsius = 45f,
                gpuTempCelsius = 30f,
                batteryTempCelsius = 30f,
            ),
        )
    }

    @Test
    fun `raising cpu temp past the threshold starts the pulse`() {
        val belowThreshold = TempAlertMath.shouldPulse(
            enabled = true,
            thresholdCelsius = 45f,
            cpuTempCelsius = 44.9f,
            gpuTempCelsius = 30f,
            batteryTempCelsius = 30f,
        )
        assertFalse(belowThreshold)

        val pastThreshold = TempAlertMath.shouldPulse(
            enabled = true,
            thresholdCelsius = 45f,
            cpuTempCelsius = 45.1f,
            gpuTempCelsius = 30f,
            batteryTempCelsius = 30f,
        )
        assertTrue(pastThreshold)
    }

    // ---- shouldPulse: hottest-of-three trigger source ----

    @Test
    fun `gpu alone past threshold pulses even if cpu and battery are cool`() {
        assertTrue(
            TempAlertMath.shouldPulse(
                enabled = true,
                thresholdCelsius = 60f,
                cpuTempCelsius = 35f,
                gpuTempCelsius = 65f,
                batteryTempCelsius = 30f,
            ),
        )
    }

    @Test
    fun `battery alone past threshold pulses even if cpu and gpu are cool`() {
        assertTrue(
            TempAlertMath.shouldPulse(
                enabled = true,
                thresholdCelsius = 40f,
                cpuTempCelsius = 30f,
                gpuTempCelsius = 30f,
                batteryTempCelsius = 41f,
            ),
        )
    }

    // ---- shouldPulse: null-reading handling ----

    @Test
    fun `null cpu and gpu readings are excluded, not treated as cold`() {
        assertTrue(
            TempAlertMath.shouldPulse(
                enabled = true,
                thresholdCelsius = 40f,
                cpuTempCelsius = null,
                gpuTempCelsius = null,
                batteryTempCelsius = 45f,
            ),
        )
    }

    @Test
    fun `all readings null never pulses regardless of enabled or threshold`() {
        assertFalse(
            TempAlertMath.shouldPulse(
                enabled = true,
                thresholdCelsius = 0f,
                cpuTempCelsius = null,
                gpuTempCelsius = null,
                batteryTempCelsius = null,
            ),
        )
    }

    // ---- nextThresholdCelsius: stepper math ----

    @Test
    fun `stepper increments by one step`() {
        assertEquals(50f, TempAlertMath.nextThresholdCelsius(45f, deltaSteps = 1), 0.0001f)
    }

    @Test
    fun `stepper decrements by one step`() {
        assertEquals(40f, TempAlertMath.nextThresholdCelsius(45f, deltaSteps = -1), 0.0001f)
    }

    @Test
    fun `stepper clamps at the minimum`() {
        assertEquals(
            TempAlertMath.MIN_THRESHOLD_C,
            TempAlertMath.nextThresholdCelsius(TempAlertMath.MIN_THRESHOLD_C, deltaSteps = -1),
            0.0001f,
        )
    }

    @Test
    fun `stepper clamps at the maximum`() {
        assertEquals(
            TempAlertMath.MAX_THRESHOLD_C,
            TempAlertMath.nextThresholdCelsius(TempAlertMath.MAX_THRESHOLD_C, deltaSteps = 1),
            0.0001f,
        )
    }
}
