package com.peteybytes.sliver.overlay

import kotlin.math.hypot

/**
 * Pure, framework-free math for the placement editor (task P3): the arithmetic behind
 * finger-placing a circle, pinch/stepper resizing it, the "move here to delete" hit-test, dragging
 * the floating mapping toolbar, and converting between on-screen pixels and the normalized
 * per-orientation coordinates persisted in [com.peteybytes.sliver.data.model.Placement].
 *
 * Extracted out of `PlacementEditor`/`PlacementEditorController`/`OverlayService` for exactly the
 * same reason as [SliverDragMath]/[ShelfDragMath]/[SliverWindowLayout]: this is small,
 * easy-to-get-wrong arithmetic (clamping, distance, normalization, point-in-rect) that is worth
 * unit-testing on the plain JVM without a device. Nothing here references Android or Compose types
 * — callers convert dp<->px and hand in plain floats.
 *
 * ## Coordinate conventions (must match [com.peteybytes.sliver.data.model.Placement])
 *  - A circle's **center** is stored normalized as a fraction of the screen dimension on each axis
 *    (`centerX` = px / screenWidthPx, `centerY` = px / screenHeightPx), matching the 0f..1f
 *    convention `Settings.sliverOffsetPortrait`/`Placement.centerX` already use.
 *  - A circle's **radius** is normalized against the **smaller** screen dimension
 *    (`radius = radiusPx / min(screenWidthPx, screenHeightPx)`), so a circle keeps a sensible visual
 *    size independent of which axis the screen is longer on, per `Placement.radius`'s doc comment
 *    ("normalized against the smaller screen dimension").
 */
object PlacementEditorMath {

    /**
     * Radius bounds in dp. A circle small enough to be a precise tap target but never so tiny it
     * can't be grabbed, nor so large it swamps the game. Callers convert to px via density before
     * clamping. Mockup circles are ~38-52 css-px; these bounds bracket that comfortably.
     */
    const val MIN_RADIUS_DP = 16f
    const val MAX_RADIUS_DP = 100f

    /** Default radius (dp) for a freshly added circle, before the user resizes it. */
    const val DEFAULT_RADIUS_DP = 28f

    /** Radius change (dp) per stepper +/- tap — a deliberate, visible increment. */
    const val STEP_RADIUS_DP = 4f

    /** Clamps a radius in px to the [MIN_RADIUS_DP, MAX_RADIUS_DP] range (both handed in already px). */
    fun clampRadiusPx(radiusPx: Float, minRadiusPx: Float, maxRadiusPx: Float): Float =
        radiusPx.coerceIn(minRadiusPx, maxRadiusPx)

    /**
     * New radius after a pinch: the previous radius scaled by [zoomFactor] (the ratio of the current
     * two-pointer distance to the previous one, >1 spread apart / <1 pinch together), clamped to the
     * radius bounds. A [zoomFactor] of exactly 0 or negative (degenerate/zero previous distance) is
     * treated as "no change".
     */
    fun pinchScaledRadiusPx(
        currentRadiusPx: Float,
        zoomFactor: Float,
        minRadiusPx: Float,
        maxRadiusPx: Float,
    ): Float {
        if (zoomFactor <= 0f) return clampRadiusPx(currentRadiusPx, minRadiusPx, maxRadiusPx)
        return clampRadiusPx(currentRadiusPx * zoomFactor, minRadiusPx, maxRadiusPx)
    }

    /** New radius after a stepper tap: current radius plus [stepPx] (may be negative), clamped. */
    fun steppedRadiusPx(
        currentRadiusPx: Float,
        stepPx: Float,
        minRadiusPx: Float,
        maxRadiusPx: Float,
    ): Float = clampRadiusPx(currentRadiusPx + stepPx, minRadiusPx, maxRadiusPx)

    /** Euclidean distance between two points in px — used to measure pinch spread. */
    fun distance(ax: Float, ay: Float, bx: Float, by: Float): Float = hypot(bx - ax, by - ay)

    /**
     * Clamps a coordinate (px) to `[0, screenDimPx]` so a dragged circle center can reach the very
     * edge but never leave the screen. [screenDimPx] <= 0 (not-yet-measured) returns 0.
     */
    fun clampCenter(px: Float, screenDimPx: Float): Float =
        if (screenDimPx <= 0f) 0f else px.coerceIn(0f, screenDimPx)

    /**
     * Point-in-rectangle test for the "move here to delete" drop zone (spec: "move here to
     * delete"): is a circle's current center px within the delete-zone rect (all px, in the same
     * top-left-origin screen space)? Inclusive on all edges. Used on finger-lift to decide whether
     * releasing the circle over the zone deletes it.
     */
    fun isInDeleteZone(
        centerXPx: Float,
        centerYPx: Float,
        zoneLeftPx: Float,
        zoneTopPx: Float,
        zoneRightPx: Float,
        zoneBottomPx: Float,
    ): Boolean = centerXPx in zoneLeftPx..zoneRightPx && centerYPx in zoneTopPx..zoneBottomPx

    // ---- normalization <-> px (for persistence) --------------------------------------------------

    /**
     * Normalizes a center-axis px value into a 0f..1f fraction of [screenDimPx]. [screenDimPx] <= 0
     * degrades to `0.5f` (centered) rather than dividing by zero. Result is clamped to [0f, 1f].
     */
    fun normalize(px: Float, screenDimPx: Float): Float =
        if (screenDimPx <= 0f) 0.5f else (px / screenDimPx).coerceIn(0f, 1f)

    /** Inverse of [normalize]: a 0f..1f fraction back to a px value on a [screenDimPx]-long axis. */
    fun denormalize(norm: Float, screenDimPx: Float): Float =
        norm.coerceIn(0f, 1f) * screenDimPx.coerceAtLeast(0f)

    /**
     * Normalizes a radius in px against the smaller screen dimension (see this object's doc
     * comment). [minScreenDimPx] <= 0 degrades to `0f`.
     */
    fun normalizeRadius(radiusPx: Float, minScreenDimPx: Float): Float =
        if (minScreenDimPx <= 0f) 0f else (radiusPx / minScreenDimPx).coerceAtLeast(0f)

    /** Inverse of [normalizeRadius]: a normalized radius back to px against the smaller screen dim. */
    fun denormalizeRadius(radiusNorm: Float, minScreenDimPx: Float): Float =
        radiusNorm.coerceAtLeast(0f) * minScreenDimPx.coerceAtLeast(0f)

    // ---- toolbar drag ---------------------------------------------------------------------------

    /**
     * Clamps a toolbar top-left coordinate (px) on one axis so the whole toolbar stays on screen:
     * `[0, screenDimPx - toolbarSizePx]`. If the toolbar is wider/taller than the screen (or the
     * screen isn't measured yet) the clamp collapses to `0` rather than producing a negative upper
     * bound.
     */
    fun clampToolbarOffset(px: Float, toolbarSizePx: Float, screenDimPx: Float): Float {
        val upper = (screenDimPx - toolbarSizePx).coerceAtLeast(0f)
        return px.coerceIn(0f, upper)
    }
}
