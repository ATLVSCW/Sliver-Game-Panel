package com.sliver.gamepanel.service

import com.sliver.gamepanel.data.model.ZoomSettings
import com.sliver.gamepanel.service.PinchZoomMath.Direction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class PinchZoomMathTest {

    private val w = 2000f
    private val h = 1200f
    private val margin = 100f
    private val minSpan = 300f
    private val travel = 400f

    private fun pinchAt(x: Float, y: Float, zoomIn: Boolean = true) =
        PinchZoomMath.pinch(x, y, zoomIn, w, h, margin, minSpan, travel)

    private fun dist(a: PinchZoomMath.Point, b: PinchZoomMath.Point): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return sqrt(dx * dx + dy * dy)
    }

    private fun assertInsideSafeArea(p: PinchZoomMath.Point) {
        assertTrue("x ${p.x} inside", p.x >= margin - 0.01f && p.x <= w - margin + 0.01f)
        assertTrue("y ${p.y} inside", p.y >= margin - 0.01f && p.y <= h - margin + 0.01f)
    }

    private fun allPoints(p: PinchZoomMath.Pinch) = listOf(p.aFrom, p.aTo, p.bFrom, p.bTo)

    @Test
    fun middle_isSideToSide_centeredOnPointer() {
        val p = pinchAt(1000f, 600f)
        allPoints(p).forEach { assertEquals(600f, it.y, 0.01f) }
        assertEquals(1000f, (p.aTo.x + p.bTo.x) / 2f, 0.01f)
        assertEquals(1000f, (p.aFrom.x + p.bFrom.x) / 2f, 0.01f)
    }

    @Test
    fun zoomIn_spreadsFromMinSpan_zoomOut_isTheReverse() {
        val zin = pinchAt(1000f, 600f, zoomIn = true)
        assertEquals(minSpan, dist(zin.aFrom, zin.bFrom), 0.01f)
        assertEquals(minSpan + travel, dist(zin.aTo, zin.bTo), 0.01f)
        val zout = pinchAt(1000f, 600f, zoomIn = false)
        assertEquals(minSpan + travel, dist(zout.aFrom, zout.bFrom), 0.01f)
        assertEquals(minSpan, dist(zout.aTo, zout.bTo), 0.01f)
    }

    @Test
    fun fingersNeverTouch() {
        for (x in listOf(0f, 50f, 500f, 1000f, 1950f, 2000f)) {
            for (y in listOf(0f, 50f, 600f, 1150f, 1200f)) {
                for (zoomIn in listOf(true, false)) {
                    val p = pinchAt(x, y, zoomIn)
                    assertTrue(dist(p.aFrom, p.bFrom) >= minSpan - 0.5f)
                    assertTrue(dist(p.aTo, p.bTo) >= minSpan - 0.5f)
                }
            }
        }
    }

    @Test
    fun fingersAlwaysStayOutOfTheEdgeMargin() {
        for (x in listOf(0f, 50f, 120f, 1000f, 1880f, 1950f, 2000f)) {
            for (y in listOf(0f, 50f, 120f, 600f, 1080f, 1150f, 1200f)) {
                allPoints(pinchAt(x, y)).forEach { assertInsideSafeArea(it) }
            }
        }
    }

    @Test
    fun topAndBottomEdges_areSideToSide() {
        listOf(0f, 1200f).forEach { y ->
            val p = pinchAt(1000f, y)
            val dir = PinchZoomMath.direction(1000f, y.coerceIn(margin, h - margin), minSpan + travel, margin, margin, w - margin, h - margin)
            assertEquals(Direction.SIDE_TO_SIDE, dir)
            assertEquals(p.aTo.y, p.bTo.y, 0.01f)
        }
    }

    @Test
    fun leftAndRightEdges_areUpAndDown() {
        listOf(0f, 2000f).forEach { x ->
            val p = pinchAt(x, 600f)
            assertEquals(p.aTo.x, p.bTo.x, 0.01f)
            assertEquals(600f, (p.aTo.y + p.bTo.y) / 2f, 0.01f)
        }
    }

    @Test
    fun corner_isSlantedTowardTheMiddle_andPushedOut() {
        val p = pinchAt(0f, 0f)
        // Slanted: both x and y change between the fingers.
        assertTrue(abs(p.aTo.x - p.bTo.x) > 1f && abs(p.aTo.y - p.bTo.y) > 1f)
        // The near finger ends right at the margin corner; the far one goes toward the middle.
        val near = if (p.aTo.x < p.bTo.x) p.aTo else p.bTo
        val far = if (near === p.aTo) p.bTo else p.aTo
        assertEquals(margin, near.x, 0.5f)
        assertEquals(margin, near.y, 0.5f)
        assertTrue(far.x > w / 4f && far.y > margin)
    }

    @Test
    fun everyCorner_slantsTowardTheMiddle() {
        for ((x, y) in listOf(0f to 0f, w to 0f, 0f to h, w to h)) {
            val p = pinchAt(x, y)
            val mid = PinchZoomMath.Point((p.aTo.x + p.bTo.x) / 2f, (p.aTo.y + p.bTo.y) / 2f)
            assertTrue(abs(mid.x - w / 2f) < abs(x - w / 2f))
            assertTrue(abs(mid.y - h / 2f) < abs(y - h / 2f))
            allPoints(p).forEach { assertInsideSafeArea(it) }
        }
    }

    @Test
    fun travel_distanceOne_isTheSmallest_hundredIsTheBiggest() {
        val minTravel = 50f
        assertEquals(minTravel, PinchZoomMath.travelPx(1, minTravel, 1200f), 0.01f)
        assertEquals(1200f * PinchZoomMath.MAX_TRAVEL_FRACTION, PinchZoomMath.travelPx(100, minTravel, 1200f), 0.01f)
        assertTrue(PinchZoomMath.travelPx(25, minTravel, 1200f) > minTravel)
        assertEquals(minTravel, PinchZoomMath.travelPx(-5, minTravel, 1200f), 0.01f)
    }

    @Test
    fun duration_fasterSpeedIsShorter() {
        var last = Long.MAX_VALUE
        for (speed in ZoomSettings.MIN_SPEED..ZoomSettings.MAX_SPEED) {
            val d = PinchZoomMath.durationMs(speed)
            assertTrue(d < last)
            last = d
        }
    }

    @Test
    fun zoomSettings_steps() {
        assertEquals(2, ZoomSettings.nextDistance(1, 1))
        assertEquals(1, ZoomSettings.nextDistance(1, -1))
        assertEquals(15, ZoomSettings.nextDistance(10, 1))
        assertEquals(100, ZoomSettings.nextDistance(100, 1))
        assertEquals(5, ZoomSettings.nextSpeed(5, 1))
        assertEquals(1, ZoomSettings.nextSpeed(1, -1))
    }
}
