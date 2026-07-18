package com.peteybytes.sliver.overlay

import com.peteybytes.sliver.data.model.DockSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JVM tests for [SliverDragMath] — the vertical-reposition offset arithmetic and the
 * long-press-drag edge-switch threshold decision, both extracted specifically to be unit-testable
 * without a device (see the class doc comment).
 */
class SliverDragMathTest {

    // ---- nextOffset ----

    @Test
    fun `positive delta moves offset down, proportionally to travel range`() {
        val result = SliverDragMath.nextOffset(currentOffset = 0.5f, deltaPx = 100f, travelRangePx = 400f)
        assertEquals(0.75f, result, 0.0001f)
    }

    @Test
    fun `negative delta moves offset up`() {
        val result = SliverDragMath.nextOffset(currentOffset = 0.5f, deltaPx = -100f, travelRangePx = 400f)
        assertEquals(0.25f, result, 0.0001f)
    }

    @Test
    fun `offset clamps at 1 when dragged past the bottom`() {
        val result = SliverDragMath.nextOffset(currentOffset = 0.9f, deltaPx = 1000f, travelRangePx = 400f)
        assertEquals(1.0f, result, 0.0001f)
    }

    @Test
    fun `offset clamps at 0 when dragged past the top`() {
        val result = SliverDragMath.nextOffset(currentOffset = 0.1f, deltaPx = -1000f, travelRangePx = 400f)
        assertEquals(0.0f, result, 0.0001f)
    }

    @Test
    fun `zero travel range returns current offset unchanged rather than dividing by zero`() {
        val result = SliverDragMath.nextOffset(currentOffset = 0.42f, deltaPx = 50f, travelRangePx = 0f)
        assertEquals(0.42f, result, 0.0001f)
    }

    @Test
    fun `negative travel range is also treated as no travel possible`() {
        val result = SliverDragMath.nextOffset(currentOffset = 0.42f, deltaPx = 50f, travelRangePx = -10f)
        assertEquals(0.42f, result, 0.0001f)
    }

    // ---- offsetToYPx ----

    @Test
    fun `offsetToYPx maps 0 to top and 1 to the full travel range`() {
        assertEquals(0, SliverDragMath.offsetToYPx(0f, 500f))
        assertEquals(500, SliverDragMath.offsetToYPx(1f, 500f))
    }

    @Test
    fun `offsetToYPx maps 0_5 to the midpoint`() {
        assertEquals(250, SliverDragMath.offsetToYPx(0.5f, 500f))
    }

    @Test
    fun `offsetToYPx clamps out-of-range offsets before converting`() {
        assertEquals(0, SliverDragMath.offsetToYPx(-0.5f, 500f))
        assertEquals(500, SliverDragMath.offsetToYPx(1.5f, 500f))
    }

    // ---- crossedEdgeSwitchThreshold ----

    @Test
    fun `right-docked sliver dragged left past a third of screen width crosses threshold`() {
        val crossed = SliverDragMath.crossedEdgeSwitchThreshold(
            currentSide = DockSide.RIGHT,
            cumulativeDeltaDp = -300f,
            screenWidthDp = 800f,
        )
        assertTrue(crossed)
    }

    @Test
    fun `right-docked sliver dragged left short of a third of screen width does not cross`() {
        val crossed = SliverDragMath.crossedEdgeSwitchThreshold(
            currentSide = DockSide.RIGHT,
            cumulativeDeltaDp = -100f,
            screenWidthDp = 800f,
        )
        assertFalse(crossed)
    }

    @Test
    fun `right-docked sliver dragged further right never crosses (nowhere further right to go)`() {
        val crossed = SliverDragMath.crossedEdgeSwitchThreshold(
            currentSide = DockSide.RIGHT,
            cumulativeDeltaDp = 500f,
            screenWidthDp = 800f,
        )
        assertFalse(crossed)
    }

    @Test
    fun `left-docked sliver dragged right past a third of screen width crosses threshold`() {
        val crossed = SliverDragMath.crossedEdgeSwitchThreshold(
            currentSide = DockSide.LEFT,
            cumulativeDeltaDp = 300f,
            screenWidthDp = 800f,
        )
        assertTrue(crossed)
    }

    @Test
    fun `left-docked sliver dragged right short of a third of screen width does not cross`() {
        val crossed = SliverDragMath.crossedEdgeSwitchThreshold(
            currentSide = DockSide.LEFT,
            cumulativeDeltaDp = 100f,
            screenWidthDp = 800f,
        )
        assertFalse(crossed)
    }

    @Test
    fun `exactly at the threshold counts as crossed (inclusive boundary)`() {
        val crossed = SliverDragMath.crossedEdgeSwitchThreshold(
            currentSide = DockSide.RIGHT,
            cumulativeDeltaDp = -(800f / 3f),
            screenWidthDp = 800f,
        )
        assertTrue(crossed)
    }

    @Test
    fun `zero screen width never crosses`() {
        val crossed = SliverDragMath.crossedEdgeSwitchThreshold(
            currentSide = DockSide.RIGHT,
            cumulativeDeltaDp = -1000f,
            screenWidthDp = 0f,
        )
        assertFalse(crossed)
    }

    // ---- oppositeSide ----

    @Test
    fun `oppositeSide swaps left and right`() {
        assertEquals(DockSide.RIGHT, SliverDragMath.oppositeSide(DockSide.LEFT))
        assertEquals(DockSide.LEFT, SliverDragMath.oppositeSide(DockSide.RIGHT))
    }
}
