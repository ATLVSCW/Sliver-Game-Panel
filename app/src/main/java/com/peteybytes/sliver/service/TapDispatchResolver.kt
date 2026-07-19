package com.peteybytes.sliver.service

import com.peteybytes.sliver.data.model.Placement
import com.peteybytes.sliver.data.model.Target
import com.peteybytes.sliver.overlay.PlacementEditorMath

/**
 * Pure, Android-framework-free tap-dispatch decision + coordinate math (task P5), extracted out of
 * [SliverAccessibilityService] for exactly the same reason as [KeyCaptureResolver] /
 * [ForegroundTransitionResolver] / [com.peteybytes.sliver.overlay.PlacementEditorMath]: this is the
 * small, easy-to-get-wrong "should we tap, and where" logic that is worth unit-testing on the plain
 * JVM without a device. The real dispatch (`AccessibilityService.dispatchGesture`, the
 * `GestureDescription`/`Path` construction, the flash-window rendering) is framework-only glue that
 * lives in the service/`OverlayService` and cannot be meaningfully unit-tested here.
 *
 * ## The orientation safety check (the in-scope half of P6)
 *
 * [KeyCaptureResolver] reports a `firedTarget` whenever a binding's full keycode set completes,
 * **orientation-independently** (see its doc comment — consumption must not depend on placement).
 * P5 owns the safety check its doc comment defers: before dispatching a tap, look up the *current*
 * orientation's [Placement] via [placementForOrientation]; a `null` result means "this target has no
 * placement for the orientation the device is in right now", and P5's correct in-scope behavior is
 * to **not dispatch a tap** (there is no real point to tap). Task P6 will attach a "remap for this
 * orientation" hint to that same null case; this task only needs the not-misfire half.
 */
object TapDispatchResolver {

    /**
     * The [Placement] to tap for [target] given the device's current orientation, or `null` if that
     * orientation has no placement (the "suspended" case — do not dispatch; P6 will hint). Mirrors
     * the exact portrait/landscape slot convention of [Target].
     */
    fun placementForOrientation(target: Target, isLandscape: Boolean): Placement? =
        if (isLandscape) target.landscape else target.portrait

    /**
     * Converts a normalized [placement] into an absolute-screen-pixel tap point + flash radius,
     * reusing [PlacementEditorMath.denormalize]/[PlacementEditorMath.denormalizeRadius] — the exact
     * inverse of the `normalize`/`normalizeRadius` math P3's editor used when the placement was
     * *saved*, so a tap lands precisely where the circle was drawn. Radius is denormalized against
     * the smaller screen dimension, matching [Placement.radius]'s convention.
     */
    fun tapPointPx(placement: Placement, screenWidthPx: Float, screenHeightPx: Float): TapPoint {
        val minScreenDimPx = minOf(screenWidthPx, screenHeightPx)
        return TapPoint(
            xPx = PlacementEditorMath.denormalize(placement.centerX, screenWidthPx),
            yPx = PlacementEditorMath.denormalize(placement.centerY, screenHeightPx),
            radiusPx = PlacementEditorMath.denormalizeRadius(placement.radius, minScreenDimPx),
        )
    }
}

/**
 * An absolute-screen-pixel tap location + radius resolved from a normalized [Placement]. [xPx]/[yPx]
 * is the point handed to `dispatchGesture`'s `Path.moveTo`; [radiusPx] sizes the confirmation flash.
 */
data class TapPoint(
    val xPx: Float,
    val yPx: Float,
    val radiusPx: Float,
)
