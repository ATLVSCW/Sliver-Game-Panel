package com.peteybytes.sliver.overlay

import android.view.Gravity
import com.peteybytes.sliver.data.model.DockSide
import com.peteybytes.sliver.data.model.SliverStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JVM tests for the pure overlay-window layout math extracted from `OverlayService` (the
 * `WindowManager.LayoutParams` construction itself is Android-only and not exercised here, but the
 * size/gravity decision is pure and fully covered).
 *
 * Note: `android.view.Gravity` constants resolve at compile time to plain ints, so the gravity
 * assertions run on the JVM without a device.
 */
class SliverWindowLayoutTest {

    @Test
    fun `thin-line window wraps the hit zone, never the thinner visible line`() {
        val size = SliverWindowLayout.windowSizeDp(SliverStyle.THIN_LINE)
        // Width is the hit zone (24), which is wider than the 3dp line.
        assertEquals(SliverWindowLayout.HIT_ZONE_WIDTH_DP, size.widthDp)
        // Height is the hit zone (120), taller than the 75dp line.
        assertEquals(SliverWindowLayout.HIT_ZONE_HEIGHT_DP, size.heightDp)
    }

    @Test
    fun `info-style window is at least as wide as both the hit zone and the info element`() {
        val size = SliverWindowLayout.windowSizeDp(SliverStyle.INFO_STYLE)
        assertTrue(size.widthDp >= SliverWindowLayout.HIT_ZONE_WIDTH_DP)
        assertTrue(size.widthDp >= SliverWindowLayout.INFO_STYLE_WIDTH_DP)
        assertEquals(SliverWindowLayout.HIT_ZONE_HEIGHT_DP, size.heightDp)
    }

    @Test
    fun `right dock is end-anchored and vertically centered`() {
        val g = SliverWindowLayout.gravity(DockSide.RIGHT)
        assertEquals(Gravity.END or Gravity.CENTER_VERTICAL, g)
        assertTrue(g and Gravity.CENTER_VERTICAL == Gravity.CENTER_VERTICAL)
    }

    @Test
    fun `left dock is start-anchored and vertically centered`() {
        val g = SliverWindowLayout.gravity(DockSide.LEFT)
        assertEquals(Gravity.START or Gravity.CENTER_VERTICAL, g)
    }

    @Test
    fun `hit zone is larger than the visible thin line in both axes so it is easy to grab`() {
        assertTrue(SliverWindowLayout.HIT_ZONE_WIDTH_DP > SliverWindowLayout.THIN_LINE_WIDTH_DP)
        assertTrue(SliverWindowLayout.HIT_ZONE_HEIGHT_DP > SliverWindowLayout.LINE_HEIGHT_DP)
    }
}
