package com.sliver.gamepanel.service

import com.sliver.gamepanel.data.model.SwipeSettings

/**
 * Pure math for the Swipe left and swipe right special: where the finger starts and ends, and how
 * long the swipe takes. Kept free of Android classes so it can be unit-tested on the JVM.
 *
 * A swipe is one straight, sideways finger move through the circle's spot. "Swipe left" moves the
 * finger from right to left (what turns to the next page in most readers); "Swipe right" is the
 * reverse.
 */
object SwipeGestureMath {

    /** Keep the finger this far from the left and right edges, so Android's Back swipe never starts. */
    const val EDGE_MARGIN_DP = 48f

    /** Length of the swipe at Distance 1: a tiny nudge. */
    const val MIN_LENGTH_DP = 20f

    /** Length of the swipe at Distance 100, as a fraction of the screen width. */
    const val MAX_LENGTH_FRACTION = 0.9f

    /** Time one swipe takes for each Speed level 1..5, in ms. Level 5 is a quick flick. */
    private val DURATIONS_MS = longArrayOf(600L, 450L, 300L, 200L, 120L)

    data class SwipeLine(
        val startXPx: Float,
        val endXPx: Float,
        val durationMs: Long,
    )

    /**
     * Swipe length for a Distance level: 1 is [MIN_LENGTH_DP], 100 is [MAX_LENGTH_FRACTION] of the
     * screen width, and the levels in between are spread evenly.
     */
    fun lengthPx(distance: Int, screenWidthPx: Float, density: Float): Float {
        val level = distance.coerceIn(SwipeSettings.MIN_DISTANCE, SwipeSettings.MAX_DISTANCE)
        val minPx = MIN_LENGTH_DP * density
        val maxPx = (screenWidthPx * MAX_LENGTH_FRACTION).coerceAtLeast(minPx)
        val span = SwipeSettings.MAX_DISTANCE - SwipeSettings.MIN_DISTANCE
        return minPx + (maxPx - minPx) * (level - SwipeSettings.MIN_DISTANCE) / span
    }

    /**
     * The swipe for one press at [centerXPx].
     *
     * The swipe is centered on the circle's spot. If that would run past the left or right margin,
     * it is shifted to fit; if it is longer than the space between the margins, it is shortened.
     */
    fun swipeLine(
        toLeft: Boolean,
        centerXPx: Float,
        screenWidthPx: Float,
        distance: Int,
        speed: Int,
        density: Float,
    ): SwipeLine {
        // On a very narrow screen the margins shrink so there is always some room to swipe.
        val margin = (EDGE_MARGIN_DP * density).coerceAtMost(screenWidthPx * 0.2f)
        val usable = (screenWidthPx - 2f * margin).coerceAtLeast(1f)
        val length = lengthPx(distance, screenWidthPx, density).coerceAtMost(usable)

        var left = centerXPx - length / 2f
        var right = centerXPx + length / 2f
        if (left < margin) {
            right += margin - left
            left = margin
        }
        if (right > screenWidthPx - margin) {
            left -= right - (screenWidthPx - margin)
            right = screenWidthPx - margin
        }

        val (start, end) = if (toLeft) right to left else left to right
        return SwipeLine(startXPx = start, endXPx = end, durationMs = durationMs(speed))
    }

    /** Time for one swipe at Speed level [speed]. */
    fun durationMs(speed: Int): Long {
        val level = speed.coerceIn(SwipeSettings.MIN_SPEED, SwipeSettings.MAX_SPEED)
        return DURATIONS_MS[level - 1]
    }
}
