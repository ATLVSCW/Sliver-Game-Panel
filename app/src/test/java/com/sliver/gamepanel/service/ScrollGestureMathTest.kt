package com.sliver.gamepanel.service

import com.sliver.gamepanel.data.model.ScrollSettings
import com.sliver.gamepanel.data.model.TargetAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrollGestureMathTest {

    private val h = 2000f

    @Test
    fun scrollDown_movesFingerUp_centeredOnSpot() {
        val line = ScrollGestureMath.swipeLine(TargetAction.SCROLL_DOWN, centerYPx = 1000f, screenHeightPx = h, distancePercent = 25, speed = 3, density = 2f)
        val len = ScrollGestureMath.lengthPx(25, h, 2f)
        assertEquals(1000f + len / 2f, line.startYPx, 0.01f)
        assertEquals(1000f - len / 2f, line.endYPx, 0.01f)
    }

    @Test
    fun scrollUp_movesFingerDown() {
        val line = ScrollGestureMath.swipeLine(TargetAction.SCROLL_UP, centerYPx = 1000f, screenHeightPx = h, distancePercent = 25, speed = 3, density = 2f)
        assertTrue(line.endYPx > line.startYPx)
    }

    @Test
    fun swipeNearEdge_isShiftedToFitButKeepsLength() {
        val line = ScrollGestureMath.swipeLine(TargetAction.SCROLL_DOWN, centerYPx = 50f, screenHeightPx = h, distancePercent = 25, speed = 3, density = 2f)
        val margin = h * ScrollGestureMath.EDGE_MARGIN_FRACTION
        assertEquals(margin, line.endYPx, 0.01f)
        assertEquals(ScrollGestureMath.lengthPx(25, h, 2f), line.startYPx - line.endYPx, 0.01f)
    }

    @Test
    fun longerSwipe_isShortenedToTheSpaceBetweenMargins() {
        val line = ScrollGestureMath.swipeLine(TargetAction.SCROLL_DOWN, centerYPx = 1000f, screenHeightPx = h, distancePercent = ScrollSettings.MAX_DISTANCE_PERCENT, speed = 3, density = 2f)
        val margin = h * ScrollGestureMath.EDGE_MARGIN_FRACTION
        assertTrue(line.startYPx <= h - margin + 0.01f)
        assertTrue(line.endYPx >= margin - 0.01f)
    }

    @Test
    fun fasterSpeed_takesLess_andNeverBelowMinimum() {
        val slow = ScrollGestureMath.durationMs(500f, h, 1)
        val fast = ScrollGestureMath.durationMs(500f, h, 5)
        assertTrue(slow > fast)
        assertTrue(ScrollGestureMath.durationMs(1f, h, 5) >= ScrollGestureMath.MIN_SWIPE_MS)
    }

    @Test
    fun distanceOne_isATinyNudge_andHundredIsMostOfTheScreen() {
        assertEquals(40f, ScrollGestureMath.lengthPx(1, h, 2f), 0.01f)
        assertEquals(h * ScrollGestureMath.MAX_LENGTH_FRACTION, ScrollGestureMath.lengthPx(100, h, 2f), 0.01f)
    }

    @Test
    fun distanceSteps_byOneUpToTen_thenByFive() {
        assertEquals(2, ScrollSettings.nextDistance(1, 1))
        assertEquals(10, ScrollSettings.nextDistance(9, 1))
        assertEquals(15, ScrollSettings.nextDistance(10, 1))
        assertEquals(10, ScrollSettings.nextDistance(15, -1))
        assertEquals(9, ScrollSettings.nextDistance(10, -1))
        assertEquals(1, ScrollSettings.nextDistance(1, -1))
        assertEquals(100, ScrollSettings.nextDistance(100, 1))
    }

    @Test
    fun steppers_clampToLimits() {
        assertEquals(ScrollSettings.MAX_DISTANCE_PERCENT, ScrollSettings.nextDistance(ScrollSettings.MAX_DISTANCE_PERCENT, 1))
        assertEquals(ScrollSettings.MIN_DISTANCE_PERCENT, ScrollSettings.nextDistance(ScrollSettings.MIN_DISTANCE_PERCENT, -1))
        assertEquals(ScrollSettings.MAX_SPEED, ScrollSettings.nextSpeed(ScrollSettings.MAX_SPEED, 1))
        assertEquals(ScrollSettings.MIN_SPEED, ScrollSettings.nextSpeed(ScrollSettings.MIN_SPEED, -1))
    }
}
