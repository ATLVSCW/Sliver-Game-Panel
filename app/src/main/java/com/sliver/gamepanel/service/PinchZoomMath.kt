package com.sliver.gamepanel.service

import com.sliver.gamepanel.data.model.ZoomSettings
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * Pure math for the stick mouse's pinch zoom. Free of Android classes so it can be unit-tested.
 *
 * The two fingers sit on a "rod" with the pointer between them, like a rod held in a loop. The
 * pointer is never a finger.
 *
 * 1. Each press is one pinch. Zoom in: the fingers start close and spread apart. Zoom out: the
 *    reverse. They never start or end on the same spot: apps only treat two fingers as a pinch
 *    once they are at least [minSpanPx] apart (Android's minimum scaling span), so the closest
 *    they get is that.
 * 2. The fingers never go nearer than [edgeMarginPx] to any screen edge, so a pinch can't set off
 *    Android's Back, Home, Recents, or notification swipes. A pointer closer to an edge than that
 *    is treated as if it were at the margin.
 * 3. Direction: side to side if the whole rod fits centered on the pointer (the middle, and along
 *    the top and bottom edges); otherwise up and down if that fits (along the left and right
 *    edges); otherwise, in a corner, slanted toward the middle of the screen. In the corner case
 *    the rod is pushed out toward the middle just enough to fit, so the near finger ends right at
 *    the margin and the far finger goes farther.
 * 4. Apps zoom around the point halfway between the fingers, so in a corner the zoom centers a
 *    little toward the middle of the screen, not exactly on the pointer.
 */
object PinchZoomMath {

    data class Point(val x: Float, val y: Float)

    /** Start and end spots of both fingers for one pinch. */
    data class Pinch(val aFrom: Point, val aTo: Point, val bFrom: Point, val bTo: Point)

    /** Which way the rod points, for tests and logs. */
    enum class Direction { SIDE_TO_SIDE, UP_AND_DOWN, SLANTED }

    /**
     * How much the gap between the fingers changes in one pinch, in px. Distance 1 is the smallest
     * pinch apps still notice ([minTravelPx], just past the point where small movements are
     * ignored); 100 is [MAX_TRAVEL_FRACTION] of the screen's shorter side.
     */
    fun travelPx(distance: Int, minTravelPx: Float, screenMinDimPx: Float): Float {
        val d = distance.coerceIn(ZoomSettings.MIN_DISTANCE, ZoomSettings.MAX_DISTANCE)
        val maxTravel = max(minTravelPx, screenMinDimPx * MAX_TRAVEL_FRACTION)
        val t = (d - ZoomSettings.MIN_DISTANCE).toFloat() / (ZoomSettings.MAX_DISTANCE - ZoomSettings.MIN_DISTANCE)
        return minTravelPx + (maxTravel - minTravelPx) * t
    }

    /** How long one pinch takes, from Zoom speed 1 (slowest) to 5 (fastest). */
    fun durationMs(speed: Int): Long = DURATIONS_MS[speed.coerceIn(ZoomSettings.MIN_SPEED, ZoomSettings.MAX_SPEED) - 1]

    /**
     * Works out one pinch.
     *
     * @param pointerX pointerY the pointer's tip, in screen px.
     * @param zoomIn true to spread the fingers apart, false to pinch them together.
     * @param minSpanPx the closest the fingers get (start of zoom in, end of zoom out).
     * @param travelPx how much the gap grows or shrinks (see [travelPx]).
     */
    fun pinch(
        pointerX: Float,
        pointerY: Float,
        zoomIn: Boolean,
        screenWidthPx: Float,
        screenHeightPx: Float,
        edgeMarginPx: Float,
        minSpanPx: Float,
        travelPx: Float,
    ): Pinch {
        val left = edgeMarginPx
        val top = edgeMarginPx
        val right = max(left, screenWidthPx - edgeMarginPx)
        val bottom = max(top, screenHeightPx - edgeMarginPx)
        // The rod can never be longer than the safe area's diagonal.
        val diagonal = hypot(right - left, bottom - top)
        val small = min(minSpanPx, diagonal)
        val wide = min(minSpanPx + travelPx, diagonal).coerceAtLeast(small)

        val cx = pointerX.coerceIn(left, right)
        val cy = pointerY.coerceIn(top, bottom)
        val (dirX, dirY) = when (direction(cx, cy, wide, left, top, right, bottom)) {
            Direction.SIDE_TO_SIDE -> 1f to 0f
            Direction.UP_AND_DOWN -> 0f to 1f
            Direction.SLANTED -> {
                // Toward the middle of the screen, at 45 degrees.
                val sx = sign(screenWidthPx / 2f - cx).let { if (it == 0f) 1f else it }
                val sy = sign(screenHeightPx / 2f - cy).let { if (it == 0f) 1f else it }
                val n = sqrt(2f)
                sx / n to sy / n
            }
        }

        // Slide the rod's middle along its own line just enough that both wide ends fit.
        val half = wide / 2f
        val shift = fitShift(cx, cy, dirX, dirY, half, left, top, right, bottom)
        val mx = cx + dirX * shift
        val my = cy + dirY * shift

        fun at(span: Float, s: Float) = Point(
            (mx + dirX * s * span / 2f).coerceIn(left, right),
            (my + dirY * s * span / 2f).coerceIn(top, bottom),
        )
        val (fromSpan, toSpan) = if (zoomIn) small to wide else wide to small
        return Pinch(
            aFrom = at(fromSpan, -1f), aTo = at(toSpan, -1f),
            bFrom = at(fromSpan, 1f), bTo = at(toSpan, 1f),
        )
    }

    /** Which way the rod goes for a pointer at ([cx], [cy]) (already inside the safe area). */
    fun direction(
        cx: Float, cy: Float, wide: Float,
        left: Float, top: Float, right: Float, bottom: Float,
    ): Direction {
        val half = wide / 2f
        val fitsSideToSide = cx - half >= left - EPS && cx + half <= right + EPS
        if (fitsSideToSide) return Direction.SIDE_TO_SIDE
        val fitsUpAndDown = cy - half >= top - EPS && cy + half <= bottom + EPS
        if (fitsUpAndDown) return Direction.UP_AND_DOWN
        return Direction.SLANTED
    }

    /**
     * How far to slide the rod's middle along (dirX, dirY) from (cx, cy) so both ends, [half] away
     * on each side, are inside the safe area. 0 when it already fits.
     */
    private fun fitShift(
        cx: Float, cy: Float, dirX: Float, dirY: Float, half: Float,
        left: Float, top: Float, right: Float, bottom: Float,
    ): Float {
        var lo = Float.NEGATIVE_INFINITY
        var hi = Float.POSITIVE_INFINITY
        // For each axis, the shift s must keep both ends cx + dir*(s ± half) inside [min, max].
        fun limit(c: Float, d: Float, minV: Float, maxV: Float) {
            if (abs(d) < 1e-6f) return
            val e = abs(d) * half
            // c + d*s - e >= minV and c + d*s + e <= maxV
            val a = (minV + e - c) / d
            val b = (maxV - e - c) / d
            lo = max(lo, min(a, b))
            hi = min(hi, max(a, b))
        }
        limit(cx, dirX, left, right)
        limit(cy, dirY, top, bottom)
        if (lo > hi) return (lo + hi) / 2f // Cannot fully fit; ends get clamped.
        return 0f.coerceIn(lo, hi)
    }

    private fun hypot(a: Float, b: Float) = sqrt(a * a + b * b)

    private const val EPS = 0.01f

    /** Distance 100 changes the finger gap by this much of the screen's shorter side. */
    const val MAX_TRAVEL_FRACTION = 0.6f

    /** Pinch length for Zoom speed 1 to 5. */
    private val DURATIONS_MS = longArrayOf(700L, 500L, 350L, 250L, 180L)

    /** Distance from every screen edge the fingers stay out of (system swipe areas), in dp. */
    const val EDGE_MARGIN_DP = 48f

    /**
     * Smallest change in the finger gap, in dp. Each finger moves half of it, which is past the
     * point where apps ignore small finger movements (about 8 dp).
     */
    const val MIN_TRAVEL_DP = 24f

    /** Most pinches that can wait in line while one is playing. */
    const val MAX_QUEUED = 2
}
