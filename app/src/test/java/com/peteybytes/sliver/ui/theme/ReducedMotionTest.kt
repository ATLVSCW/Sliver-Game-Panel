package com.peteybytes.sliver.ui.theme

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [isReducedMotion], the pure core of task 18's reduced-motion gating. Only the raw
 * `ANIMATOR_DURATION_SCALE`-float → boolean decision is testable on the plain JVM; the
 * `Settings.Global.getFloat` read in [reducedMotionActive] is framework-bound (stub `android.jar`
 * throws) and is verified by code inspection only, same precedent as the other framework-glue in
 * this codebase (e.g. `PermissionState`'s intents, `CacheAssist.queryCacheBytes`).
 */
class ReducedMotionTest {

    @Test
    fun `scale of exactly zero means reduced motion is active`() {
        assertTrue(isReducedMotion(0f))
    }

    @Test
    fun `default scale of one means animations are on`() {
        assertFalse(isReducedMotion(1f))
    }

    @Test
    fun `sped-up half scale still means animations are on`() {
        assertFalse(isReducedMotion(0.5f))
    }

    @Test
    fun `slowed-down scale above one still means animations are on`() {
        assertFalse(isReducedMotion(2f))
    }

    @Test
    fun `a tiny non-zero scale is not treated as reduced motion`() {
        // Only a hard 0 disables motion; any positive value (however small) animates.
        assertFalse(isReducedMotion(0.01f))
    }
}
