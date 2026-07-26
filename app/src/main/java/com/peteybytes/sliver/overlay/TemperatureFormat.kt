package com.peteybytes.sliver.overlay

import com.peteybytes.sliver.data.model.TemperatureUnit
import java.util.Locale

/**
 * Central, pure temperature-rendering helpers. Temperatures are stored/canonical in Celsius
 * everywhere; conversion to the user's chosen [TemperatureUnit] happens only here, at the render
 * site. Kept framework-free (no Compose/Android types) to match this codebase's pattern of
 * isolating pure math from framework glue (see [formatTelemetryValue]).
 */

/** Converts a Celsius value [c] to Fahrenheit. */
internal fun celsiusToFahrenheit(c: Float): Float = c * 9f / 5f + 32f

/**
 * Formats a nullable [celsius] temperature for display in the given [unit].
 *
 * Renders "n/a" when [celsius] is null (matching [formatTelemetryValue]'s convention). Otherwise the
 * value is converted to [unit], rounded to [decimals] places, and suffixed with `°` plus — when
 * [unitLetter] is true — the unit letter (`C`/`F`). Formatting is [Locale.US]-based so decimal
 * output is deterministic regardless of device locale.
 */
internal fun formatTemperature(
    celsius: Float?,
    unit: TemperatureUnit,
    decimals: Int = 1,
    unitLetter: Boolean = true,
): String {
    if (celsius == null) return "n/a"
    val value = when (unit) {
        TemperatureUnit.CELSIUS -> celsius
        TemperatureUnit.FAHRENHEIT -> celsiusToFahrenheit(celsius)
    }
    val number = String.format(Locale.US, "%.${decimals}f", value)
    val letter = if (unitLetter) {
        when (unit) {
            TemperatureUnit.CELSIUS -> "C"
            TemperatureUnit.FAHRENHEIT -> "F"
        }
    } else {
        ""
    }
    return "$number°$letter"
}
