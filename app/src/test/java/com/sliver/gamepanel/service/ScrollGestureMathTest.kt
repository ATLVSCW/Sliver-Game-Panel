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
        val line = ScrollGestureMath.swipeLine(TargetAction.SCROLL_DOWN, centerYPx = 1000f, screenHeightPx = h, distancePercent = 25, speed = 3)
        assertEquals(1250f, line.startYPx, 0.01f)
        assertEquals(750f, line.endYPx, 0.01f)
    }

    @Test
    fun scrollUp_movesFingerDown() {
        val line = ScrollGestureMath.swipeLine(TargetAction.SCROLL_UP, centerYPx = 1000f, screenHeightPx = h, distancePercent = 25, speed = 3)
        assertTrue(line.endYPx > line.startYPx)
    }

    @Test
    fun swipeNearEdge_isShiftedToFitButKeepsLength() {
        val line = ScrollGestureMath.swipeLine(TargetAction.SCROLL_DOWN, centerYPx = 50f, screenHeightPx = h, distancePercent = 25, speed = 3)
        val margin = h * ScrollGestureMath.EDGE_MARGIN_FRACTION
        assertEquals(margin, line.endYPx, 0.01f)
        assertEquals(500f, line.startYPx - line.endYPx, 0.01f)
    }

    @Test
    fun longerSwipe_isShortenedToTheSpaceBetweenMargins() {
        val line = ScrollGestureMath.swipeLine(TargetAction.SCROLL_DOWN, centerYPx = 1000f, screenHeightPx = h, distancePercent = ScrollSettings.MAX_DISTANCE_PERCENT, speed = 3)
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
    fun steppers_clampToLimits() {
        assertEquals(ScrollSettings.MAX_DISTANCE_PERCENT, ScrollSettings.nextDistance(ScrollSettings.MAX_DISTANCE_PERCENT, 1))
        assertEquals(ScrollSettings.MIN_DISTANCE_PERCENT, ScrollSettings.nextDistance(ScrollSettings.MIN_DISTANCE_PERCENT, -1))
        assertEquals(ScrollSettings.MAX_SPEED, ScrollSettings.nextSpeed(ScrollSettings.MAX_SPEED, 1))
        assertEquals(ScrollSettings.MIN_SPEED, ScrollSettings.nextSpeed(ScrollSettings.MIN_SPEED, -1))
    }
}
