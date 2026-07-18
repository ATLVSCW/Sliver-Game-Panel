package com.peteybytes.sliver.overlay

import android.view.Gravity
import com.peteybytes.sliver.data.model.DockSide
import com.peteybytes.sliver.data.model.SliverStyle

/**
 * Pure, framework-light layout math for the collapsed-sliver overlay window. Extracted out of
 * [com.peteybytes.sliver.service.OverlayService] so the "given dock side + style, what size and
 * gravity should the WindowManager window have" decision is unit-testable on the JVM without a
 * device (the actual `WindowManager.LayoutParams` construction that consumes these values still
 * lives in the service, since that type is Android-only).
 *
 * All dimensions are in **dp**; the service converts to px via the display density before building
 * `LayoutParams`. Sizing is driven by the hit zone (the invisible grab target), which is
 * intentionally larger than the drawn line so the near-invisible thin sliver stays easy to grab —
 * see CONTEXT.md "Hit zone (~24 dp x ~120 dp)".
 */
object SliverWindowLayout {

    /** Visible thin lit line width, per CONTEXT.md (~2-3 dp). */
    const val THIN_LINE_WIDTH_DP = 3

    /** Visible thin lit line height, per CONTEXT.md (~75 dp). */
    const val LINE_HEIGHT_DP = 75

    /** Info-style visible element width (~24 dp), showing temp + FPS digits. */
    const val INFO_STYLE_WIDTH_DP = 24

    /** Invisible hit-zone width — the grab target, wider than the line so it's easy to hit. */
    const val HIT_ZONE_WIDTH_DP = 24

    /** Invisible hit-zone height — taller than the line so it's easy to grab (~120 dp). */
    const val HIT_ZONE_HEIGHT_DP = 120

    /**
     * The overlay window's content size in dp. The window wraps the hit zone (which is at least as
     * large as the visible content in both axes), never fullscreen. Width is the max of the hit
     * zone and the visible style's width so the info-style digits are never clipped.
     */
    fun windowSizeDp(style: SliverStyle): SizeDp {
        val visibleWidth = when (style) {
            SliverStyle.THIN_LINE -> THIN_LINE_WIDTH_DP
            SliverStyle.INFO_STYLE -> INFO_STYLE_WIDTH_DP
        }
        val width = maxOf(HIT_ZONE_WIDTH_DP, visibleWidth)
        val height = maxOf(HIT_ZONE_HEIGHT_DP, LINE_HEIGHT_DP)
        return SizeDp(width, height)
    }

    /**
     * Gravity for the window: vertically centered on the docked edge. RIGHT dock -> right edge,
     * LEFT dock -> left edge (both `CENTER_VERTICAL`). Canonical default is RIGHT per CONTEXT.md.
     */
    fun gravity(dockSide: DockSide): Int {
        val horizontal = when (dockSide) {
            DockSide.RIGHT -> Gravity.END
            DockSide.LEFT -> Gravity.START
        }
        return horizontal or Gravity.CENTER_VERTICAL
    }

    data class SizeDp(val widthDp: Int, val heightDp: Int)
}
