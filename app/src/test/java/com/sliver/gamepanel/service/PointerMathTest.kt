package com.sliver.gamepanel.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PointerMathTest {

    private val w = 2000f

    @Test
    fun insideDeadZone_doesNotMove() {
        val m = PointerMath()
        assertEquals(PointerMath.Step(0f, 0f), m.step(0.1f, 0f, 0.016f, w, 5))
    }

    @Test
    fun deadZone_isRound() {
        // 0.1 right and 0.1 down is 0.14 from center: past the inner dead zone, so it moves.
        val m = PointerMath()
        val s = m.step(0.1f, 0.1f, 0.016f, w, 5)
        assertTrue(s.dxPx > 0f && s.dyPx > 0f)
    }

    @Test
    fun fullPush_atSpeedFive_isAboutOneScreenWidthPerSecond() {
        val m = PointerMath()
        val s = m.step(1f, 0f, 0.05f, w, 5)
        assertEquals(w * 0.05f, s.dxPx, 0.5f)
    }

    @Test
    fun lightPush_isMuchSlowerThanHalfSpeed() {
        val m = PointerMath()
        val half = PointerMath.pushAmount(0.5f)
        val light = m.step(0.5f, 0f, 0.05f, w, 5).dxPx
        val full = PointerMath().step(1f, 0f, 0.05f, w, 5).dxPx
        assertTrue(light < full * half)
    }

    @Test
    fun heldFullPush_boostsUpToDouble() {
        assertEquals(1f, PointerMath.boostFor(0.2f), 0.001f)
        assertEquals(1.5f, PointerMath.boostFor(0.5f), 0.001f)
        assertEquals(2f, PointerMath.boostFor(5f), 0.001f)
    }

    @Test
    fun up_isNegativeY() {
        val s = PointerMath().step(0f, -1f, 0.016f, w, 5)
        assertTrue(s.dyPx < 0f)
    }

    private fun assertTurn(expectX: Float, expectY: Float, got: Pair<Float, Float>) {
        assertEquals(expectX, got.first, 0.0001f)
        assertEquals(expectY, got.second, 0.0001f)
    }

    @Test
    fun upDirectionRight_pushRightMovesUp_pushUpMovesLeft() {
        assertTurn(0f, -1f, PointerMath.turnStick(1f, 0f, 1))
        assertTurn(-1f, 0f, PointerMath.turnStick(0f, -1f, 1))
        assertTurn(1f, 0f, PointerMath.turnStick(1f, 0f, 0))
        assertTurn(-1f, 0f, PointerMath.turnStick(1f, 0f, 2))
        assertTurn(0f, 1f, PointerMath.turnStick(1f, 0f, 3))
    }

    @Test
    fun frozenReading_stopsAnyPushBelowFullHeldUnchangedForAThirdOfASecond() {
        assertTrue(PointerMath.isFrozenReading(0.2f, 330L))
        assertTrue(PointerMath.isFrozenReading(0.9f, 330L))
        assertTrue(!PointerMath.isFrozenReading(0.5f, 329L))
    }

    @Test
    fun frozenReading_neverStopsAFullPush() {
        assertTrue(!PointerMath.isFrozenReading(0.95f, 60_000L))
        assertTrue(!PointerMath.isFrozenReading(1.2f, 60_000L))
    }

    @Test
    fun deadZoneSetting_changesWhereMovementStarts() {
        assertEquals(0f, PointerMath.pushAmount(0.13f, PointerMath.deadZoneFraction(14)), 0f)
        assertTrue(PointerMath.pushAmount(0.13f, PointerMath.deadZoneFraction(12)) > 0f)
        assertEquals(PointerMath.Step(0f, 0f), PointerMath().step(0.2f, 0f, 0.016f, w, 5, PointerMath.deadZoneFraction(25)))
    }
}
