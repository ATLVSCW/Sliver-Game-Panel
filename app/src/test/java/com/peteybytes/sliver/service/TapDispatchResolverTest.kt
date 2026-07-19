package com.peteybytes.sliver.service

import com.peteybytes.sliver.data.model.Placement
import com.peteybytes.sliver.data.model.Target
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Plain-JVM tests for the pure tap-dispatch decision + coordinate math (task P5). The framework glue
 * in `SliverAccessibilityService` (`dispatchGesture`, the `GestureDescription`/`Path` build) and the
 * `OverlayService` flash-window rendering can't run here, but the "which orientation's placement, and
 * where in px" logic is pure and fully covered below.
 */
class TapDispatchResolverTest {

    private val portrait = Placement(centerX = 0.25f, centerY = 0.5f, radius = 0.1f)
    private val landscape = Placement(centerX = 0.8f, centerY = 0.4f, radius = 0.2f)

    // --- placementForOrientation (the in-scope half of P6's safety check) ------------------------

    @Test
    fun `portrait orientation returns portrait placement`() {
        val target = Target(portrait = portrait, landscape = landscape)
        assertSame(portrait, TapDispatchResolver.placementForOrientation(target, isLandscape = false))
    }

    @Test
    fun `landscape orientation returns landscape placement`() {
        val target = Target(portrait = portrait, landscape = landscape)
        assertSame(landscape, TapDispatchResolver.placementForOrientation(target, isLandscape = true))
    }

    @Test
    fun `missing current-orientation placement returns null (suspended, do not tap)`() {
        val landscapeOnly = Target(portrait = null, landscape = landscape)
        // In portrait, a landscape-only target has no placement -> null -> caller must skip the tap.
        assertNull(TapDispatchResolver.placementForOrientation(landscapeOnly, isLandscape = false))
        // But it DOES have one in landscape.
        assertSame(landscape, TapDispatchResolver.placementForOrientation(landscapeOnly, isLandscape = true))
    }

    @Test
    fun `both-null target returns null in either orientation`() {
        val unplaced = Target(portrait = null, landscape = null)
        assertNull(TapDispatchResolver.placementForOrientation(unplaced, isLandscape = false))
        assertNull(TapDispatchResolver.placementForOrientation(unplaced, isLandscape = true))
    }

    // --- tapPointPx (denormalization, inverse of P3's save math) ---------------------------------

    @Test
    fun `tapPointPx denormalizes center against each axis and radius against the smaller dim`() {
        val placement = Placement(centerX = 0.5f, centerY = 0.25f, radius = 0.1f)
        val point = TapDispatchResolver.tapPointPx(placement, screenWidthPx = 1000f, screenHeightPx = 2000f)

        assertEquals(500f, point.xPx, 0.001f) // 0.5 * 1000
        assertEquals(500f, point.yPx, 0.001f) // 0.25 * 2000
        assertEquals(100f, point.radiusPx, 0.001f) // 0.1 * min(1000, 2000)
    }

    @Test
    fun `tapPointPx uses the smaller screen dimension for radius in landscape too`() {
        val placement = Placement(centerX = 0.5f, centerY = 0.5f, radius = 0.25f)
        // Landscape-shaped screen: width > height, so min dim is the height.
        val point = TapDispatchResolver.tapPointPx(placement, screenWidthPx = 2000f, screenHeightPx = 1000f)

        assertEquals(1000f, point.xPx, 0.001f) // 0.5 * 2000
        assertEquals(500f, point.yPx, 0.001f) // 0.5 * 1000
        assertEquals(250f, point.radiusPx, 0.001f) // 0.25 * min(2000, 1000)
    }

    @Test
    fun `tapPointPx round-trips a center placed at a screen corner`() {
        val topLeft = Placement(centerX = 0f, centerY = 0f, radius = 0.05f)
        val p1 = TapDispatchResolver.tapPointPx(topLeft, 1200f, 1920f)
        assertEquals(0f, p1.xPx, 0.001f)
        assertEquals(0f, p1.yPx, 0.001f)

        val bottomRight = Placement(centerX = 1f, centerY = 1f, radius = 0.05f)
        val p2 = TapDispatchResolver.tapPointPx(bottomRight, 1200f, 1920f)
        assertEquals(1200f, p2.xPx, 0.001f)
        assertEquals(1920f, p2.yPx, 0.001f)
    }
}
