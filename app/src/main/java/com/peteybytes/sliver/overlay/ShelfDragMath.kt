package com.peteybytes.sliver.overlay

/**
 * Pure, framework-free math for the drawer/shelf open-close drag gesture (task 9):
 *  - finger-tracking interactive drag-out from the sliver's hit zone (open) or from the open
 *    panel's own edge-facing drag strip (push-back-to-close) — both resolved by the same
 *    "did this drag cross the open/close threshold" decision, just evaluated against the opposite
 *    starting state.
 *
 * Extracted out of `OverlayService`/`SliverCollapsed`/`ShelfPanel` for the same reason as
 * `SliverDragMath`: this is exactly the kind of small, easy-to-get-wrong arithmetic (fraction-of-
 * width thresholds, velocity/fling detection, live-tracking clamping) worth unit-testing on the
 * plain JVM without a device.
 */
object ShelfDragMath {

    /**
     * Fraction of the panel's width a drag must cross (from fully closed) before the drawer snaps
     * open, absent a qualifying fling. Chosen per the task brief's own suggestion ("dragged past
     * ~40% of the panel width") — comfortably more than an accidental nudge, but well short of a
     * full drag-to-the-end, matching how the Odin-2-style shelf (CONTEXT.md) reads as "interactive,
     * not all-or-nothing".
     */
    const val OPEN_DISTANCE_FRACTION = 0.4f

    /**
     * Fling velocity (in px/s of horizontal motion in the opening direction) that snaps the drawer
     * open even if [OPEN_DISTANCE_FRACTION] wasn't reached — a fast flick partway across the panel
     * should still feel like "open it", the same way a fast fling opens a bottom sheet or nav
     * drawer elsewhere in Android. 1200 dp/s-equivalent-in-px is a standard-feeling "clearly a
     * flick, not a slow drag" speed (roughly the same order of magnitude as
     * `ViewConfiguration.getScaledMinimumFlingVelocity`-driven UX elsewhere on Android, without
     * requiring an Android `ViewConfiguration` instance to compute this pure function).
     */
    const val OPEN_VELOCITY_PX_PER_SEC = 1200f

    /**
     * Fraction of the panel's width a push-back-toward-the-edge drag must cross (from fully open)
     * before the drawer snaps closed. Deliberately the *complement* of [OPEN_DISTANCE_FRACTION]
     * (i.e. a drawer pushed back so only 60% remains revealed, matching "dragged back past ~40% of
     * the panel width toward the edge") — symmetric behavior for open and close reads as
     * predictable/consistent to the user.
     */
    const val CLOSE_DISTANCE_FRACTION = 0.4f

    /** Symmetric close-side fling threshold, mirroring [OPEN_VELOCITY_PX_PER_SEC]. */
    const val CLOSE_VELOCITY_PX_PER_SEC = 1200f

    /**
     * Given a live drag-out distance ([dragDistancePx], measured from the sliver's edge into the
     * screen, clamped by the caller to `[0, panelWidthPx]`) and the instantaneous horizontal
     * velocity of the gesture at release ([velocityPxPerSec], positive = still moving further into
     * the screen / further open), decide whether the drawer should snap fully **open** (true) or
     * snap back **closed** (false).
     *
     * Two independent ways to qualify as "open":
     *  1. **Distance**: `dragDistancePx / panelWidthPx >= `[OPEN_DISTANCE_FRACTION].
     *  2. **Velocity (fling)**: `velocityPxPerSec >= `[OPEN_VELOCITY_PX_PER_SEC], regardless of how
     *     far the drag got — a fast flick opens it even from a short drag.
     *
     * [panelWidthPx] <= 0 is treated as "cannot open" (returns false) rather than dividing by zero.
     */
    fun shouldSnapOpen(
        dragDistancePx: Float,
        velocityPxPerSec: Float,
        panelWidthPx: Float,
    ): Boolean {
        if (velocityPxPerSec >= OPEN_VELOCITY_PX_PER_SEC) return true
        if (panelWidthPx <= 0f) return false
        val fraction = dragDistancePx / panelWidthPx
        return fraction >= OPEN_DISTANCE_FRACTION
    }

    /**
     * Symmetric counterpart of [shouldSnapOpen] for a push-back-toward-the-edge gesture starting
     * from the **open** state. [pushBackDistancePx] is how far the drawer has been dragged back
     * toward the edge (0 = still fully open, [panelWidthPx] = dragged all the way closed).
     * [velocityPxPerSec] is positive when the drag is moving toward the edge (closing direction).
     *
     * Returns true if the drawer should snap fully **closed**, false if it should snap back to
     * fully **open** (i.e. the push-back didn't go far/fast enough to count).
     */
    fun shouldSnapClosed(
        pushBackDistancePx: Float,
        velocityPxPerSec: Float,
        panelWidthPx: Float,
    ): Boolean {
        if (velocityPxPerSec >= CLOSE_VELOCITY_PX_PER_SEC) return true
        if (panelWidthPx <= 0f) return false
        val fraction = pushBackDistancePx / panelWidthPx
        return fraction >= CLOSE_DISTANCE_FRACTION
    }

    /**
     * Live-tracking helper: clamps a raw cumulative drag-out distance in px to the valid
     * `[0, panelWidthPx]` range, so the panel's visible reveal (partial-open follow-the-finger)
     * never overshoots past fully open or fully closed while the gesture is in progress.
     */
    fun clampDragDistance(dragDistancePx: Float, panelWidthPx: Float): Float =
        dragDistancePx.coerceIn(0f, panelWidthPx.coerceAtLeast(0f))

    /**
     * Converts a live drag distance into a normalized 0f..1f reveal fraction (0 = fully closed/
     * tucked at the edge, 1 = fully open), for driving the panel's live horizontal
     * `WindowManager.updateViewLayout` position (or a Compose offset) while the user's finger is
     * still down. [panelWidthPx] <= 0 always yields 0f (nothing to reveal).
     */
    fun revealFraction(dragDistancePx: Float, panelWidthPx: Float): Float {
        if (panelWidthPx <= 0f) return 0f
        return (dragDistancePx / panelWidthPx).coerceIn(0f, 1f)
    }
}
