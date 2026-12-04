package com.sliver.gamepanel.service

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StickDirectionTrackerTest {

    private fun StickDirectionTracker.push(lx: Float = 0f, ly: Float = 0f, rx: Float = 0f, ry: Float = 0f, hx: Float = 0f, hy: Float = 0f) =
        update(lx, ly, rx, ry, hx, hy)

    @Test
    fun rightStickDown_pressesThenReleases() {
        val t = StickDirectionTracker()
        assertEquals(listOf(StickDirectionTracker.Change(StickKeys.RIGHT_STICK_DOWN, true)), t.push(ry = 0.9f))
        assertTrue(t.push(ry = 0.5f).isEmpty()) // still above the release point
        assertEquals(listOf(StickDirectionTracker.Change(StickKeys.RIGHT_STICK_DOWN, false)), t.push(ry = 0.1f))
    }

    @Test
    fun hat_mapsToDpadCodes() {
        val t = StickDirectionTracker()
        assertEquals(listOf(StickDirectionTracker.Change(KeyEvent.KEYCODE_DPAD_UP, true)), t.push(hy = -1f))
        assertEquals(listOf(StickDirectionTracker.Change(KeyEvent.KEYCODE_DPAD_UP, false)), t.push(hy = 0f))
    }

    @Test
    fun reset_returnsHeldCodes() {
        val t = StickDirectionTracker()
        t.push(lx = -1f)
        assertEquals(listOf(StickKeys.LEFT_STICK_LEFT), t.reset())
        assertTrue(t.reset().isEmpty())
    }

    @Test
    fun needsMovement_onlyForDirections() {
        assertTrue(StickKeys.needsMovement(listOf(StickKeys.RIGHT_STICK_UP)))
        assertTrue(StickKeys.needsMovement(listOf(KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(!StickKeys.needsMovement(listOf(KeyEvent.KEYCODE_BUTTON_A)))
    }
}
