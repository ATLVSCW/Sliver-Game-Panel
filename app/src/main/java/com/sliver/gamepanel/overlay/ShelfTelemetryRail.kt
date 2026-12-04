package com.sliver.gamepanel.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sliver.gamepanel.data.model.TemperatureUnit
import com.sliver.gamepanel.ui.theme.DrawerDivider
import com.sliver.gamepanel.ui.theme.DrawerPanel
import com.sliver.gamepanel.ui.theme.Ink
import com.sliver.gamepanel.ui.theme.InkFaint
import com.sliver.gamepanel.ui.theme.MetricBand
import com.sliver.gamepanel.ui.theme.MetricValueCompact
import com.sliver.gamepanel.ui.theme.metricBandFor
import com.sliver.gamepanel.ui.theme.MonoLabel
import com.sliver.gamepanel.ui.theme.color
import com.sliver.gamepanel.telemetry.TelemetrySnapshot
import kotlin.math.roundToInt

/**
 * Width of the telemetry rail, matching the mockups' `.rail{width:74px}`. Treated the same way as
 * [SHELF_PANEL_WIDTH_DP] (a literal mockup CSS px value used directly as dp, since the mockup's
 * rail is a small fixed-width strip whose proportion-of-a-scaled-illustration caveat that
 * [SHELF_PANEL_WIDTH_DP]'s doc comment raises doesn't really apply — 74px next to a 330px drawer
 * is already a small, load-bearing absolute size, not a proportion worth re-deriving).
 */
val RAIL_WIDTH_DP = 74.dp

/**
 * A single live telemetry reading shown on the rail, paired with its [MetricBand] so the Stats tab
 * can reuse the exact same (value, band) without redriving classification differently. [value]
 * is null when the underlying source couldn't produce a reading this poll (see
 * [TelemetrySnapshot]'s nullability doc comments, e.g. `cpuTempCelsius` when no thermal zone could
 * be resolved) — [band] is always [MetricBand.Normal] in that case since there is nothing to
 * classify; callers render "n/a" via [formatTelemetryValue] rather than trusting the band.
 */
data class TelemetryReading(
    val value: Float?,
    val band: MetricBand,
)

/**
 * Thresholds used to classify raw telemetry values into [MetricBand]s (task 10/11, unchanged by
 * task 13's live-data wiring). Kept as a top-level object (rather than inlined at each call site)
 * so the rail and [ShelfStatsTab] share exactly one set of numbers — no risk of the two views
 * drifting to different thresholds. Temps: elevated >= 55C / critical >= 65C, matching the stats
 * mockup's own "Temp alert - Pulse sliver above 65C" copy. Load (RAM%; CPU load % was removed per
 * the toggle-revamp spec): elevated >= 75% / critical >= 90%.
 */
object MetricThresholds {
    const val TEMP_ELEVATED_AT_C = 55.0f
    const val TEMP_CRITICAL_AT_C = 65.0f
    const val LOAD_ELEVATED_AT_PCT = 75.0f
    const val LOAD_CRITICAL_AT_PCT = 90.0f
}

/**
 * Classifies a nullable temp/load [value] into a [TelemetryReading], per [MetricThresholds]. A
 * null [value] (source unavailable this poll) always classifies as [MetricBand.Normal] — see
 * [TelemetryReading]'s doc comment on why the band is a don't-care in that case.
 */
internal fun telemetryReadingFor(value: Float?, elevatedAt: Float, criticalAt: Float): TelemetryReading =
    if (value == null) {
        TelemetryReading(null, MetricBand.Normal)
    } else {
        TelemetryReading(value, metricBandFor(value, elevatedAt, criticalAt))
    }

/** Formats a nullable telemetry [value] for display, rendering "n/a" when the source is unavailable. */
internal fun formatTelemetryValue(value: Float?, decimals: Int = 1): String =
    if (value == null) "n/a" else "%.${decimals}f".format(value)

/**
 * One full poll's worth of telemetry, already shaped for direct consumption by [ShelfTelemetryRail]
 * and [ShelfStatsTab] (task 13) — the live-data successor to task 10's `PlaceholderTelemetry`
 * object. Built once per recomposition via [shelfTelemetryFrom] from the two independent live
 * sources (`TelemetrySampler.snapshots` and `FpsEstimator.fpsEstimate`) so the rail and the Stats
 * tab always agree on the same numbers for the same underlying poll, exactly like
 * `PlaceholderTelemetry` did for static data.
 */
data class ShelfTelemetry(
    val fps: TelemetryReading,
    val cpuTempC: TelemetryReading,
    val gpuTempC: TelemetryReading,
    val battTempC: TelemetryReading,
    val ramUsedPct: TelemetryReading,
    val ramUsedGb: Float,
    val ramTotalGb: Float,
    /** Android's thermal headroom as a percent, banded by this tablet's own percent lines. */
    val heatPct: TelemetryReading = TelemetryReading(null, MetricBand.Normal),
    /** Plain label for Android's thermal status, for example "Normal". Null if unavailable. */
    val heatLabel: String? = null,
    /** True when the CPU and GPU temps cannot be read; the Heat row shows only then. */
    val showHeat: Boolean = false,
) {
    companion object {
        /** All-zero/n-a telemetry shown before the first live sample has arrived. */
        val EMPTY = ShelfTelemetry(
            fps = TelemetryReading(0f, MetricBand.Normal),
            cpuTempC = TelemetryReading(null, MetricBand.Normal),
            gpuTempC = TelemetryReading(null, MetricBand.Normal),
            battTempC = TelemetryReading(0f, MetricBand.Normal),
            ramUsedPct = TelemetryReading(0f, MetricBand.Normal),
            ramUsedGb = 0f,
            ramTotalGb = 0f,
        )
    }
}

private const val BYTES_PER_GB = 1024f * 1024f * 1024f

/**
 * Pure mapping from the two live telemetry sources into one [ShelfTelemetry] snapshot, applying
 * [MetricThresholds] classification to every temp/load reading. Kept free of any Compose/Android
 * dependency (plain data classes/floats in, plain data class out) so it's unit-testable on the JVM
 * — see `ShelfTelemetryTest`.
 *
 * ## FPS: intentionally never classified into Elevated/Critical
 *
 * Unlike temps and CPU/RAM load, no FPS elevated/critical thresholds are documented anywhere in
 * this project's spec/plan/CONTEXT.md, nor does `Settings` define one (task 14, temp alerts, is
 * explicitly temp-only). Task 10's own placeholder FPS reading was likewise always `MetricBand
 * .Normal` regardless of value. Rather than inventing an undocumented FPS threshold, FPS stays
 * pinned to [MetricBand.Normal] here too — a genuine "low/janky FPS" visual treatment is not in
 * this task's scope and would need its own spec decision first.
 */
fun shelfTelemetryFrom(
    snapshot: TelemetrySnapshot,
    fpsEstimate: Float,
): ShelfTelemetry = ShelfTelemetry(
    fps = TelemetryReading(fpsEstimate, MetricBand.Normal),
    cpuTempC = telemetryReadingFor(snapshot.cpuTempCelsius, MetricThresholds.TEMP_ELEVATED_AT_C, MetricThresholds.TEMP_CRITICAL_AT_C),
    gpuTempC = telemetryReadingFor(snapshot.gpuTempCelsius, MetricThresholds.TEMP_ELEVATED_AT_C, MetricThresholds.TEMP_CRITICAL_AT_C),
    battTempC = telemetryReadingFor(snapshot.batteryTempCelsius, MetricThresholds.TEMP_ELEVATED_AT_C, MetricThresholds.TEMP_CRITICAL_AT_C),
    ramUsedPct = telemetryReadingFor(snapshot.ramPercent, MetricThresholds.LOAD_ELEVATED_AT_PCT, MetricThresholds.LOAD_CRITICAL_AT_PCT),
    ramUsedGb = snapshot.ramUsedBytes / BYTES_PER_GB,
    ramTotalGb = snapshot.ramTotalBytes / BYTES_PER_GB,
    // Amber from where "Some slowdown" starts on this tablet, rose from where "Heavy slowdown" starts.
    heatPct = telemetryReadingFor(
        snapshot.heatPercent,
        snapshot.heatStartPercents.getOrElse(1) { 80f },
        snapshot.heatStartPercents.getOrElse(2) { 100f },
    ),
    heatLabel = snapshot.heatLabel,
    showHeat = snapshot.chipTempsBlocked,
)

/** Heat percent for display: "42%", or "n/a" when unavailable. */
internal fun formatHeatPercent(percent: Float?): String =
    if (percent == null) "n/a" else "${percent.roundToInt()}%"

/** Heat bar fill: 100% (heavy slowdown) fills the bar. */
internal fun heatFraction(percent: Float?): Float = if (percent == null) 0f else (percent / 100f).coerceIn(0f, 1f)

/**
 * The persistent vertical telemetry rail (task 10 layout; task 13 wires live data) — CONTEXT.md's
 * "vertical strip down the drawer's game-facing edge showing at-a-glance metrics ... always
 * visible while the drawer is open regardless of active tab". Matches
 * `drawer-stats-mockup.html`/`drawer-open-mockup.html`'s shared `.rail` markup: FPS micro-bar, a
 * divider, then CPU/GPU/Batt temp micro-bars followed directly by the RAM micro-bar (grouped with
 * the temps, no divider). The old MEM% ring/dial was retired in favor of a band-colored RAM
 * micro-bar so every rail cell renders the same way (CPU load % was removed earlier per the
 * toggle-revamp spec — see [TelemetrySnapshot]'s doc comment).
 *
 * This composable is placed by the caller ([ShelfPanel]) on whichever physical edge of the panel
 * faces the game — see [ShelfPanel]'s doc comment for that edge-resolution logic; this composable
 * itself has no opinion on dock side, it just renders top-to-bottom.
 *
 * @param telemetry the live snapshot to render, recomposed automatically whenever the caller's
 *   collected `StateFlow` state changes (see [ShelfPanel]'s doc comment on where collection
 *   happens).
 */
@Composable
fun ShelfTelemetryRail(
    telemetry: ShelfTelemetry,
    modifier: Modifier = Modifier,
    temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
) {
    Column(
        modifier = modifier
            .width(RAIL_WIDTH_DP)
            .fillMaxHeight()
            // Opaque DrawerPanel, matching ShelfPanel.kt's FrostedSurface fill exactly, so the
            // rail renders as the same flat #A6A9BA shade as the main column with no visible
            // seam (see that call site's doc comment).
            .background(DrawerPanel)
            .padding(horizontal = 6.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        RailMicroBarCell(
            label = "FPS",
            valueText = formatTelemetryValue(telemetry.fps.value, decimals = 1),
            reading = telemetry.fps,
            fraction = fpsFraction(telemetry.fps.value),
        )
        if (telemetry.showHeat) {
            RailMicroBarCell(
                label = "HEAT",
                valueText = formatHeatPercent(telemetry.heatPct.value),
                reading = telemetry.heatPct,
                fraction = heatFraction(telemetry.heatPct.value),
            )
        }
        RailDivider()
        RailMicroBarCell(
            label = "CPU",
            valueText = formatTemperature(telemetry.cpuTempC.value, temperatureUnit, decimals = 1, unitLetter = true),
            reading = telemetry.cpuTempC,
            fraction = tempFraction(telemetry.cpuTempC.value),
        )
        RailMicroBarCell(
            label = "GPU",
            valueText = formatTemperature(telemetry.gpuTempC.value, temperatureUnit, decimals = 1, unitLetter = true),
            reading = telemetry.gpuTempC,
            fraction = tempFraction(telemetry.gpuTempC.value),
        )
        RailMicroBarCell(
            label = "BATT",
            valueText = formatTemperature(telemetry.battTempC.value, temperatureUnit, decimals = 1, unitLetter = true),
            reading = telemetry.battTempC,
            fraction = tempFraction(telemetry.battTempC.value),
        )
        RailMicroBarCell(
            label = "RAM",
            valueText = "${(telemetry.ramUsedPct.value ?: 0f).toInt()}%",
            reading = telemetry.ramUsedPct,
            fraction = (telemetry.ramUsedPct.value ?: 0f) / 100f,
        )
    }
}

/**
 * Maps a nullable temp reading (0-100C-ish) to a 0f..1f micro-bar/bar fill fraction for display
 * purposes only. Null (source unavailable) renders as an empty bar (0f), consistent with
 * [formatTelemetryValue]'s "n/a" text rather than implying a real (and misleadingly low) reading.
 * Shared with [ShelfStatsTab] so the rail's micro-bars and the Stats tab's full bars agree on the
 * same fill proportion for the same underlying value.
 */
internal fun tempFraction(celsius: Float?): Float = if (celsius == null) 0f else (celsius / 100f).coerceIn(0f, 1f)

/**
 * Maps a nullable FPS reading to a 0f..1f micro-bar fill fraction, against a 60fps reference
 * ceiling (matching the mockup's own `59.8 -> ~0.96` fraction, i.e. `fps/62.5`, chosen so a
 * healthy ~60fps reading nearly fills the bar without clipping at exactly 60). Null (no estimate
 * yet, e.g. before the first `FpsEstimator` window has elapsed) renders as an empty bar, same
 * convention as [tempFraction].
 */
internal fun fpsFraction(fps: Float?): Float = if (fps == null) 0f else (fps / 62.5f).coerceIn(0f, 1f)

@Composable
private fun RailDivider() {
    Box(
        modifier = Modifier
            .width(34.dp)
            .height(1.dp)
            .background(DrawerDivider.copy(alpha = 0.7f)),
    )
}

@Composable
private fun RailMicroBarCell(
    label: String,
    valueText: String,
    reading: TelemetryReading,
    fraction: Float,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, style = MonoLabel, color = Ink, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(
            text = valueText,
            style = MetricValueCompact,
            color = reading.band.color(),
            textAlign = TextAlign.Center,
        )
        MicroBar(fraction = fraction, color = reading.band.color())
    }
}

@Composable
private fun MicroBar(fraction: Float, color: Color) {
    Box(
        modifier = Modifier
            .width(40.dp)
            .height(3.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(DrawerDivider.copy(alpha = 0.5f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(40.dp * fraction.coerceIn(0f, 1f))
                .background(color),
        )
    }
}
