package com.peteybytes.sliver.overlay

import com.peteybytes.sliver.telemetry.TelemetrySnapshot
import com.peteybytes.sliver.ui.theme.MetricBand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Plain-JVM tests for task 13's extracted pure logic: [telemetryReadingFor] (nullable value ->
 * [TelemetryReading]/[MetricBand] classification), [formatTelemetryValue] ("n/a" fallback),
 * [tempFraction]/[fpsFraction] (bar-fill math), and [shelfTelemetryFrom] (the full
 * [TelemetrySnapshot] + fps -> [ShelfTelemetry] mapping). None of these touch Compose or Android
 * framework types, matching this codebase's existing pattern of isolating pure math from framework
 * glue (see [com.peteybytes.sliver.telemetry.cpuPercentFromStatLines]/
 * [com.peteybytes.sliver.telemetry.ramPercentOf] for the precedent this follows).
 */
class ShelfTelemetryRailTest {

    // ---- telemetryReadingFor ----

    @Test
    fun `telemetryReadingFor classifies a normal value below both thresholds`() {
        val reading = telemetryReadingFor(30f, elevatedAt = 55f, criticalAt = 65f)
        assertEquals(30f, reading.value)
        assertEquals(MetricBand.Normal, reading.band)
    }

    @Test
    fun `telemetryReadingFor classifies a value at the elevated threshold as elevated`() {
        val reading = telemetryReadingFor(58f, elevatedAt = 55f, criticalAt = 65f)
        assertEquals(MetricBand.Elevated, reading.band)
    }

    @Test
    fun `telemetryReadingFor classifies a value at or past the critical threshold as critical`() {
        val reading = telemetryReadingFor(68f, elevatedAt = 55f, criticalAt = 65f)
        assertEquals(MetricBand.Critical, reading.band)
    }

    @Test
    fun `telemetryReadingFor maps a null value to null with a Normal band`() {
        val reading = telemetryReadingFor(null, elevatedAt = 55f, criticalAt = 65f)
        assertNull(reading.value)
        assertEquals(MetricBand.Normal, reading.band)
    }

    // ---- formatTelemetryValue ----

    @Test
    fun `formatTelemetryValue renders n-a for a null value`() {
        assertEquals("n/a", formatTelemetryValue(null))
    }

    @Test
    fun `formatTelemetryValue formats a non-null value to the requested decimals`() {
        assertEquals("41.5", formatTelemetryValue(41.5f, decimals = 1))
        assertEquals("27", formatTelemetryValue(27f, decimals = 0))
    }

    // ---- tempFraction / fpsFraction ----

    @Test
    fun `tempFraction maps null to an empty bar`() {
        assertEquals(0f, tempFraction(null))
    }

    @Test
    fun `tempFraction maps a mid-range temp to a proportional fraction`() {
        assertEquals(0.415f, tempFraction(41.5f), 0.001f)
    }

    @Test
    fun `tempFraction clamps above 100C to 1f`() {
        assertEquals(1f, tempFraction(150f))
    }

    @Test
    fun `fpsFraction maps null to an empty bar`() {
        assertEquals(0f, fpsFraction(null))
    }

    @Test
    fun `fpsFraction matches the mockup's healthy-60fps fraction`() {
        assertEquals(0.9568f, fpsFraction(59.8f), 0.001f)
    }

    // ---- shelfTelemetryFrom ----

    @Test
    fun `shelfTelemetryFrom maps a full snapshot into classified readings and GB values`() {
        val snapshot = TelemetrySnapshot(
            cpuTempCelsius = 41.5f,
            gpuTempCelsius = 58.0f,
            batteryTempCelsius = 68.0f,
            cpuPercent = 27f,
            ramUsedBytes = 5_690_000_000L, // ~5.3 GB
            ramTotalBytes = 12_884_901_888L, // exactly 12 GiB
            ramPercent = 44f,
        )

        val telemetry = shelfTelemetryFrom(snapshot, fpsEstimate = 59.8f)

        assertEquals(59.8f, telemetry.fps.value)
        assertEquals(MetricBand.Normal, telemetry.fps.band) // FPS is never banded — see doc comment.

        assertEquals(41.5f, telemetry.cpuTempC.value)
        assertEquals(MetricBand.Normal, telemetry.cpuTempC.band)

        assertEquals(58.0f, telemetry.gpuTempC.value)
        assertEquals(MetricBand.Elevated, telemetry.gpuTempC.band)

        assertEquals(68.0f, telemetry.battTempC.value)
        assertEquals(MetricBand.Critical, telemetry.battTempC.band)

        assertEquals(27f, telemetry.cpuLoadPct.value)
        assertEquals(MetricBand.Normal, telemetry.cpuLoadPct.band)

        assertEquals(44f, telemetry.ramUsedPct.value)
        assertEquals(MetricBand.Normal, telemetry.ramUsedPct.band)

        assertEquals(12f, telemetry.ramTotalGb, 0.01f)
        assertEquals(5.3f, telemetry.ramUsedGb, 0.01f)
    }

    @Test
    fun `shelfTelemetryFrom propagates a null cpuPercent as n-a rather than a fabricated number`() {
        val snapshot = TelemetrySnapshot(
            cpuTempCelsius = null,
            gpuTempCelsius = null,
            batteryTempCelsius = 0f,
            cpuPercent = null,
            ramUsedBytes = 0L,
            ramTotalBytes = 0L,
            ramPercent = 0f,
        )

        val telemetry = shelfTelemetryFrom(snapshot, fpsEstimate = 0f)

        assertNull(telemetry.cpuTempC.value)
        assertNull(telemetry.gpuTempC.value)
        assertNull(telemetry.cpuLoadPct.value)
        assertEquals(MetricBand.Normal, telemetry.cpuLoadPct.band)
    }

    @Test
    fun `shelfTelemetryFrom classifies high CPU and RAM load into elevated-critical bands`() {
        val snapshot = TelemetrySnapshot(
            cpuTempCelsius = 30f,
            gpuTempCelsius = 30f,
            batteryTempCelsius = 30f,
            cpuPercent = 80f,
            ramUsedBytes = 90L,
            ramTotalBytes = 100L,
            ramPercent = 92f,
        )

        val telemetry = shelfTelemetryFrom(snapshot, fpsEstimate = 60f)

        assertEquals(MetricBand.Elevated, telemetry.cpuLoadPct.band)
        assertEquals(MetricBand.Critical, telemetry.ramUsedPct.band)
    }
}
