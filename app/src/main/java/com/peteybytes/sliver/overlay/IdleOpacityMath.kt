package com.peteybytes.sliver.overlay

/**
 * Pure, Android-framework-free stepper math for task 21's "opacity when idle" control
 * (`Settings.opacityWhenIdle`, read by `SliverCollapsed`/`OverlayService.addSliverWindow` to dim
 * the collapsed sliver once it settles idle — see `SliverCollapsed`'s "Idle dim-down" doc section).
 * Extracted as its own pure object rather than inlined in the Stats tab composable so the
 * clamp/step arithmetic is unit-testable on the JVM, matching this codebase's established
 * `TempAlertMath`/`SliverDragMath`/`ShelfDragMath` pattern of separating pure decision/stepper
 * logic from the Compose control that drives it.
 *
 * Range comes from `spec.md`'s own example for this setting ("An 'opacity when idle' setting
 * (e.g. 100%→30%) shall..."): 100% is the no-dim default (`Settings.opacityWhenIdle`'s own
 * `1.0f` default), 30% is the spec's named floor, so [MIN_OPACITY]/[MAX_OPACITY] use exactly that
 * range rather than an arbitrary one. [STEP] (10%) matches the mockup-style round-number stepping
 * `TempAlertMath.THRESHOLD_STEP_C` already established for the temp-alert threshold stepper.
 */
object IdleOpacityMath {

    /** Lower bound for the user-adjustable idle-opacity stepper, per spec.md's "100%→30%" example. */
    const val MIN_OPACITY = 0.3f

    /** Upper bound — fully opaque, `Settings.opacityWhenIdle`'s own default (no dimming at all). */
    const val MAX_OPACITY = 1.0f

    /** Step size per stepper tap (10 percentage points). */
    const val STEP = 0.1f

    /**
     * Next opacity value after tapping the stepper [deltaSteps] times (positive = "+", negative =
     * "−"), clamped to [MIN_OPACITY]..[MAX_OPACITY] so repeated taps can't drive the setting past
     * either end. Rounded to the nearest [STEP] to avoid float-accumulation drift (e.g.
     * 0.30000001f) across repeated taps.
     */
    fun nextOpacity(current: Float, deltaSteps: Int): Float {
        val stepped = current + deltaSteps * STEP
        val rounded = Math.round(stepped / STEP) * STEP
        return rounded.coerceIn(MIN_OPACITY, MAX_OPACITY)
    }
}
