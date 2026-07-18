package com.peteybytes.sliver.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.border
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.peteybytes.sliver.ui.theme.Ink
import com.peteybytes.sliver.ui.theme.InkFaint
import com.peteybytes.sliver.ui.theme.MetricHero
import com.peteybytes.sliver.ui.theme.MetricValue
import com.peteybytes.sliver.ui.theme.MonoCaption
import com.peteybytes.sliver.ui.theme.MonoLabel
import com.peteybytes.sliver.ui.theme.SansBody
import com.peteybytes.sliver.ui.theme.SansSmall
import com.peteybytes.sliver.ui.theme.Seam
import com.peteybytes.sliver.ui.theme.Spectral
import com.peteybytes.sliver.ui.theme.VioletRich
import com.peteybytes.sliver.ui.theme.color

/**
 * The Stats tab's body (task 10 layout; task 13 wires live data; task 14 wires the alert row): the
 * full labeled-bar version of the rail's metrics, per `drawer-stats-mockup.html`'s `.body` (FPS
 * hero row + `.stat` rows for CPU/GPU/Batt temp, CPU load, RAM, then the `.row-alert` temp-alert
 * toggle). Consumes the same [ShelfTelemetry] snapshot as [ShelfTelemetryRail] (built once by the
 * caller via [shelfTelemetryFrom]) so the rail and this tab never show two different readings for
 * the same underlying metric.
 *
 * **Temp-alert row (task 14):** task 10 deliberately left the mockup's `.row-alert` ("Temp alert ·
 * Pulse sliver above 65 °C") out of this tab, since task 10's scope was layout/placeholder-values
 * only, not a control that looks wired-up but does nothing when tapped. This task builds the real
 * thing: a toggle ([TempAlertSwitch]) bound to [tempAlertEnabled], plus a +/- stepper
 * ([TempAlertThresholdStepper], shown only while enabled) bound to [tempAlertThresholdCelsius] via
 * [TempAlertMath.nextThresholdCelsius]. The mockup itself has no stepper (it's a static screenshot
 * with the threshold baked into copy text) — a stepper was added here because this Stats tab is the
 * *only* surface in the app where this setting can be changed at all (no separate settings screen
 * exists), so a display-only value would leave the setting effectively unreachable.
 *
 * **Clear cache row (task 15):** `drawer-open-mockup.html`'s `.big-btn` "Clear cache" element
 * (icon "⌫" + "Clear cache" title + "Opens storage · closes drawer" subtitle) literally lives in
 * that mockup's **Mapping** tab body, alongside "Key adapter" and the mapped-targets list.
 * Deliberately placed here (Stats tab) instead, not reproduced in [ShelfMappingPlaceholder]:
 * "Clear cache" (AC6) is a core v1 feature with no dependency on Mapping/Phase-2, while the Mapping
 * tab is explicitly a placeholder pending the P0 spike (task 10's own scope note) — wiring a real,
 * working action button underneath a tab whose whole content is "Mapping — Phase 2, gated behind
 * the P0 spike" text would either require partially un-stubbing that tab (out of this task's scope)
 * or ship a button no one can reach until Phase 2 ships. The Stats tab is the only currently-real,
 * currently-reachable surface, matching task 14's identical precedent (the temp-alert row was
 * likewise built into Stats rather than left where its mockup screenshot happened to show it).
 *
 * @param telemetry the live snapshot to render (see [ShelfTelemetryRail]'s matching doc comment).
 * @param tempAlertEnabled current `Settings.tempAlertEnabled`.
 * @param tempAlertThresholdCelsius current `Settings.tempAlertThresholdCelsius`.
 * @param onTempAlertEnabledChange invoked on toggle tap; caller persists via `SettingsRepository`.
 * @param onTempAlertThresholdChange invoked on stepper tap with the new (already-clamped) value.
 * @param cacheSizeText already-formatted cache-size subtitle (`CacheAssist.formatCacheSize`),
 *   resolved by the caller only when Usage Access is granted (task 15); `null` falls back to the
 *   mockup's own static subtitle copy ("Opens storage · closes drawer") — covers both "Usage
 *   Access not granted" and "no foreground package known yet" without the button itself ever being
 *   gated on either.
 * @param onClearCacheClick invoked on tap; the caller (`OverlayService`) closes the drawer and
 *   launches the `ACTION_APPLICATION_DETAILS_SETTINGS` deep-link for the current foreground app.
 */
@Composable
fun ShelfStatsTab(
    telemetry: ShelfTelemetry,
    modifier: Modifier = Modifier,
    tempAlertEnabled: Boolean = false,
    tempAlertThresholdCelsius: Float = 45.0f,
    onTempAlertEnabledChange: (Boolean) -> Unit = {},
    onTempAlertThresholdChange: (Float) -> Unit = {},
    cacheSizeText: String? = null,
    onClearCacheClick: () -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 13.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        FpsHeroRow(telemetry.fps)
        StatBarRow(
            label = "CPU temp",
            valueText = formatTelemetryValue(telemetry.cpuTempC.value, decimals = 1),
            unitText = " °C",
            fraction = tempFraction(telemetry.cpuTempC.value),
            color = telemetry.cpuTempC.band.color(),
        )
        StatBarRow(
            label = "GPU temp",
            valueText = formatTelemetryValue(telemetry.gpuTempC.value, decimals = 1),
            unitText = " °C",
            fraction = tempFraction(telemetry.gpuTempC.value),
            color = telemetry.gpuTempC.band.color(),
        )
        StatBarRow(
            label = "Battery temp",
            valueText = formatTelemetryValue(telemetry.battTempC.value, decimals = 1),
            unitText = " °C",
            fraction = tempFraction(telemetry.battTempC.value),
            color = telemetry.battTempC.band.color(),
        )
        StatBarRow(
            label = "CPU load",
            valueText = formatTelemetryValue(telemetry.cpuLoadPct.value, decimals = 0),
            unitText = " %",
            fraction = (telemetry.cpuLoadPct.value ?: 0f) / 100f,
            color = telemetry.cpuLoadPct.band.color(),
        )
        StatBarRow(
            label = "RAM",
            valueText = "%.1f".format(telemetry.ramUsedGb),
            unitText = " / ${telemetry.ramTotalGb.toInt()} GB",
            fraction = (telemetry.ramUsedPct.value ?: 0f) / 100f,
            color = telemetry.ramUsedPct.band.color(),
            note = "${(telemetry.ramUsedPct.value ?: 0f).toInt()}% used",
        )
        TempAlertRow(
            enabled = tempAlertEnabled,
            thresholdCelsius = tempAlertThresholdCelsius,
            onEnabledChange = onTempAlertEnabledChange,
            onThresholdChange = onTempAlertThresholdChange,
        )
        ClearCacheButton(cacheSizeText = cacheSizeText, onClick = onClearCacheClick)
    }
}

@Composable
private fun FpsHeroRow(fps: TelemetryReading) {
    StatCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(text = "FRAME RATE", style = MonoLabel, color = InkFaint)
                Text(text = "display-smoothness estimate", style = MonoCaption, color = InkFaint)
            }
            Text(text = formatTelemetryValue(fps.value, decimals = 1), style = MetricHero, color = fps.band.color())
        }
    }
}

@Composable
private fun StatBarRow(
    label: String,
    valueText: String,
    unitText: String,
    fraction: Float,
    color: Color,
    note: String? = null,
) {
    StatCard {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(text = label.uppercase(), style = MonoLabel, color = InkFaint)
                Row {
                    Text(text = valueText, style = MetricValue, color = Ink)
                    Text(text = unitText, style = MonoCaption, color = InkFaint)
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Seam.copy(alpha = 0.45f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(fraction.coerceIn(0f, 1f))
                        .background(color),
                )
            }
            if (note != null) {
                Text(text = note, style = MonoCaption, color = InkFaint)
            }
        }
    }
}

/**
 * Temp-alert card (task 14), matching `drawer-stats-mockup.html`'s `.row-alert`: a label + live
 * description on the left, the on/off [TempAlertSwitch] on the right, and — only while [enabled] is
 * true — a [TempAlertThresholdStepper] beneath so the threshold itself is reachable (see this file's
 * top doc comment for why a stepper was added beyond what the static mockup shows). The description
 * always reflects the *live* [thresholdCelsius] value (e.g. "Pulse sliver above 45 °C"), not the
 * mockup's hardcoded "65 °C" copy, so this row never visually disagrees with the persisted setting.
 */
@Composable
private fun TempAlertRow(
    enabled: Boolean,
    thresholdCelsius: Float,
    onEnabledChange: (Boolean) -> Unit,
    onThresholdChange: (Float) -> Unit,
) {
    StatCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "Temp alert", style = MonoLabel, color = Ink)
                    Text(
                        text = "Pulse sliver above ${thresholdCelsius.toInt()} °C",
                        style = MonoCaption,
                        color = InkFaint,
                    )
                }
                TempAlertSwitch(checked = enabled, onCheckedChange = onEnabledChange)
            }
            if (enabled) {
                TempAlertThresholdStepper(
                    thresholdCelsius = thresholdCelsius,
                    onThresholdChange = onThresholdChange,
                )
            }
        }
    }
}

/**
 * The +/- threshold stepper (task 14), shown only while the alert is enabled. Step math is
 * [TempAlertMath.nextThresholdCelsius] (clamped [TempAlertMath.MIN_THRESHOLD_C]..
 * [TempAlertMath.MAX_THRESHOLD_C]) so the same pure, unit-tested logic drives both directions —
 * this composable itself does no clamping/arithmetic of its own.
 */
@Composable
private fun TempAlertThresholdStepper(
    thresholdCelsius: Float,
    onThresholdChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepperButton(
            symbol = "−",
            onClick = { onThresholdChange(TempAlertMath.nextThresholdCelsius(thresholdCelsius, deltaSteps = -1)) },
        )
        Text(
            text = "${thresholdCelsius.toInt()} °C",
            style = MetricValue,
            color = Ink,
            modifier = Modifier.weight(1f),
        )
        StepperButton(
            symbol = "+",
            onClick = { onThresholdChange(TempAlertMath.nextThresholdCelsius(thresholdCelsius, deltaSteps = 1)) },
        )
    }
}

@Composable
private fun StepperButton(symbol: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(Seam.copy(alpha = 0.5f))
            .pointerInput(onClick) {
                awaitEachGesture {
                    awaitFirstDown()
                    val up = waitForUpOrCancellation()
                    if (up != null) onClick()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(text = symbol, style = MonoLabel, color = Ink)
    }
}

/**
 * A small on/off switch matching `drawer-stats-mockup.html`'s `.switch` (38x21dp pill, violet-rich
 * -> spectral gradient thumb-track when on, silver/seam when off, white thumb). No Material 3
 * `Switch` is used (per this project's "no Material 3 default colors" rule, task 2) — this is a
 * minimal hand-built equivalent using only existing theme tokens ([VioletRich]/[Spectral]/[Seam]),
 * matching `ShelfPanel.kt`'s `ShelfTabChip` — the same gradient-pill technique already used there
 * for "selected/on" chrome.
 */
@Composable
private fun TempAlertSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val trackModifier = if (checked) {
        Modifier.background(Brush.linearGradient(colors = listOf(VioletRich, Spectral)))
    } else {
        Modifier.background(Seam.copy(alpha = 0.5f))
    }
    Box(
        modifier = Modifier
            .width(38.dp)
            .height(21.dp)
            .clip(RoundedCornerShape(12.dp))
            .then(trackModifier)
            .pointerInput(onCheckedChange) {
                awaitEachGesture {
                    awaitFirstDown()
                    val up = waitForUpOrCancellation()
                    if (up != null) onCheckedChange(!checked)
                }
            }
            .padding(2.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .size(17.dp)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

/**
 * "Clear cache" action row (task 15), matching `drawer-open-mockup.html`'s `.big-btn` element:
 * `display:flex;gap:10px` icon-swatch + title/subtitle stack, `background:rgba(255,255,255,.55)`,
 * `border:1px solid var(--seam)`, `border-radius:12px`, `padding:10px 11px` — reproduced here as
 * `Color.White.copy(alpha = 0.55f)` / `Seam` border / `RoundedCornerShape(12.dp)` /
 * `padding(horizontal = 11.dp, vertical = 10.dp)` (all dimensionally exact). The icon swatch
 * mirrors `.big-btn .ic` (`31x31dp`, `9dp` corner radius, spectral-tinted gradient fill + 1dp
 * spectral-alpha border) with the mockup's own "⌫" glyph. Title uses [SansBody] (matching
 * `.big-btn .t b`'s `12px/600 sans`) and the subtitle uses [SansSmall] (matching `.big-btn .t
 * small`'s `9.5px sans`) — the same two type tokens `ShelfPanel.kt`'s `.row-toggle`-equivalent rows
 * already reuse elsewhere in this codebase, no new ad-hoc styles introduced.
 *
 * See [ShelfStatsTab]'s top doc comment for why this lives in the Stats tab rather than reproducing
 * the mockup's literal Mapping-tab placement, and [cacheSizeText]'s own doc comment (on the
 * [ShelfStatsTab] parameter) for the Usage-Access-gated size-display contract.
 */
@Composable
private fun ClearCacheButton(cacheSizeText: String?, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.55f))
            .border(width = 1.dp, color = Seam, shape = RoundedCornerShape(12.dp))
            .pointerInput(onClick) {
                awaitEachGesture {
                    awaitFirstDown()
                    val up = waitForUpOrCancellation()
                    if (up != null) onClick()
                }
            }
            .padding(horizontal = 11.dp, vertical = 10.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(31.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Spectral.copy(alpha = 0.16f), VioletRich.copy(alpha = 0.10f)),
                        ),
                    )
                    .border(width = 1.dp, color = Spectral.copy(alpha = 0.35f), shape = RoundedCornerShape(9.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "⌫", style = MonoLabel, color = Ink)
            }
            Column {
                Text(text = "Clear cache", style = SansBody, color = Ink)
                Text(
                    text = cacheSizeText ?: "Opens storage · closes drawer",
                    style = SansSmall,
                    color = InkFaint,
                )
            }
        }
    }
}

@Composable
private fun StatCard(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.5f))
            .border(width = 1.dp, color = Seam, shape = RoundedCornerShape(12.dp))
            .padding(horizontal = 11.dp, vertical = 9.dp),
    ) {
        content()
    }
}
