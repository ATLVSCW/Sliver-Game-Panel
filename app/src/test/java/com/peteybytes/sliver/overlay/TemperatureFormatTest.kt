package com.peteybytes.sliver.overlay

import com.peteybytes.sliver.data.model.TemperatureUnit
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Plain-JVM tests for the pure temperature helpers in `TemperatureFormat.kt`: the Celsius->Fahrenheit
 * conversion math and [formatTemperature]'s rendering (both units, decimal places, unit-letter
 * toggle, and the "n/a" null fallback). No Compose/Android types, matching this codebase's pattern of
 * isolating pure math from framework glue (see [ShelfTelemetryRailTest]).
 */
class TemperatureFormatTest {

    // ---- celsiusToFahrenheit ----

    @Test
    fun `celsiusToFahrenheit converts known reference points`() {
        assertEquals(32f, celsiusToFahrenheit(0f), 0.0001f)
        assertEquals(212f, celsiusToFahrenheit(100f), 0.0001f)
        assertEquals(98.6f, celsiusToFahrenheit(37f), 0.0001f)
        assertEquals(-40f, celsiusToFahrenheit(-40f), 0.0001f)
    }

    // ---- formatTemperature: null ----

    @Test
    fun `formatTemperature renders n-a for a null value`() {
        assertEquals("n/a", formatTemperature(null, TemperatureUnit.CELSIUS))
        assertEquals("n/a", formatTemperature(null, TemperatureUnit.FAHRENHEIT))
    }

    // ---- formatTemperature: units ----

    @Test
    fun `formatTemperature renders celsius unchanged with the C letter`() {
        assertEquals("41.5°C", formatTemperature(41.5f, TemperatureUnit.CELSIUS))
    }

    @Test
    fun `formatTemperature converts to fahrenheit with the F letter`() {
        // 41.5C -> 106.7F
        assertEquals("106.7°F", formatTemperature(41.5f, TemperatureUnit.FAHRENHEIT))
    }

    // ---- formatTemperature: decimals ----

    @Test
    fun `formatTemperature honors the requested decimal places`() {
        assertEquals("41.5°C", formatTemperature(41.5f, TemperatureUnit.CELSIUS, decimals = 1))
        assertEquals("42°C", formatTemperature(41.5f, TemperatureUnit.CELSIUS, decimals = 0))
        assertEquals("100°F", formatTemperature(37.78f, TemperatureUnit.FAHRENHEIT, decimals = 0))
    }

    // ---- formatTemperature: unitLetter toggle ----

    @Test
    fun `formatTemperature omits the unit letter when unitLetter is false`() {
        assertEquals("41.5°", formatTemperature(41.5f, TemperatureUnit.CELSIUS, unitLetter = false))
        assertEquals(
            "106.7°",
            formatTemperature(41.5f, TemperatureUnit.FAHRENHEIT, unitLetter = false),
        )
    }
}
