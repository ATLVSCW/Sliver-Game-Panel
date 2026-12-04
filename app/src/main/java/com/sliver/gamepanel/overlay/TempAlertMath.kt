package com.sliver.gamepanel.overlay

/**
 * Pure, Android-framework-free decision logic for task 14's temp alert: given the user's
 * `Settings.tempAlertEnabled`/`tempAlertThresholdCelsius` and the latest temp readings from
 * [com.sliver.gamepanel.telemetry.TelemetrySampler], should the collapsed sliver be pulsing right
 * now? Extracted out of `service/OverlayService.kt` (which drives the live [shouldPulse] call from
 * two collected `StateFlow`s — settings + telemetry snapshots) so this decision is unit-testable on
 * the JVM, matching this codebase's established pattern of separating pure decision logic from
 * Android-framework glue (`SliverDragMath`, `ShelfDragMath`, `ThermalZones`,
 * `ui/theme/MetricBand.kt`'s `metricBandFor`).
 *
 * ## Trigger source: the hottest of CPU/GPU/battery temp, not one fixed sensor
 *
 * Neither `spec.md`'s AC5 ("crossing a user-set temp threshold pulses the collapsed sliver") nor
 * `drawer-stats-mockup.html`'s `.row-alert` copy ("Temp alert · Pulse sliver above 65 °C") names a
 * *specific* sensor — there is exactly one threshold value and one alert row in both places, not
 * per-sensor alert settings. The most reasonable reading of "your device is overheating" is
 * whichever tracked component is hottest right now, so [shouldPulse] resolves the alert against
 * `max(cpuTempCelsius, gpuTempCelsius, batteryTempCelsius)` over whichever readings are actually
 * available this poll — a null CPU or GPU reading (see `TelemetrySnapshot`'s documented
 * nullability: a thermal zone can fail to resolve or its `temp` file can be unreadable this poll)
 * is simply excluded from the max, not coerced to `0f`/"cold", so a missing sensor never
 * accidentally suppresses a real alert from the sensors that *did* report. If every tracked
 * reading is unavailable this poll, there is nothing to alert on, so the result is `false`.
 *
 * `>=` (not `>`) is used for "crossed the threshold" — a reading exactly at the configured value
 * counts as having reached it, matching [com.sliver.gamepanel.ui.theme.metricBandFor]'s own
 * `value >= criticalAt` convention elsewhere in this codebase.
 */
object TempAlertMath {

    /** Lower bound for the user-adjustable threshold stepper in [nextThresholdCelsius] / `ShelfStatsTab`. */
    const val MIN_THRESHOLD_C = 30.0f

    /** Upper bound for the user-adjustable threshold stepper. */
    const val MAX_THRESHOLD_C = 90.0f

    /** Step size per stepper tap, matching the mockup's round-number style ("Pulse sliver above 65 °C"). */
    const val THRESHOLD_STEP_C = 5.0f

    /** Heat part of the alert: default, bounds, and step, in heat percent (100 = heavy slowdown). */
    const val DEFAULT_HEAT_THRESHOLD_PCT = 100.0f
    const val MIN_HEAT_THRESHOLD_PCT = 50.0f
    const val MAX_HEAT_THRESHOLD_PCT = 150.0f
    const val HEAT_THRESHOLD_STEP_PCT = 10.0f

    /**
     * Whether the collapsed sliver should be pulsing right now, given the current [enabled] flag,
     * [thresholdCelsius] setting, and the latest available temp readings. See the class doc comment
     * for the "hottest of the three, nulls excluded" trigger-source reasoning and the `>=` semantics.
     *
     * @param enabled `Settings.tempAlertEnabled`. `false` always yields `false`, regardless of how
     *   hot any reading is — this is the "disabling stops it" half of this task's verify line.
     * @param thresholdCelsius `Settings.tempAlertThresholdCelsius`.
     * @param cpuTempCelsius latest `TelemetrySnapshot.cpuTempCelsius` (nullable — zone unresolved
     *   or unreadable this poll).
     * @param gpuTempCelsius latest `TelemetrySnapshot.gpuTempCelsius` (same nullability reasoning).
     * @param batteryTempCelsius latest `TelemetrySnapshot.batteryTempCelsius` (non-nullable at the
     *   source, but accepted as nullable here so this function has one uniform contract for all
     *   three readings rather than special-casing the one that happens to never be null today).
     */
    fun shouldPulse(
        enabled: Boolean,
        thresholdCelsius: Float,
        cpuTempCelsius: Float?,
        gpuTempCelsius: Float?,
        batteryTempCelsius: Float?,
        heatPercent: Float? = null,
        heatThresholdPercent: Float = DEFAULT_HEAT_THRESHOLD_PCT,
    ): Boolean {
        if (!enabled) return false
        // Heat part: pulse when Android's heat percent reaches its own threshold. Null (not
        // supported on this tablet) never triggers.
        if (heatPercent != null && heatPercent >= heatThresholdPercent) return true
        val hottest = listOfNotNull(cpuTempCelsius, gpuTempCelsius, batteryTempCelsius).maxOrNull()
            ?: return false
        return hottest >= thresholdCelsius
    }

    /** Next heat threshold after [deltaSteps] stepper taps, clamped to the heat bounds. */
    fun nextHeatThresholdPercent(currentPercent: Float, deltaSteps: Int): Float =
        (currentPercent + deltaSteps * HEAT_THRESHOLD_STEP_PCT)
            .coerceIn(MIN_HEAT_THRESHOLD_PCT, MAX_HEAT_THRESHOLD_PCT)

    /**
     * Next threshold value after tapping the Stats tab's temp-alert stepper [deltaSteps] times
     * (positive = "+", negative = "−"), clamped to [MIN_THRESHOLD_C]..[MAX_THRESHOLD_C] so repeated
     * taps can't drive the setting to a degenerate always-on (too low) or never-fires (too high)
     * value.
     */
    fun nextThresholdCelsius(currentCelsius: Float, deltaSteps: Int): Float =
        (currentCelsius + deltaSteps * THRESHOLD_STEP_C).coerceIn(MIN_THRESHOLD_C, MAX_THRESHOLD_C)
}
