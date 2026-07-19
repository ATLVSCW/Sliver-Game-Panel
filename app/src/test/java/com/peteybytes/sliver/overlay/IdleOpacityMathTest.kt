package com.peteybytes.sliver.overlay

import org.junit.Assert.assertEquals
import org.junit.Test

class IdleOpacityMathTest {

    @Test
    fun `stepper decrements by one step`() {
        assertEquals(0.9f, IdleOpacityMath.nextOpacity(1.0f, deltaSteps = -1), 0.0001f)
    }

    @Test
    fun `stepper increments by one step`() {
        assertEquals(0.8f, IdleOpacityMath.nextOpacity(0.7f, deltaSteps = 1), 0.0001f)
    }

    @Test
    fun `stepper clamps at the minimum`() {
        assertEquals(
            IdleOpacityMath.MIN_OPACITY,
            IdleOpacityMath.nextOpacity(IdleOpacityMath.MIN_OPACITY, deltaSteps = -1),
            0.0001f,
        )
    }

    @Test
    fun `stepper clamps at the maximum`() {
        assertEquals(
            IdleOpacityMath.MAX_OPACITY,
            IdleOpacityMath.nextOpacity(IdleOpacityMath.MAX_OPACITY, deltaSteps = 1),
            0.0001f,
        )
    }

    @Test
    fun `repeated decrements walk the full range without drift`() {
        var value = IdleOpacityMath.MAX_OPACITY
        repeat(7) { value = IdleOpacityMath.nextOpacity(value, deltaSteps = -1) }
        // 1.0 -> 0.9 -> ... -> 0.3 (7 steps of 0.1), then clamps.
        assertEquals(IdleOpacityMath.MIN_OPACITY, value, 0.0001f)
    }

    @Test
    fun `multi-step delta applies all steps at once`() {
        assertEquals(0.5f, IdleOpacityMath.nextOpacity(1.0f, deltaSteps = -5), 0.0001f)
    }
}
