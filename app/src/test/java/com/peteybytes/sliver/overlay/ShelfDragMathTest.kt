package com.peteybytes.sliver.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JVM tests for [ShelfDragMath] — the drawer open/close snap-threshold decisions (task 9),
 * extracted specifically to be unit-testable without a device (see the class doc comment).
 */
class ShelfDragMathTest {

    private val panelWidthPx = 1000f

    // ---- shouldSnapOpen: distance threshold ----

    @Test
    fun `drag past 40 percent of panel width snaps open`() {
        val result = ShelfDragMath.shouldSnapOpen(
            dragDistancePx = 450f,
            velocityPxPerSec = 0f,
            panelWidthPx = panelWidthPx,
        )
        assertTrue(result)
    }

    @Test
    fun `drag under 40 percent of panel width snaps closed`() {
        val result = ShelfDragMath.shouldSnapOpen(
            dragDistancePx = 300f,
            velocityPxPerSec = 0f,
            panelWidthPx = panelWidthPx,
        )
        assertFalse(result)
    }

    @Test
    fun `drag exactly at 40 percent counts as crossed (inclusive boundary)`() {
        val result = ShelfDragMath.shouldSnapOpen(
            dragDistancePx = 400f,
            velocityPxPerSec = 0f,
            panelWidthPx = panelWidthPx,
        )
        assertTrue(result)
    }

    // ---- shouldSnapOpen: velocity (fling) threshold ----

    @Test
    fun `fast fling snaps open even with short drag distance`() {
        val result = ShelfDragMath.shouldSnapOpen(
            dragDistancePx = 50f,
            velocityPxPerSec = 1500f,
            panelWidthPx = panelWidthPx,
        )
        assertTrue(result)
    }

    @Test
    fun `velocity exactly at threshold snaps open`() {
        val result = ShelfDragMath.shouldSnapOpen(
            dragDistancePx = 0f,
            velocityPxPerSec = ShelfDragMath.OPEN_VELOCITY_PX_PER_SEC,
            panelWidthPx = panelWidthPx,
        )
        assertTrue(result)
    }

    @Test
    fun `slow drag under both thresholds snaps closed`() {
        val result = ShelfDragMath.shouldSnapOpen(
            dragDistancePx = 100f,
            velocityPxPerSec = 50f,
            panelWidthPx = panelWidthPx,
        )
        assertFalse(result)
    }

    @Test
    fun `zero panel width never snaps open on distance alone`() {
        val result = ShelfDragMath.shouldSnapOpen(
            dragDistancePx = 1000f,
            velocityPxPerSec = 0f,
            panelWidthPx = 0f,
        )
        assertFalse(result)
    }

    @Test
    fun `zero panel width still snaps open on a qualifying fling`() {
        val result = ShelfDragMath.shouldSnapOpen(
            dragDistancePx = 0f,
            velocityPxPerSec = 2000f,
            panelWidthPx = 0f,
        )
        assertTrue(result)
    }

    // ---- shouldSnapClosed: push-back-to-edge from open state ----

    @Test
    fun `push-back past 40 percent toward the edge snaps closed`() {
        val result = ShelfDragMath.shouldSnapClosed(
            pushBackDistancePx = 450f,
            velocityPxPerSec = 0f,
            panelWidthPx = panelWidthPx,
        )
        assertTrue(result)
    }

    @Test
    fun `push-back short of 40 percent snaps back open`() {
        val result = ShelfDragMath.shouldSnapClosed(
            pushBackDistancePx = 200f,
            velocityPxPerSec = 0f,
            panelWidthPx = panelWidthPx,
        )
        assertFalse(result)
    }

    @Test
    fun `fast push-back fling snaps closed even with a short push-back distance`() {
        val result = ShelfDragMath.shouldSnapClosed(
            pushBackDistancePx = 60f,
            velocityPxPerSec = 1400f,
            panelWidthPx = panelWidthPx,
        )
        assertTrue(result)
    }

    @Test
    fun `zero panel width never snaps closed on distance alone`() {
        val result = ShelfDragMath.shouldSnapClosed(
            pushBackDistancePx = 1000f,
            velocityPxPerSec = 0f,
            panelWidthPx = 0f,
        )
        assertFalse(result)
    }

    // ---- clampDragDistance ----

    @Test
    fun `clampDragDistance clamps negative distances to zero`() {
        assertEquals(0f, ShelfDragMath.clampDragDistance(-50f, panelWidthPx), 0.0001f)
    }

    @Test
    fun `clampDragDistance clamps overshoot to panel width`() {
        assertEquals(panelWidthPx, ShelfDragMath.clampDragDistance(5000f, panelWidthPx), 0.0001f)
    }

    @Test
    fun `clampDragDistance passes through in-range values unchanged`() {
        assertEquals(300f, ShelfDragMath.clampDragDistance(300f, panelWidthPx), 0.0001f)
    }

    // ---- revealFraction ----

    @Test
    fun `revealFraction maps 0 to fully closed and panel width to fully open`() {
        assertEquals(0f, ShelfDragMath.revealFraction(0f, panelWidthPx), 0.0001f)
        assertEquals(1f, ShelfDragMath.revealFraction(panelWidthPx, panelWidthPx), 0.0001f)
    }

    @Test
    fun `revealFraction maps the midpoint to 0_5`() {
        assertEquals(0.5f, ShelfDragMath.revealFraction(500f, panelWidthPx), 0.0001f)
    }

    @Test
    fun `revealFraction clamps out-of-range distances`() {
        assertEquals(1f, ShelfDragMath.revealFraction(5000f, panelWidthPx), 0.0001f)
        assertEquals(0f, ShelfDragMath.revealFraction(-500f, panelWidthPx), 0.0001f)
    }

    @Test
    fun `revealFraction is zero for zero panel width`() {
        assertEquals(0f, ShelfDragMath.revealFraction(500f, 0f), 0.0001f)
    }
}
