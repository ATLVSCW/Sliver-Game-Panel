package com.peteybytes.sliver.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JVM tests for [PlacementEditorMath] — the placement-editor arithmetic (radius clamp, pinch
 * scale, stepper, delete-zone hit-test, px<->normalized round-trip, toolbar clamp), all extracted
 * specifically to be unit-testable without a device (see the class doc comment), matching the
 * [SliverDragMathTest]/[ShelfDragMathTest] precedent.
 */
class PlacementEditorMathTest {

    private val eps = 0.0001f

    // ---- clampRadiusPx ----

    @Test
    fun `radius clamps to min and max`() {
        assertEquals(20f, PlacementEditorMath.clampRadiusPx(5f, 20f, 100f), eps)
        assertEquals(100f, PlacementEditorMath.clampRadiusPx(500f, 20f, 100f), eps)
        assertEquals(60f, PlacementEditorMath.clampRadiusPx(60f, 20f, 100f), eps)
    }

    // ---- pinchScaledRadiusPx ----

    @Test
    fun `pinch spreading apart grows the radius by the zoom factor`() {
        assertEquals(60f, PlacementEditorMath.pinchScaledRadiusPx(40f, 1.5f, 16f, 200f), eps)
    }

    @Test
    fun `pinch together shrinks the radius`() {
        assertEquals(20f, PlacementEditorMath.pinchScaledRadiusPx(40f, 0.5f, 16f, 200f), eps)
    }

    @Test
    fun `pinch result is clamped to bounds`() {
        assertEquals(200f, PlacementEditorMath.pinchScaledRadiusPx(150f, 4f, 16f, 200f), eps)
        assertEquals(16f, PlacementEditorMath.pinchScaledRadiusPx(20f, 0.1f, 16f, 200f), eps)
    }

    @Test
    fun `non-positive zoom factor leaves the radius unchanged (clamped)`() {
        assertEquals(40f, PlacementEditorMath.pinchScaledRadiusPx(40f, 0f, 16f, 200f), eps)
        assertEquals(40f, PlacementEditorMath.pinchScaledRadiusPx(40f, -2f, 16f, 200f), eps)
    }

    // ---- steppedRadiusPx ----

    @Test
    fun `stepper adds and subtracts, clamped`() {
        assertEquals(44f, PlacementEditorMath.steppedRadiusPx(40f, 4f, 16f, 100f), eps)
        assertEquals(36f, PlacementEditorMath.steppedRadiusPx(40f, -4f, 16f, 100f), eps)
        assertEquals(16f, PlacementEditorMath.steppedRadiusPx(18f, -10f, 16f, 100f), eps)
        assertEquals(100f, PlacementEditorMath.steppedRadiusPx(98f, 10f, 16f, 100f), eps)
    }

    // ---- distance ----

    @Test
    fun `distance is euclidean`() {
        assertEquals(5f, PlacementEditorMath.distance(0f, 0f, 3f, 4f), eps)
        assertEquals(0f, PlacementEditorMath.distance(7f, 2f, 7f, 2f), eps)
    }

    // ---- clampCenter ----

    @Test
    fun `center clamps within the screen dimension`() {
        assertEquals(0f, PlacementEditorMath.clampCenter(-30f, 1000f), eps)
        assertEquals(1000f, PlacementEditorMath.clampCenter(1200f, 1000f), eps)
        assertEquals(500f, PlacementEditorMath.clampCenter(500f, 1000f), eps)
    }

    @Test
    fun `non-positive screen dimension clamps center to zero`() {
        assertEquals(0f, PlacementEditorMath.clampCenter(500f, 0f), eps)
    }

    // ---- isInDeleteZone ----

    @Test
    fun `center inside the delete zone rect is detected`() {
        assertTrue(PlacementEditorMath.isInDeleteZone(100f, 30f, 60f, 10f, 200f, 60f))
    }

    @Test
    fun `center outside the delete zone rect is not detected`() {
        // below the zone
        assertFalse(PlacementEditorMath.isInDeleteZone(100f, 400f, 60f, 10f, 200f, 60f))
        // left of the zone
        assertFalse(PlacementEditorMath.isInDeleteZone(10f, 30f, 60f, 10f, 200f, 60f))
    }

    @Test
    fun `delete zone edges are inclusive`() {
        assertTrue(PlacementEditorMath.isInDeleteZone(60f, 10f, 60f, 10f, 200f, 60f))
        assertTrue(PlacementEditorMath.isInDeleteZone(200f, 60f, 60f, 10f, 200f, 60f))
    }

    // ---- normalize / denormalize ----

    @Test
    fun `normalize maps px to a 0-1 fraction and clamps`() {
        assertEquals(0.25f, PlacementEditorMath.normalize(250f, 1000f), eps)
        assertEquals(1f, PlacementEditorMath.normalize(1500f, 1000f), eps)
        assertEquals(0f, PlacementEditorMath.normalize(-50f, 1000f), eps)
    }

    @Test
    fun `normalize degrades to centered when screen dimension is unknown`() {
        assertEquals(0.5f, PlacementEditorMath.normalize(250f, 0f), eps)
    }

    @Test
    fun `center px round-trips through normalize then denormalize`() {
        val originalPx = 640f
        val screen = 1600f
        val norm = PlacementEditorMath.normalize(originalPx, screen)
        assertEquals(originalPx, PlacementEditorMath.denormalize(norm, screen), eps)
    }

    // ---- radius normalization ----

    @Test
    fun `radius normalizes against the smaller screen dimension and round-trips`() {
        val minDim = 1200f
        val radiusPx = 60f
        val norm = PlacementEditorMath.normalizeRadius(radiusPx, minDim)
        assertEquals(0.05f, norm, eps)
        assertEquals(radiusPx, PlacementEditorMath.denormalizeRadius(norm, minDim), eps)
    }

    @Test
    fun `radius normalization degrades to zero when min dimension is unknown`() {
        assertEquals(0f, PlacementEditorMath.normalizeRadius(60f, 0f), eps)
    }

    // ---- clampToolbarOffset ----

    @Test
    fun `toolbar clamps so it stays fully on screen`() {
        // screen 1000 wide, toolbar 300 wide -> valid range [0, 700]
        assertEquals(0f, PlacementEditorMath.clampToolbarOffset(-50f, 300f, 1000f), eps)
        assertEquals(700f, PlacementEditorMath.clampToolbarOffset(900f, 300f, 1000f), eps)
        assertEquals(420f, PlacementEditorMath.clampToolbarOffset(420f, 300f, 1000f), eps)
    }

    @Test
    fun `toolbar wider than screen collapses clamp to zero`() {
        assertEquals(0f, PlacementEditorMath.clampToolbarOffset(200f, 1200f, 1000f), eps)
    }
}
