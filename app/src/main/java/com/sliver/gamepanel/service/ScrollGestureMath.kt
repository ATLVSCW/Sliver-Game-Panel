package com.sliver.gamepanel.service

import com.sliver.gamepanel.data.model.ScrollSettings
import com.sliver.gamepanel.data.model.TargetAction

/**
 * Pure math for special scroll buttons: where the finger swipe starts and ends, and how long it
 * takes. Kept free of Android classes so it can be unit-tested on the JVM.
 *
 * A scroll is a slow, straight, vertical swipe through the button's spot, followed by a short pause
 * with the finger still down (see [END_PAUSE_MS]). The pause makes the app see the finger stop
 * before it lifts, so the page does not keep sliding (fling) after the swipe.
 *
 * "Scroll down" moves further down the page, so the finger moves up the screen. "Scroll up" is the
 * reverse.
 */
object ScrollGestureMath {

    /** How long the finger stays still at the end of each swipe, so the page stops instead of flinging. */
    const val END_PAUSE_MS = 120L

    /** Shortest swipe time, so even the fastest speed is a swipe and not a flick. */
    const val MIN_SWIPE_MS = 120L

    /** Keep the swipe this far from the top and bottom edges (fraction of the screen height). */
    const val EDGE_MARGIN_FRACTION = 0.04f

    /**
     * Glide speed for each Speed level 1..5, in screen heights per second. Level 1 is a slow, gentle
     * read-along pace; level 5 is still a smooth swipe.
     */
    private val SCREENS_PER_SECOND = floatArrayOf(0.15f, 0.25f, 0.4f, 0.6f, 0.9f)

    data class SwipeLine(
        val startYPx: Float,
        val endYPx: Float,
        val durationMs: Long,
    )

    /**
     * The swipe for one press of a scroll button at [centerYPx].
     *
     * The swipe is centered on the button's spot and is [distancePercent] of the screen height long.
     * If that would run past the screen's top or bottom margin, it is shifted to fit; if it is longer
     * than the space between the margins, it is shortened to fit.
     */
    fun swipeLine(
        action: TargetAction,
        centerYPx: Float,
        screenHeightPx: Float,
        distancePercent: Int,
        speed: Int,
    ): SwipeLine {
        val margin = screenHeightPx * EDGE_MARGIN_FRACTION
        val usable = (screenHeightPx - 2f * margin).coerceAtLeast(1f)
        val pct = distancePercent.coerceIn(ScrollSettings.MIN_DISTANCE_PERCENT, ScrollSettings.MAX_DISTANCE_PERCENT)
        val length = (screenHeightPx * pct / 100f).coerceAtMost(usable)

        var top = centerYPx - length / 2f
        var bottom = centerYPx + length / 2f
        if (top < margin) {
            bottom += margin - top
            top = margin
        }
        if (bottom > screenHeightPx - margin) {
            top -= bottom - (screenHeightPx - margin)
            bottom = screenHeightPx - margin
        }

        // Scroll down = finger moves up the screen (bottom to top). Scroll up = top to bottom.
        val (start, end) = if (action == TargetAction.SCROLL_UP) top to bottom else bottom to top
        return SwipeLine(startYPx = start, endYPx = end, durationMs = durationMs(length, screenHeightPx, speed))
    }

    /** Time for a swipe of [lengthPx] at Speed level [speed]. */
    fun durationMs(lengthPx: Float, screenHeightPx: Float, speed: Int): Long {
        val level = speed.coerceIn(ScrollSettings.MIN_SPEED, ScrollSettings.MAX_SPEED)
        val pxPerSecond = screenHeightPx * SCREENS_PER_SECOND[level - 1]
        if (pxPerSecond <= 0f) return MIN_SWIPE_MS
        return (lengthPx / pxPerSecond * 1000f).toLong().coerceAtLeast(MIN_SWIPE_MS)
    }
}
