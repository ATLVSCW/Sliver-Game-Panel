package com.sliver.gamepanel.overlay

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.SystemClock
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sliver.gamepanel.data.model.ShelfSizingMode
import com.sliver.gamepanel.data.model.SliverStyle
import com.sliver.gamepanel.data.model.TemperatureUnit
import com.sliver.gamepanel.service.ControllerTestLog
import com.sliver.gamepanel.service.ControllerTestRecorder
import kotlinx.coroutines.delay
import com.sliver.gamepanel.ui.theme.DrawerDivider
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.sliver.gamepanel.ui.theme.Ink
import com.sliver.gamepanel.ui.theme.InkFaint
import com.sliver.gamepanel.ui.theme.MetricHero
import com.sliver.gamepanel.ui.theme.MetricValue
import com.sliver.gamepanel.ui.theme.MonoCaption
import com.sliver.gamepanel.ui.theme.MonoLabel
import com.sliver.gamepanel.ui.theme.Seam
import com.sliver.gamepanel.ui.theme.Spectral
import com.sliver.gamepanel.ui.theme.color

// Label and caption sizes for this tab: a little larger than the drawer's compact defaults, for
// easier reading. The cards also run closer to the edges to make room.
private val StatLabel = MonoLabel.copy(fontSize = 10.5.sp, lineHeight = 14.sp)
private val StatCaption = MonoCaption.copy(fontSize = 10.sp, lineHeight = 13.sp)

/**
 * The Stats tab's body (task 10 layout; task 13 wires live data; task 14 wires the alert row): the
 * full labeled-bar version of the rail's metrics, per `drawer-stats-mockup.html`'s `.body` (FPS
 * hero row + `.stat` rows for CPU/GPU/Batt temp, RAM, then the `.row-alert` temp-alert toggle — CPU
 * load % was removed per the toggle-revamp spec; CPU *temp* is unaffected). Consumes the same
 * [ShelfTelemetry] snapshot as [ShelfTelemetryRail] (built once by the caller via
 * [shelfTelemetryFrom]) so the rail and this tab never show two different readings for the same
 * underlying metric.
 *
 * **Temp-alert row (task 14):** task 10 deliberately left the mockup's `.row-alert` ("Temp alert ·
 * Pulse sliver above 65 °C") out of this tab, since task 10's scope was layout/placeholder-values
 * only, not a control that looks wired-up but does nothing when tapped. This task builds the real
 * thing: a toggle ([ShelfSwitch]) bound to [tempAlertEnabled], plus a +/- stepper
 * ([TempAlertThresholdStepper], shown only while enabled) bound to [tempAlertThresholdCelsius] via
 * [TempAlertMath.nextThresholdCelsius]. The mockup itself has no stepper (it's a static screenshot
 * with the threshold baked into copy text) — a stepper was added here because this Stats tab is the
 * *only* surface in the app where this setting can be changed at all (no separate settings screen
 * exists), so a display-only value would leave the setting effectively unreachable.
 *
 * @param telemetry the live snapshot to render (see [ShelfTelemetryRail]'s matching doc comment).
 * @param tempAlertEnabled current `Settings.tempAlertEnabled`.
 * @param tempAlertThresholdCelsius current `Settings.tempAlertThresholdCelsius`.
 * @param onTempAlertEnabledChange invoked on toggle tap; caller persists via `SettingsRepository`.
 * @param onTempAlertThresholdChange invoked on stepper tap with the new (already-clamped) value.
 *
 * **Display section (task 21):** three more spec-mandated settings — `Settings.sliverStyle`,
 * `Settings.opacityWhenIdle`, `Settings.shelfSizingMode` — had a working data model and
 * reader-side rendering (tasks 7/8/10) but no UI control to actually change them (review Finding
 * 4). This is the only reachable settings surface in the app (same reasoning as the temp-alert row
 * above and [ShelfMappingTab]'s mapping toggle), so a "Display" section was added here, following
 * the exact same toggle/[ShelfSwitch]/stepper patterns already established by [TempAlertRow]/
 * [TempAlertThresholdStepper].
 *
 * @param sliverStyle current `Settings.sliverStyle`.
 * @param onSliverStyleChange invoked on toggle tap with the new style; caller persists via
 *   `SettingsRepository.updateSettings`.
 * @param opacityWhenIdle current `Settings.opacityWhenIdle`.
 * @param onOpacityWhenIdleChange invoked on stepper tap with the new (already-clamped) value.
 * @param shelfSizingMode current `Settings.shelfSizingMode`.
 * @param onShelfSizingModeChange invoked on toggle tap with the new mode; the caller (
 *   `OverlayService.addShelfWindow`) reads this setting once per drawer-open (see that method's
 *   doc comment), so a change made while the drawer is already open takes effect the *next* time
 *   it's opened, not mid-session — matching this app's existing "no live window resize" pattern
 *   for window-level sizing decisions (dock side is the only exception, and that one has its own
 *   dedicated live-drag mechanism).
 */
@Composable
fun ShelfStatsTab(
    telemetry: ShelfTelemetry,
    modifier: Modifier = Modifier,
    tempAlertEnabled: Boolean = false,
    tempAlertThresholdCelsius: Float = 45.0f,
    onTempAlertEnabledChange: (Boolean) -> Unit = {},
    onTempAlertThresholdChange: (Float) -> Unit = {},
    heatAlertThresholdPercent: Float = TempAlertMath.DEFAULT_HEAT_THRESHOLD_PCT,
    onHeatAlertThresholdChange: (Float) -> Unit = {},
    temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
    sliverStyle: SliverStyle = SliverStyle.THIN_LINE,
    onSliverStyleChange: (SliverStyle) -> Unit = {},
    opacityWhenIdle: Float = 1.0f,
    onOpacityWhenIdleChange: (Float) -> Unit = {},
    shelfSizingMode: ShelfSizingMode = ShelfSizingMode.FULL_HEIGHT,
    onShelfSizingModeChange: (ShelfSizingMode) -> Unit = {},
) {
    // CPU/GPU/Battery temp rows keep their two-tone split — the numeric value in the MetricValue
    // style, the unit hanging in the faint MonoCaption style — exactly as the pre-unit
    // value("41.5") + " °C" pairing did. Only now the value is converted for display and the suffix
    // follows [temperatureUnit]. formatTemperature isn't used for the value here because it always
    // emits the degree sign, which lives in the suffix in this layout; the value must stay
    // degree-free to avoid a doubled "°". Bands/fractions stay driven by the raw Celsius readings.
    val tempUnitSuffix = if (temperatureUnit == TemperatureUnit.CELSIUS) " °C" else " °F"
    val displayTemp: (Float?) -> String = { celsius ->
        formatTelemetryValue(
            celsius?.let { if (temperatureUnit == TemperatureUnit.FAHRENHEIT) celsiusToFahrenheit(it) else it },
            decimals = 1,
        )
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 6.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        FpsHeroRow(telemetry.fps)
        if (telemetry.showHeat) {
            HeatBarRow(telemetry)
        }
        StatBarRow(
            label = "CPU temp",
            valueText = displayTemp(telemetry.cpuTempC.value),
            unitText = tempUnitSuffix,
            fraction = tempFraction(telemetry.cpuTempC.value),
            color = telemetry.cpuTempC.band.color(),
        )
        StatBarRow(
            label = "GPU temp",
            valueText = displayTemp(telemetry.gpuTempC.value),
            unitText = tempUnitSuffix,
            fraction = tempFraction(telemetry.gpuTempC.value),
            color = telemetry.gpuTempC.band.color(),
        )
        StatBarRow(
            label = "Battery temp",
            valueText = displayTemp(telemetry.battTempC.value),
            unitText = tempUnitSuffix,
            fraction = tempFraction(telemetry.battTempC.value),
            color = telemetry.battTempC.band.color(),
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
            temperatureUnit = temperatureUnit,
            onEnabledChange = onTempAlertEnabledChange,
            onThresholdChange = onTempAlertThresholdChange,
            heatThresholdPercent = heatAlertThresholdPercent,
            onHeatThresholdChange = onHeatAlertThresholdChange,
        )
        DisplaySectionLabel()
        InfoStyleRow(
            style = sliverStyle,
            onStyleChange = onSliverStyleChange,
        )
        IdleOpacityRow(
            opacity = opacityWhenIdle,
            onOpacityChange = onOpacityWhenIdleChange,
        )
        ShelfSizingRow(
            mode = shelfSizingMode,
            onModeChange = onShelfSizingModeChange,
        )
        // Testing tool: test builds only (see [ControllerTestLog]).
        val testContext = LocalContext.current
        val isTestBuild = remember {
            ControllerTestRecorder.init(testContext)
            ControllerTestLog.enabled
        }
        if (isTestBuild) ControllerTestRow()
    }
}

/**
 * Controller test: copies the running record of what the controller sent ([ControllerTestLog]) to
 * the clipboard, then clears it, so it can be pasted into a chat to find out why a controller mode
 * maps wrongly. A testing tool, kept at the very bottom.
 */
@Composable
private fun ControllerTestRow() {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    if (copied) {
        LaunchedEffect(Unit) {
            delay(1500L)
            copied = false
        }
    }
    val onCopy = {
        val text = ControllerTestLog.copyAndClear(SystemClock.uptimeMillis(), controllerTestHeader(context))
        runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Sliver controller test", text))
        }
        copied = true
    }
    ShelfCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "Controller test", style = StatLabel, color = Ink, fontWeight = FontWeight.Bold)
                Text(
                    text = "Records what the controller sends. Press the buttons, then copy and paste it into a chat. Copying clears it.",
                    style = StatCaption,
                    color = Ink,
                )
            }
            Box(
                modifier = Modifier
                    .padding(start = 8.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Seam.copy(alpha = 0.5f))
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown()
                            val up = waitForUpOrCancellation()
                            if (up != null) onCopy()
                        }
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (copied) "Copied" else "Copy",
                    style = StatLabel,
                    color = Ink,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/** The first lines of a copied controller test: which build, which tablet, which controllers. */
private fun controllerTestHeader(context: Context): String {
    val version = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: "unknown"
    return "Sliver Game Panel controller test\n" +
        "app: $version\n" +
        "tablet: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}\n" +
        ControllerTestRecorder.describeDevices()
}

/** Small section header separating the Display settings (task 21) from the metrics above. */
@Composable
private fun DisplaySectionLabel() {
    Text(text = "DISPLAY", style = StatLabel, color = Ink, fontWeight = FontWeight.Bold)
}

/**
 * "Info style" toggle (task 21): switches the collapsed sliver between [SliverStyle.THIN_LINE]
 * (default, no text) and [SliverStyle.INFO_STYLE] (~24dp wide, shows live temp + FPS digits) — see
 * `SliverWindowLayout`'s doc comment for why this never requires a window resize (both styles
 * share the same 24dp hit-zone-driven window width). Checked = [SliverStyle.INFO_STYLE].
 */
@Composable
private fun InfoStyleRow(style: SliverStyle, onStyleChange: (SliverStyle) -> Unit) {
    ShelfCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "Info style", style = StatLabel, color = Ink, fontWeight = FontWeight.Bold)
                Text(
                    text = "Show temp + FPS on the collapsed sliver",
                    style = StatCaption,
                    color = Ink,
                )
            }
            ShelfSwitch(
                checked = style == SliverStyle.INFO_STYLE,
                onCheckedChange = { checked ->
                    onStyleChange(if (checked) SliverStyle.INFO_STYLE else SliverStyle.THIN_LINE)
                },
            )
        }
    }
}

/**
 * "Idle opacity" stepper (task 21): dims the collapsed sliver to [opacity] once it settles idle
 * (see `SliverCollapsed`'s "Idle dim-down" doc section for the animation this drives). Step math is
 * [IdleOpacityMath.nextOpacity] (clamped [IdleOpacityMath.MIN_OPACITY]..[IdleOpacityMath.MAX_OPACITY]),
 * same pure-math-drives-a-stepper pattern as [TempAlertThresholdStepper]/[TempAlertMath].
 */
@Composable
private fun IdleOpacityRow(opacity: Float, onOpacityChange: (Float) -> Unit) {
    ShelfCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column {
                Text(text = "Idle opacity", style = StatLabel, color = Ink, fontWeight = FontWeight.Bold)
                Text(
                    text = "Dim to ${(opacity * 100).toInt()}% once idle",
                    style = StatCaption,
                    color = Ink,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StepperButton(
                    symbol = "−",
                    onClick = { onOpacityChange(IdleOpacityMath.nextOpacity(opacity, deltaSteps = -1)) },
                )
                Text(
                    text = "${(opacity * 100).toInt()}%",
                    style = MetricValue,
                    color = Ink,
                    modifier = Modifier.weight(1f),
                )
                StepperButton(
                    symbol = "+",
                    onClick = { onOpacityChange(IdleOpacityMath.nextOpacity(opacity, deltaSteps = 1)) },
                )
            }
        }
    }
}

/**
 * "Full-height shelf" toggle (task 21): switches the open drawer/shelf window between
 * [ShelfSizingMode.FULL_HEIGHT] (default, spans the full screen height) and
 * [ShelfSizingMode.CONTENT_HEIGHT] (sized to its content). Checked = [ShelfSizingMode.FULL_HEIGHT].
 * Per this row's own `onShelfSizingModeChange` doc comment (on [ShelfStatsTab]), the change is
 * picked up on the *next* drawer open, not applied to the currently-open window live.
 */
@Composable
private fun ShelfSizingRow(mode: ShelfSizingMode, onModeChange: (ShelfSizingMode) -> Unit) {
    ShelfCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "Full-height shelf", style = StatLabel, color = Ink, fontWeight = FontWeight.Bold)
                Text(
                    text = "Off sizes the drawer to its content · applies next open",
                    style = StatCaption,
                    color = Ink,
                )
            }
            ShelfSwitch(
                checked = mode == ShelfSizingMode.FULL_HEIGHT,
                onCheckedChange = { checked ->
                    onModeChange(if (checked) ShelfSizingMode.FULL_HEIGHT else ShelfSizingMode.CONTENT_HEIGHT)
                },
            )
        }
    }
}

@Composable
private fun FpsHeroRow(fps: TelemetryReading) {
    ShelfCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Number-first: the FPS reading is the prominent hero value, with a single compact
            // caption honestly flagging it as an estimate (a Choreographer display-smoothness
            // estimate, not the emulator's true framerate). The number leads the row so it is always
            // visible — the caption takes the remaining space and never pushes the number off-row.
            Text(text = formatTelemetryValue(fps.value, decimals = 1), style = MetricHero, color = fps.band.color())
            Text(text = "FPS · estimate", style = StatCaption, color = Ink)
        }
    }
}

/**
 * Heat card, shown under FPS only on tablets that block the CPU and GPU temps: "HEAT" on the
 * left, Android's thermal status label in the middle, the headroom percent on the right, and a bar
 * that fills at 100% (where heavy slowdown starts). See `telemetry/HeatLevel.kt`.
 */
@Composable
private fun HeatBarRow(telemetry: ShelfTelemetry) {
    val reading = telemetry.heatPct
    ShelfCard {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(text = "HEAT", style = StatLabel, color = Ink, fontWeight = FontWeight.Bold)
                Text(
                    text = telemetry.heatLabel ?: "n/a",
                    style = StatCaption,
                    color = Ink,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp),
                )
                Text(text = formatHeatPercent(reading.value), style = MetricValue, color = Ink)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(DrawerDivider.copy(alpha = 0.45f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(heatFraction(reading.value))
                        .background(reading.band.color()),
                )
            }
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
    ShelfCard {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(text = label.uppercase(), style = StatLabel, color = Ink, fontWeight = FontWeight.Bold)
                Row {
                    Text(text = valueText, style = MetricValue, color = Ink)
                    Text(text = unitText, style = StatCaption, color = Ink)
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(DrawerDivider.copy(alpha = 0.45f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(fraction.coerceIn(0f, 1f))
                        .background(color),
                )
            }
            if (note != null) {
                Text(text = note, style = StatCaption, color = Ink)
            }
        }
    }
}

/**
 * Temp-alert card (task 14), matching `drawer-stats-mockup.html`'s `.row-alert`: a label + live
 * description on the left, the on/off [ShelfSwitch] on the right, and — only while [enabled] is
 * true — a [TempAlertThresholdStepper] beneath so the threshold itself is reachable (see this file's
 * top doc comment for why a stepper was added beyond what the static mockup shows). The description
 * always reflects the *live* [thresholdCelsius] value (e.g. "Pulse sliver above 45 °C"), not the
 * mockup's hardcoded "65 °C" copy, so this row never visually disagrees with the persisted setting.
 */
@Composable
private fun TempAlertRow(
    enabled: Boolean,
    thresholdCelsius: Float,
    temperatureUnit: TemperatureUnit,
    onEnabledChange: (Boolean) -> Unit,
    onThresholdChange: (Float) -> Unit,
    heatThresholdPercent: Float,
    onHeatThresholdChange: (Float) -> Unit,
) {
    ShelfCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "Temp alert", style = StatLabel, color = Ink, fontWeight = FontWeight.Bold)
                    Text(
                        text = "Pulse sliver at ${formatTemperature(thresholdCelsius, temperatureUnit, decimals = 0, unitLetter = true)} or ${heatThresholdPercent.toInt()}% heat",
                        style = StatCaption,
                        color = Ink,
                    )
                }
                ShelfSwitch(checked = enabled, onCheckedChange = onEnabledChange)
            }
            if (enabled) {
                AlertPartLabel("Degrees")
                TempAlertThresholdStepper(
                    thresholdCelsius = thresholdCelsius,
                    temperatureUnit = temperatureUnit,
                    onThresholdChange = onThresholdChange,
                )
                AlertPartLabel("Heat")
                HeatAlertThresholdStepper(
                    thresholdPercent = heatThresholdPercent,
                    onThresholdChange = onHeatThresholdChange,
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
    temperatureUnit: TemperatureUnit,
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
            text = formatTemperature(thresholdCelsius, temperatureUnit, decimals = 0, unitLetter = true),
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
private fun AlertPartLabel(text: String) {
    Text(text = text, style = StatCaption, color = Ink, fontWeight = FontWeight.Bold)
}

/**
 * The heat part of the temp alert: a +/- stepper for the heat percent. Step math is
 * [TempAlertMath.nextHeatThresholdPercent], the same pattern as [TempAlertThresholdStepper].
 */
@Composable
private fun HeatAlertThresholdStepper(
    thresholdPercent: Float,
    onThresholdChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepperButton(
            symbol = "−",
            onClick = { onThresholdChange(TempAlertMath.nextHeatThresholdPercent(thresholdPercent, deltaSteps = -1)) },
        )
        Text(
            text = "${thresholdPercent.toInt()}%",
            style = MetricValue,
            color = Ink,
            modifier = Modifier.weight(1f),
        )
        StepperButton(
            symbol = "+",
            onClick = { onThresholdChange(TempAlertMath.nextHeatThresholdPercent(thresholdPercent, deltaSteps = 1)) },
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
        // Bigger, bold symbol so "−" and "+" are easy to see; the button itself stays 28dp.
        Text(
            text = symbol,
            style = StatLabel.copy(fontSize = 18.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
            color = Ink,
            fontWeight = FontWeight.Bold,
        )
    }
}

