package com.sliver.gamepanel.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sliver.gamepanel.data.model.DockSide
import com.sliver.gamepanel.data.model.ProfilesState
import com.sliver.gamepanel.data.model.ShelfSizingMode
import com.sliver.gamepanel.data.model.ShelfTab
import com.sliver.gamepanel.data.model.SliverStyle
import com.sliver.gamepanel.data.model.TemperatureUnit
import com.sliver.gamepanel.ui.theme.FrostedCornerRadius
import com.sliver.gamepanel.ui.theme.DrawerDivider
import com.sliver.gamepanel.ui.theme.DrawerPanel
import com.sliver.gamepanel.ui.theme.FrostedSurface
import com.sliver.gamepanel.ui.theme.Ink
import com.sliver.gamepanel.ui.theme.InkFaint
import com.sliver.gamepanel.ui.theme.MonoLabel
import com.sliver.gamepanel.ui.theme.SansHeading
import com.sliver.gamepanel.ui.theme.Spectral
import com.sliver.gamepanel.ui.theme.SpectralSoft
import com.sliver.gamepanel.ui.theme.VioletRich
import kotlin.math.abs

/**
 * Panel width for the shelf/drawer, per CONTEXT.md's "~260-300 dp wide". **280 dp** was chosen as
 * the midpoint of that documented range. The mockup (`drawer-open-mockup.html`'s `.drawer{width:
 * 330px}`) is *not* used directly: that `330px` lives inside a CSS mockup whose whole `.tablet`
 * frame is itself scaled to `min(96vw, 980px)` to represent a 12.4" tablet in a browser — it's a
 * proportion of a scaled illustration, not a literal dp value, and it falls outside CONTEXT.md's
 * own explicit "~260-300 dp" spec range. 280dp is therefore treated as authoritative here.
 */
const val SHELF_PANEL_WIDTH_DP = 280

/**
 * Fallback threshold shown before the caller's first live `Settings` read completes, matching
 * `Settings.tempAlertThresholdCelsius`'s own default value (task 3) so a not-yet-collected default
 * never visually disagrees with the persisted one.
 */
private const val DEFAULT_TEMP_ALERT_THRESHOLD_C = 45.0f

/**
 * The shelf/drawer shell (task 10): frosted panel containing the always-visible telemetry rail on
 * the game-facing edge, a header (emulator name), a Stats/Mapping tab bar, and the active tab's
 * content. Task 9 built the open/close drag mechanics around a placeholder body; this replaces
 * that placeholder with the real shell per `drawer-open-mockup.html`/`drawer-stats-mockup.html`.
 *
 * ## Rail edge placement
 *
 * Both mockups place `.rail` as the **first flex child** of `.drawer`, i.e. on the panel's left
 * edge, while `.drawer` itself is always docked to the tablet's *right* edge (`.drawer{right:0}`)
 * in both mockup files — there is no mockup showing a left-docked drawer to compare against. Per
 * CONTEXT.md, the rail sits on the drawer's "game-facing (left) edge". Read literally against
 * dock-side logic: when the sliver/shelf is **RIGHT**-docked, the panel's left edge is the
 * game-facing edge (game content is to the panel's left) — rail on the left, matching the mockup
 * exactly. When **LEFT**-docked, the panel's *right* edge faces the game (game content is to the
 * panel's right) — so the rail is placed on the panel's right edge to preserve "rail faces the
 * game" as the invariant, mirroring [dockSide] the same way the hairline divider already mirrors
 * (see the previous placeholder's divider-alignment logic, which this supersedes with the rail
 * itself now serving that same game-facing-edge role).
 *
 * @param dockSide which edge the sliver/shelf is docked to; resolves which physical edge of the
 *   panel is game-facing (see doc comment above) — rail, and the game-facing hairline seam, are
 *   placed there.
 * @param emulatorLabel human-readable name of the current foreground emulator/app for the header,
 *   already resolved by the caller (see `OverlayService`'s `PackageManager.loadLabel` resolution)
 *   with its own fallback applied — this composable does no resolution itself.
 * @param initialTab tab selected when this panel is first composed, read from
 *   `Settings.lastTab` by the caller so re-opening the drawer remembers the last-active tab.
 * @param onTabSelected invoked once per user tab switch (not on initial composition) so the caller
 *   can persist the new selection via `SettingsRepository.updateSettings`.
 * @param revealFraction 0f..1f live reveal progress used only for the panel's own alpha fade as it
 *   slides in — the actual sliding/positioning of the panel is done by physically moving the
 *   window (`WindowManager.updateViewLayout`), matching the sliver's task-8 "move the window, not
 *   an internal offset" approach.
 * @param onPushBackDrag invoked repeatedly during a drag on the panel body with the cumulative
 *   horizontal px delta since the drag started (positive = moving toward the docked edge, i.e.
 *   closing direction).
 * @param onPushBackDragEnd invoked once when the push-back drag gesture ends (finger lifted).
 * @param telemetry the live telemetry snapshot (task 13) to render in both the always-visible rail
 *   and the Stats tab — built by the caller ([service.OverlayService]) via [shelfTelemetryFrom] from
 *   its own collected `TelemetrySampler.snapshots`/`FpsEstimator.fpsEstimate` state, so this
 *   composable itself does no `StateFlow` collection; it only re-renders when the caller's already-
 *   collected Compose state changes and passes a new value down, matching this project's existing
 *   `collectAsState`-at-the-call-site pattern (e.g. this same [service.OverlayService]'s
 *   `TelemetrySampler.snapshots`).
 * @param tempAlertEnabled current `Settings.tempAlertEnabled`, live-collected by the caller (task
 *   14) — rendered by the Stats tab's "Temp alert" toggle row.
 * @param tempAlertThresholdCelsius current `Settings.tempAlertThresholdCelsius`, same live-collected
 *   sourcing as [tempAlertEnabled].
 * @param onTempAlertEnabledChange invoked once per toggle tap on the Stats tab's alert row; the
 *   caller persists via `SettingsRepository.updateSettings`.
 * @param onTempAlertThresholdChange invoked once per stepper tap with the new threshold value
 *   (already computed/clamped by [TempAlertMath.nextThresholdCelsius]); the caller persists the
 *   same way as [onTempAlertEnabledChange].
 * @param temperatureUnit task 2: current `Settings.temperatureUnit`, live-collected by the caller
 *   the same way [tempAlertEnabled] is. Threaded to the telemetry rail's temp cells and the Stats
 *   tab's temp rows + temp-alert display, which convert the Celsius-stored values for display only
 *   (bands/thresholds stay entirely in Celsius) — see [ShelfTelemetryRail]/[ShelfStatsTab].
 * @param profilesState task P2: live `ProfilesState` (task P1's persistence model), collected by
 *   the caller the same way [telemetry]/[tempAlertEnabled] are — see [ShelfMappingTab]'s matching
 *   parameter doc comment. Drives the Mapping tab's profile selector and active-profile targets
 *   list.
 * @param mappingEnabled task P2: current `Settings.mappingEnabled`, rendered by the Mapping tab's
 *   on/off toggle.
 * @param onMappingEnabledChange task P2: invoked once per Mapping-tab toggle tap; the caller
 *   persists via `SettingsRepository.updateSettings`.
 * @param onKeyAdapterClick task P2: invoked on the Mapping tab's "Key adapter" tap — a stub hook
 *   point for task P3's placement editor, not a working navigation yet (see [ShelfMappingTab]'s
 *   top doc comment for the full scope-boundary note).
 * @param onSwitchProfile task P2: invoked with a profile id when the user picks a different
 *   profile from the Mapping tab's switch dialog; the caller persists via
 *   `SettingsRepository.setActiveProfile`.
 * @param onCreateProfile task P2: invoked with an already-validated, trimmed name when the user
 *   confirms "+ New profile"; the caller persists via `SettingsRepository.addProfile`.
 * @param onRenameActiveProfile task P2: invoked with an already-validated, trimmed new name when
 *   the user confirms renaming the active profile; the caller persists via
 *   `SettingsRepository.renameProfile`.
 * @param onDeleteActiveProfile invoked when the user confirms deleting the active profile in the
 *   Mapping tab's confirmation modal; the caller persists via `SettingsRepository.deleteProfile`.
 * @param onTextInputVisibilityChange forwarded straight through to [ShelfMappingTab] — see its
 *   matching parameter doc comment for the shelf-window-focusability fix this drives.
 * @param isLandscape task P6 (AC13): the device's current orientation, read once by the caller at
 *   shelf-open time (see `OverlayService.addShelfWindow`'s matching doc comment for why a read-once
 *   value — not a live Compose-recomposed one — is the right sourcing here). Threaded straight
 *   through to [ShelfMappingTab] so its targets list can mark a target "suspended" via
 *   `service.TapDispatchResolver.placementForOrientation` when it has no placement for this
 *   orientation, per AC13's "remap for this orientation" hint.
 * @param sliverStyle task 21: current `Settings.sliverStyle`, rendered by the Stats tab's Display
 *   section "Info style" toggle — see [ShelfStatsTab]'s matching parameter doc comment.
 * @param onSliverStyleChange task 21: invoked once per toggle tap; the caller persists via
 *   `SettingsRepository.updateSettings`.
 * @param opacityWhenIdle task 21: current `Settings.opacityWhenIdle`, rendered by the Stats tab's
 *   "Idle opacity" stepper.
 * @param onOpacityWhenIdleChange task 21: invoked once per stepper tap with the new (already-
 *   clamped) value; the caller persists the same way as [onSliverStyleChange].
 * @param shelfSizingMode task 21: current `Settings.shelfSizingMode`, rendered by the Stats tab's
 *   "Full-height shelf" toggle.
 * @param onShelfSizingModeChange task 21: invoked once per toggle tap; see [ShelfStatsTab]'s
 *   matching parameter doc comment for why this applies on the next drawer open, not live.
 */
@Composable
fun ShelfPanel(
    dockSide: DockSide,
    modifier: Modifier = Modifier,
    emulatorLabel: String = "Emulator",
    initialTab: ShelfTab = ShelfTab.STATS,
    onTabSelected: (ShelfTab) -> Unit = {},
    revealFraction: Float = 1f,
    onPushBackDrag: (cumulativeDeltaPx: Float) -> Unit = {},
    onPushBackDragEnd: () -> Unit = {},
    onTapOnPanel: () -> Unit = {},
    telemetry: ShelfTelemetry = ShelfTelemetry.EMPTY,
    tempAlertEnabled: Boolean = false,
    tempAlertThresholdCelsius: Float = DEFAULT_TEMP_ALERT_THRESHOLD_C,
    onTempAlertEnabledChange: (Boolean) -> Unit = {},
    onTempAlertThresholdChange: (Float) -> Unit = {},
    heatAlertThresholdPercent: Float = TempAlertMath.DEFAULT_HEAT_THRESHOLD_PCT,
    onHeatAlertThresholdChange: (Float) -> Unit = {},
    temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
    profilesState: ProfilesState = ProfilesState(),
    mappingEnabled: Boolean = false,
    onMappingEnabledChange: (Boolean) -> Unit = {},
    tapFlashEnabled: Boolean = false,
    onTapFlashEnabledChange: (Boolean) -> Unit = {},
    onKeyAdapterClick: () -> Unit = {},
    onSwitchProfile: (String) -> Unit = {},
    onCreateProfile: (String) -> Unit = {},
    onRenameActiveProfile: (String) -> Unit = {},
    onDeleteActiveProfile: () -> Unit = {},
    onTextInputVisibilityChange: (Boolean) -> Unit = {},
    isLandscape: Boolean = false,
    sliverStyle: SliverStyle = SliverStyle.THIN_LINE,
    onSliverStyleChange: (SliverStyle) -> Unit = {},
    opacityWhenIdle: Float = 1.0f,
    onOpacityWhenIdleChange: (Float) -> Unit = {},
    shelfSizingMode: ShelfSizingMode = ShelfSizingMode.FULL_HEIGHT,
    onShelfSizingModeChange: (ShelfSizingMode) -> Unit = {},
) {
    val currentOnPushBackDrag = rememberUpdatedState(onPushBackDrag)
    val currentOnPushBackDragEnd = rememberUpdatedState(onPushBackDragEnd)
    val currentOnTapOnPanel = rememberUpdatedState(onTapOnPanel)
    val currentOnTabSelected = rememberUpdatedState(onTabSelected)

    var selectedTab by remember { mutableStateOf(initialTab) }

    FrostedSurface(
        modifier = modifier
            .width(SHELF_PANEL_WIDTH_DP.dp)
            .fillMaxHeight()
            .alpha(revealFraction.coerceIn(0f, 1f))
            .pointerInput(Unit) {
                shelfPushBackGestureDetector(
                    onDrag = { d -> currentOnPushBackDrag.value(d) },
                    onDragEnd = { currentOnPushBackDragEnd.value() },
                    onTap = { currentOnTapOnPanel.value() },
                )
            },
        // Explicit DrawerPanel fill on both gradient stops (rather than the default
        // SilverHi/Silver two-stop gradient) so the rail and main column render as one flat
        // #A6A9BA shade with no visible seam between them, per the toggle-revamp spec's
        // "Open-drawer greys". Opaque (no alpha) so it matches exactly, without any
        // alpha-compositing drift, the rail's own DrawerPanel overlay painted on top of it (see
        // ShelfTelemetryRail.kt).
        fillTopLeft = DrawerPanel,
        fillBottomRight = DrawerPanel,
    ) {
        // Clip the contents to the drawer's rounded shape. The rail paints its own flat fill, so
        // without this its square corners covered the drawer's rounded corners on that side.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(FrostedCornerRadius)),
        ) {
            // Game-facing hairline seam, matching the mockup's `.drawer::before` spectral divider.
            // Placed on whichever edge faces the game (opposite the dock side) — see doc comment.
            val seamAlignment = when (dockSide) {
                DockSide.RIGHT -> Alignment.CenterStart
                DockSide.LEFT -> Alignment.CenterEnd
            }
            Box(
                modifier = Modifier
                    .align(seamAlignment)
                    .fillMaxHeight()
                    .width(2.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Spectral,
                                SpectralSoft,
                                Spectral,
                                Color.Transparent,
                            ),
                        ),
                    ),
            )

            // Rail + main column ordering mirrors dockSide, per doc comment: rail always renders
            // on the game-facing edge (opposite the dock side).
            val railFirst = dockSide == DockSide.RIGHT
            Row(modifier = Modifier.fillMaxSize()) {
                if (railFirst) {
                    ShelfTelemetryRail(telemetry = telemetry, temperatureUnit = temperatureUnit)
                    RailSeparator()
                }
                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    ShelfHeader(emulatorLabel = emulatorLabel)
                    ShelfTabBar(
                        selected = selectedTab,
                        onSelect = { tab ->
                            if (tab != selectedTab) {
                                selectedTab = tab
                                currentOnTabSelected.value(tab)
                            }
                        },
                    )
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when (selectedTab) {
                            ShelfTab.STATS -> ShelfStatsTab(
                                telemetry = telemetry,
                                tempAlertEnabled = tempAlertEnabled,
                                tempAlertThresholdCelsius = tempAlertThresholdCelsius,
                                onTempAlertEnabledChange = onTempAlertEnabledChange,
                                onTempAlertThresholdChange = onTempAlertThresholdChange,
                                heatAlertThresholdPercent = heatAlertThresholdPercent,
                                onHeatAlertThresholdChange = onHeatAlertThresholdChange,
                                temperatureUnit = temperatureUnit,
                                sliverStyle = sliverStyle,
                                onSliverStyleChange = onSliverStyleChange,
                                opacityWhenIdle = opacityWhenIdle,
                                onOpacityWhenIdleChange = onOpacityWhenIdleChange,
                                shelfSizingMode = shelfSizingMode,
                                onShelfSizingModeChange = onShelfSizingModeChange,
                                modifier = Modifier.fillMaxSize(),
                            )
                            ShelfTab.MAPPING -> ShelfMappingTab(
                                profilesState = profilesState,
                                mappingEnabled = mappingEnabled,
                                onMappingEnabledChange = onMappingEnabledChange,
                                tapFlashEnabled = tapFlashEnabled,
                                onTapFlashEnabledChange = onTapFlashEnabledChange,
                                onKeyAdapterClick = onKeyAdapterClick,
                                onSwitchProfile = onSwitchProfile,
                                onCreateProfile = onCreateProfile,
                                onRenameActiveProfile = onRenameActiveProfile,
                                onDeleteActiveProfile = onDeleteActiveProfile,
                                onTextInputVisibilityChange = onTextInputVisibilityChange,
                                isLandscape = isLandscape,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
                if (!railFirst) {
                    RailSeparator()
                    ShelfTelemetryRail(telemetry = telemetry, temperatureUnit = temperatureUnit)
                }
            }
        }
    }
}

@Composable
private fun RailSeparator() {
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .width(1.dp)
            .background(DrawerDivider),
    )
}

/**
 * Header row: just the static "Sliver" label ([emulatorLabel]) — matches `.head{display:flex;...}` /
 * `.head h1`, plus the `.rule` divider beneath it.
 */
@Composable
private fun ShelfHeader(emulatorLabel: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 15.dp, end = 15.dp, top = 15.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = emulatorLabel,
                style = SansHeading,
                color = Ink,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp)
                .height(1.dp)
                .background(DrawerDivider.copy(alpha = 0.7f)),
        )
    }
}

/**
 * Stats/Mapping tab selector, matching `.tabs{display:flex;gap:6px;...border-radius:10px}` with
 * the selected tab using the spectral-violet gradient (`.tabs .on`) per CONTEXT.md's "idle =
 * silver, alive = violet" rule for selected/active chrome.
 */
@Composable
private fun ShelfTabBar(selected: ShelfTab, onSelect: (ShelfTab) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .padding(top = 11.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(DrawerDivider.copy(alpha = 0.28f))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ShelfTabChip(
            label = "Stats",
            isSelected = selected == ShelfTab.STATS,
            onClick = { onSelect(ShelfTab.STATS) },
            modifier = Modifier.weight(1f),
        )
        ShelfTabChip(
            label = "Mapping",
            isSelected = selected == ShelfTab.MAPPING,
            onClick = { onSelect(ShelfTab.MAPPING) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ShelfTabChip(label: String, isSelected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val background = if (isSelected) {
        Modifier.background(
            Brush.linearGradient(colors = listOf(VioletRich, Spectral)),
            RoundedCornerShape(7.dp),
        )
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(7.dp))
            .then(background)
            .pointerInput(onClick) {
                awaitEachGesture {
                    awaitFirstDown()
                    val up = waitForUpOrCancellation()
                    if (up != null) onClick()
                }
            }
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label.uppercase(),
            style = MonoLabel.copy(fontSize = 10.5.sp, lineHeight = 14.sp),
            color = if (isSelected) Color.White else InkFaint,
        )
    }
}

/**
 * Push-back-to-close drag detector for the open panel's own body (see [ShelfPanel]'s doc comment
 * on drag-surface choice). Deliberately simpler than [SliverCollapsed]'s three-way
 * tap/drag/long-press disambiguation: the panel only needs two outcomes — a plain tap (passthrough
 * to tab/content taps via nested `pointerInput` regions consuming first) or a horizontal drag
 * (push-back-to-close), no long-press mode.
 */
private suspend fun PointerInputScope.shelfPushBackGestureDetector(
    onDrag: (cumulativeDeltaPx: Float) -> Unit,
    onDragEnd: () -> Unit,
    onTap: () -> Unit,
) {
    awaitEachGesture {
        val down = awaitFirstDown()
        val touchSlop = viewConfiguration.touchSlop
        var dragging = false
        var cumulativeDeltaPx = 0f

        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                if (dragging) onDragEnd() else onTap()
                break
            }
            val dragAmount = change.positionChange()
            val totalDelta = change.position - down.position
            if (!dragging && (abs(totalDelta.x) > touchSlop || abs(totalDelta.y) > touchSlop)) {
                dragging = true
            }
            if (dragging && dragAmount.x != 0f) {
                cumulativeDeltaPx += dragAmount.x
                onDrag(cumulativeDeltaPx)
                change.consume()
            }
        }
    }
}
