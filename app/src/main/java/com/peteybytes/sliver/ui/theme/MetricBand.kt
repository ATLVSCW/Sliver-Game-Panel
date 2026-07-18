package com.peteybytes.sliver.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * The three metric-band states a telemetry value can be in. Per CONTEXT.md: "the only
 * non-violet accents in the app" — everything else at rest is silver/ink, and violet is
 * reserved for active/live chrome. A metric bar/value itself is allowed to shift into amber
 * or rose to communicate an elevated or critical reading.
 */
enum class MetricBand {
    /** Normal reading — rendered in spectral violet, matching `.bar span` / `.rail .v.live`. */
    Normal,

    /** Elevated reading — approaching a threshold, rendered in amber. */
    Elevated,

    /** Hot / critical reading — at or past a threshold, rendered in rose. */
    Critical,
}

/** Resolves a [MetricBand] to its themed [Color]. */
fun MetricBand.color(): Color = when (this) {
    MetricBand.Normal -> Spectral
    MetricBand.Elevated -> Amber
    MetricBand.Critical -> Rose
}

/**
 * Classifies a raw metric [value] into a [MetricBand] given an [elevatedAt] threshold (band
 * shifts from normal to amber) and a [criticalAt] threshold (band shifts from amber to rose).
 *
 * Example: temperature in °C with `elevatedAt = 55.0, criticalAt = 65.0` matches the stats
 * mockup's "Temp alert · Pulse sliver above 65 °C" row.
 */
fun metricBandFor(
    value: Double,
    elevatedAt: Double,
    criticalAt: Double,
): MetricBand = when {
    value >= criticalAt -> MetricBand.Critical
    value >= elevatedAt -> MetricBand.Elevated
    else -> MetricBand.Normal
}

/** Convenience overload for [Float] readings (e.g. FPS, CPU/RAM percentages). */
fun metricBandFor(
    value: Float,
    elevatedAt: Float,
    criticalAt: Float,
): MetricBand = metricBandFor(value.toDouble(), elevatedAt.toDouble(), criticalAt.toDouble())
