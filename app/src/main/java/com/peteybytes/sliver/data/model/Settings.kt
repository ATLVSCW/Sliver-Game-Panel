package com.peteybytes.sliver.data.model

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
 * Top-level user settings, persisted via [com.peteybytes.sliver.data.SettingsRepository].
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
    val thermalZoneSelection: ThermalZoneSelection = ThermalZoneSelection(),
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
)
