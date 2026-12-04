package com.sliver.gamepanel.data.model

import kotlinx.serialization.Serializable

/**
 * Which screen edge the collapsed sliver docks to.
 * Canonical default per CONTEXT.md: right edge, vertically centered.
 */
@Serializable
enum class DockSide {
    LEFT,
    RIGHT,
}

/**
 * Visual style of the collapsed sliver.
 * THIN_LINE: default, ~2-3dp x ~75dp lit seam, no text.
 * INFO_STYLE: optional wider (~24dp) style showing temp + FPS digits. Off by default.
 */
@Serializable
enum class SliverStyle {
    THIN_LINE,
    INFO_STYLE,
}

/**
 * Sizing mode for the open shelf/drawer panel (~260-300dp wide).
 */
@Serializable
enum class ShelfSizingMode {
    FULL_HEIGHT,
    CONTENT_HEIGHT,
}

/**
 * Which shelf tab was last active, so re-opening the drawer remembers it.
 */
@Serializable
enum class ShelfTab {
    STATS,
    MAPPING,
}

/**
 * Unit temperatures are displayed in. Celsius is stored/canonical everywhere in the app; this only
 * governs how temps are rendered (converted at the render site via `overlay/TemperatureFormat.kt`).
 * Defaults to CELSIUS.
 */
@Serializable
enum class TemperatureUnit {
    CELSIUS,
    FAHRENHEIT,
}

/**
 * Manual override for thermal-zone auto-pick (task 11 territory). This task only persists the
 * user's picks; the auto-pick/probe logic lives in a later task's ThermalZones.kt.
 *
 * Values are plain thermal-zone identifiers (e.g. "/sys/class/thermal/thermal_zone5" or a zone
 * "type" name), null meaning "use auto-pick".
 */
@Serializable
data class ThermalZoneSelection(
    val cpuZone: String? = null,
    val gpuZone: String? = null,
)

/**
 * Top-level user settings, persisted via [com.sliver.gamepanel.data.SettingsRepository].
 * Every field has a sensible default so a freshly-constructed instance is already valid.
 */
@Serializable
data class Settings(
    val dockSide: DockSide = DockSide.RIGHT,
    val sliverStyle: SliverStyle = SliverStyle.THIN_LINE,
    val opacityWhenIdle: Float = 1.0f,
    val shelfSizingMode: ShelfSizingMode = ShelfSizingMode.FULL_HEIGHT,
    val lastTab: ShelfTab = ShelfTab.STATS,
    val tempAlertEnabled: Boolean = false,
    val tempAlertThresholdCelsius: Float = 45.0f,
    /**
     * Heat part of the temp alert: pulse the sliver when Android's thermal headroom reaches this
     * percent (100 = where heavy slowdown starts). Shares the on/off switch with the degrees part.
     * An existing `settings.json` without this field decodes to the default.
     */
    val heatAlertThresholdPercent: Float = 100.0f,
    val thermalZoneSelection: ThermalZoneSelection = ThermalZoneSelection(),
    /**
     * Display unit for temperatures. Celsius is always the stored/canonical value throughout the
     * app; this preference is applied only at render time (see `overlay/TemperatureFormat.kt`).
     * Defaults to [TemperatureUnit.CELSIUS]; an existing `settings.json` without this field decodes
     * cleanly to the default.
     */
    val temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
    /**
     * Master on/off switch for the Mapping feature (task P2), per spec.md's "mapping on/off
     * toggle" — a single switch enabling/disabling the *active* [ProfilesState] profile's
     * mappings without erasing anything (AC12). Deliberately lives here, not on [ProfilesState]:
     * task P1's `ProfilesState` doc comment explicitly reserved this field for P2 ("the toggle
     * itself is a separate `Settings` field added by task P2, not stored here"), since the toggle
     * is a single global on/off, not per-profile data, and `Settings`/`ProfilesState` are already
     * split into separate DataStore files by write-cadence/ownership (see
     * `SettingsRepository`'s class doc comment) — the toggle is a `Settings`-shaped concern (a
     * user preference toggled from the Mapping tab), not profile *content*.
     *
     * Defaults to `false`: on first run there is nothing mapped yet (the seeded `ProfilesState`
     * default profile has no targets), so there is nothing useful to enable.
     *
     * As of task P2, this boolean only persists; it does not yet gate any real key-consuming
     * behavior, since neither the capture layer (P4, `SliverAccessibilityService`) nor tap
     * dispatch (P5) exist yet to be gated.
     */
    val mappingEnabled: Boolean = false,
    /**
     * Whether a tap dispatched by a bound controller press (task P5) shows a brief spectral-violet
     * confirmation flash at the tapped on-screen point.
     *
     * **Defaults to `false`.** The flash is fully built and wired, but is disabled by default and
     * has no UI to enable it — the user opted not to see it. Kept as a settable flag (rather than
     * deleting the flash code) so it can be re-enabled in a future build by flipping this default or
     * adding a UI toggle, with no other code change.
     *
     * Only governs the *visual* flash: the tap itself (the actual `dispatchGesture`) always fires on
     * a bound press regardless of this flag — turning the flash off makes bound presses silent, not
     * inert. Gated at emit time in `SliverAccessibilityService` (it only emits the flash event when
     * this is on), so `OverlayService`'s flash renderer stays a dumb "event in, flash out" consumer.
     */
    val confirmationFlashEnabled: Boolean = false,
    /**
     * Whether the placement editor lets the user resize a target's circle radius — the pinch gesture
     * and the selected circle's +/- stepper.
     *
     * **Defaults to `true`.** The resize functionality is fully built and enabled by default
     * and has a UI to enable it: a target's dispatched tap always fires at the circle's *center*
     * regardless of radius (radius only sizes the confirmation flash), so resizing has functional
     * effect on aim. Kept as a settable flag (rather than deleting the resize code) so it can be
     * disabled in a future build if needed.
     *
     * When `false`, the editor hides the selected circle's stepper and the pinch gesture is a no-op;
     * freshly added circles keep the default radius. Dragging, selection, and label editing are
     * unaffected, and any stored radius still round-trips.
     */
    val tapRadiusResizable: Boolean = true,
    /**
     * Vertical position of the collapsed sliver along its docked edge, persisted **per
     * orientation** (task 8) since portrait and landscape screens have different usable heights
     * and a single shared value would put the sliver in the wrong place after a rotation.
     *
     * Normalized 0f..1f, where 0f = top of the usable vertical range, 1f = bottom, and 0.5f =
     * vertically centered (the CONTEXT.md canonical default). "Usable vertical range" is the
     * screen height minus the hit-zone height (see `overlay/SliverWindowLayout.kt`), so 1f never
     * pushes the hit zone off-screen. Normalized (not raw dp) so the position is
     * resolution/density independent and survives a display-metrics change sanely.
     */
    val sliverOffsetPortrait: Float = 0.5f,
    val sliverOffsetLandscape: Float = 0.5f,
    /**
     * Whether the sliver overlay should currently be showing, per the toggle-revamp's sole
     * activation mechanism: [com.sliver.gamepanel.tile.SliverTileService]. Written on every tile
     * tap alongside its existing [com.sliver.gamepanel.service.OverlayServiceState.isRunning]-
     * driven start/stop of [com.sliver.gamepanel.service.OverlayService] (which remains the
     * live/in-memory source of truth for the running overlay itself while the process is alive —
     * this field exists purely so a reboot-resume receiver has something durable to read, since
     * `isRunning` is an in-memory `StateFlow` that dies with the process).
     *
     * Defaults to `false`: on first run/install nothing has ever been toggled on yet.
     */
    val sliverEnabled: Boolean = false,
)
