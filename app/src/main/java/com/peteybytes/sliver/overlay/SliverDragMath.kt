package com.peteybytes.sliver.overlay

import com.peteybytes.sliver.data.model.DockSide
import kotlin.math.roundToInt

/**
 * Pure, framework-free math for the two sliver drag gestures (task 8):
 *  - plain vertical drag -> reposition along the docked edge
 *  - long-press-then-horizontal-drag -> switch docked edge (left <-> right)
 *
 * Extracted out of `SliverCollapsed`/`OverlayService` for the same reason as
 * `SliverWindowLayout`: this is exactly the kind of small, easy-to-get-wrong arithmetic worth
 * unit-testing on the plain JVM without a device (clamping, threshold crossing).
 */
object SliverDragMath {

    /**
     * Given the current normalized vertical offset ([currentOffset], 0f..1f), a raw drag delta in
     * px ([deltaPx]), and the usable vertical travel range in px ([travelRangePx] = screen height
     * minus hit-zone height, i.e. the same "usable vertical range" documented on
     * `Settings.sliverOffsetPortrait`), returns the new normalized offset clamped to [0f, 1f].
     *
     * [travelRangePx] <= 0 (a screen shorter than the hit zone, or not-yet-measured) is treated as
     * "no travel possible" and returns [currentOffset] unchanged rather than dividing by zero.
     */
    fun nextOffset(currentOffset: Float, deltaPx: Float, travelRangePx: Float): Float {
        if (travelRangePx <= 0f) return currentOffset.coerceIn(0f, 1f)
        val deltaNormalized = deltaPx / travelRangePx
        return (currentOffset + deltaNormalized).coerceIn(0f, 1f)
    }

    /**
     * Converts a normalized offset (0f..1f) into a `WindowManager.LayoutParams`-style pixel `y`
     * value for a window whose gravity already includes `Gravity.TOP` (not `CENTER_VERTICAL`) on
     * the vertical axis, so `y` is a plain top-anchored offset in px: `0` = top of the usable
     * range, [travelRangePx] = bottom. This is the counterpart to [nextOffset] — the service uses
     * this to build the live `updateViewLayout` params while a drag is in progress.
     */
    fun offsetToYPx(offset: Float, travelRangePx: Float): Int =
        (offset.coerceIn(0f, 1f) * travelRangePx.coerceAtLeast(0f)).roundToInt()

    /**
     * Long-press-drag edge-switch threshold: has a long-press-drag moved far enough horizontally,
     * *toward the opposite edge*, to count as "switch docked edge" rather than an accidental
     * wobble during a long-press?
     *
     * Threshold chosen: **cumulative horizontal drag distance (in dp) >= 1/3 of the screen
     * width**, in the direction away from the current [currentSide]. A fraction of screen width
     * (rather than a fixed dp constant) scales sensibly across phone/tablet form factors — this
     * app targets tablets (per CONTEXT.md) where a fixed 48dp-style constant would be a tiny
     * fraction of the drag needed to feel intentional, while 1/3 of the width is a deliberate,
     * hard-to-trigger-by-accident gesture but still comfortably reachable within one drag on a
     * tablet-sized screen (10"+ tablet ~ 800-1000dp wide in landscape/portrait long axis -> 260-
     * 330dp of travel, well within a natural thumb/finger drag).
     *
     * Sign convention: positive [cumulativeDeltaDp] means the finger moved rightward (toward
     * `DockSide.RIGHT`) since the long-press began; negative means leftward. Only movement *away*
     * from [currentSide] counts toward crossing the threshold — a right-docked sliver dragged
     * further right doesn't switch anything (there's nowhere further right to go).
     */
    fun crossedEdgeSwitchThreshold(
        currentSide: DockSide,
        cumulativeDeltaDp: Float,
        screenWidthDp: Float,
    ): Boolean {
        if (screenWidthDp <= 0f) return false
        val threshold = screenWidthDp / 3f
        return when (currentSide) {
            DockSide.RIGHT -> cumulativeDeltaDp <= -threshold
            DockSide.LEFT -> cumulativeDeltaDp >= threshold
        }
    }

    /** The edge a long-press-drag should switch to, given it already [crossedEdgeSwitchThreshold]. */
    fun oppositeSide(side: DockSide): DockSide = when (side) {
        DockSide.LEFT -> DockSide.RIGHT
        DockSide.RIGHT -> DockSide.LEFT
    }
}
