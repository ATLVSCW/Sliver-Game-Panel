package com.peteybytes.sliver.overlay

import com.peteybytes.sliver.data.model.ShelfSizingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JVM tests for [ShelfWindowLayout] — the shelf window's full-height vs content-height
 * sizing math (task 10), extracted specifically to be unit-testable without a device (see the
 * object's doc comment for why an estimated, not measured, content height is used).
 */
class ShelfWindowLayoutTest {

    @Test
    fun `full-height mode spans the entire screen height`() {
        val height = ShelfWindowLayout.windowHeightDp(ShelfSizingMode.FULL_HEIGHT, screenHeightDp = 900f)
        assertEquals(900, height)
    }

    @Test
    fun `full-height mode tracks a different screen height exactly`() {
        val height = ShelfWindowLayout.windowHeightDp(ShelfSizingMode.FULL_HEIGHT, screenHeightDp = 540f)
        assertEquals(540, height)
    }

    @Test
    fun `content-height mode uses the estimated content height when it fits the screen`() {
        val height = ShelfWindowLayout.windowHeightDp(ShelfSizingMode.CONTENT_HEIGHT, screenHeightDp = 1200f)
        assertEquals(ShelfWindowLayout.ESTIMATED_CONTENT_HEIGHT_DP, height)
    }

    @Test
    fun `content-height mode clamps down to the screen height on a short screen`() {
        val shortScreenDp = 500f
        val height = ShelfWindowLayout.windowHeightDp(ShelfSizingMode.CONTENT_HEIGHT, screenHeightDp = shortScreenDp)
        assertEquals(shortScreenDp.toInt(), height)
        assertTrue(height < ShelfWindowLayout.ESTIMATED_CONTENT_HEIGHT_DP)
    }

    @Test
    fun `content-height mode never drops below the minimum floor even on a tiny screen`() {
        val tinyScreenDp = 200f
        val height = ShelfWindowLayout.windowHeightDp(ShelfSizingMode.CONTENT_HEIGHT, screenHeightDp = tinyScreenDp)
        assertEquals(ShelfWindowLayout.MIN_CONTENT_HEIGHT_DP, height)
        assertTrue(height > tinyScreenDp.toInt())
    }

    @Test
    fun `content-height mode should center vertically`() {
        assertTrue(ShelfWindowLayout.shouldCenterVertically(ShelfSizingMode.CONTENT_HEIGHT))
    }

    @Test
    fun `full-height mode should not center vertically`() {
        assertFalse(ShelfWindowLayout.shouldCenterVertically(ShelfSizingMode.FULL_HEIGHT))
    }
}
