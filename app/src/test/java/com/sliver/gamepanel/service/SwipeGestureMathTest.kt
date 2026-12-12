package com.sliver.gamepanel.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeGestureMathTest {

    private val width = 2000f
    private val density = 2f
    private val margin = SwipeGestureMath.EDGE_MARGIN_DP * density

    @Test
    fun swipeLeft_movesFingerRightToLeft_centeredOnSpot() {
        val line = SwipeGestureMath.swipeLine(toLeft = true, centerXPx = 1000f, screenWidthPx = width, distance = 40, speed = 3, density = density)
        assertTrue(line.startXPx > line.endXPx)
        assertEquals(1000f, (line.startXPx + line.endXPx) / 2f, 0.01f)
    }

    @Test
    fun swipeRight_isTheReverse() {
        val left = SwipeGestureMath.swipeLine(true, 1000f, width, 40, 3, density)
        val right = SwipeGestureMath.swipeLine(false, 1000f, width, 40, 3, density)
        assertEquals(left.startXPx, right.endXPx, 0.01f)
        assertEquals(left.endXPx, right.startXPx, 0.01f)
    }

    @Test
    fun nearAnEdge_shiftsToStayInsideTheMargins_keepingItsLength() {
        val centered = SwipeGestureMath.swipeLine(true, 1000f, width, 40, 3, density)
        val atEdge = SwipeGestureMath.swipeLine(true, 10f, width, 40, 3, density)
        assertEquals(margin, atEdge.endXPx, 0.01f)
        assertEquals(centered.startXPx - centered.endXPx, atEdge.startXPx - atEdge.endXPx, 0.01f)
        val atRight = SwipeGestureMath.swipeLine(false, 1995f, width, 40, 3, density)
        assertEquals(width - margin, atRight.endXPx, 0.01f)
    }

    @Test
    fun longestSwipe_neverLeavesTheMargins() {
        val line = SwipeGestureMath.swipeLine(true, 1000f, width, 100, 3, density)
        assertTrue(line.endXPx >= margin - 0.01f)
        assertTrue(line.startXPx <= width - margin + 0.01f)
    }

    @Test
    fun distance_growsFromATinyNudgeToMostOfTheScreen() {
        assertEquals(SwipeGestureMath.MIN_LENGTH_DP * density, SwipeGestureMath.lengthPx(1, width, density), 0.01f)
        assertEquals(width * SwipeGestureMath.MAX_LENGTH_FRACTION, SwipeGestureMath.lengthPx(100, width, density), 0.01f)
        assertTrue(SwipeGestureMath.lengthPx(40, width, density) > SwipeGestureMath.lengthPx(20, width, density))
    }

    @Test
    fun speed_higherIsFaster_andOutOfRangeIsClamped() {
        assertTrue(SwipeGestureMath.durationMs(5) < SwipeGestureMath.durationMs(1))
        assertEquals(SwipeGestureMath.durationMs(1), SwipeGestureMath.durationMs(0))
        assertEquals(SwipeGestureMath.durationMs(5), SwipeGestureMath.durationMs(9))
    }
}
