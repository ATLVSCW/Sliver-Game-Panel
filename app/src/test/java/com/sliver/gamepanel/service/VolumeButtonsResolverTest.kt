package com.sliver.gamepanel.service

import android.view.KeyEvent
import com.sliver.gamepanel.data.model.Target
import com.sliver.gamepanel.data.model.TargetAction
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeButtonsResolverTest {

    private val down = KeyEvent.ACTION_DOWN
    private val up = KeyEvent.ACTION_UP
    private val both = Target(id = "a", action = TargetAction.VOLUME, volumeUp = setOf(1), volumeDown = setOf(2))
    private val upOnly = Target(id = "b", action = TargetAction.VOLUME, volumeUp = setOf(3, 4))

    @Test
    fun held_isOnUntilReleased() {
        val r = VolumeButtonsResolver()
        val pressed = r.onKey(listOf(both), 1, down)
        assertTrue(pressed.consume)
        assertTrue(pressed.up)
        assertFalse(pressed.down)
        assertTrue(r.onKey(listOf(both), 1, down).up)
        val released = r.onKey(listOf(both), 1, up)
        assertTrue(released.consume)
        assertFalse(released.up)
    }

    @Test
    fun downRow_turnsVolumeDown() {
        val d = VolumeButtonsResolver().onKey(listOf(both), 2, down)
        assertTrue(d.down)
        assertFalse(d.up)
    }

    @Test
    fun combo_isOnOnlyWhileAllHeld() {
        val r = VolumeButtonsResolver()
        assertFalse(r.onKey(listOf(upOnly), 3, down).up)
        assertTrue(r.onKey(listOf(upOnly), 4, down).up)
        assertFalse(r.onKey(listOf(upOnly), 3, up).up)
    }

    @Test
    fun emptyRow_isNotUsed_andOtherKeysPassThrough() {
        val r = VolumeButtonsResolver()
        val d = r.onKey(listOf(upOnly), 9, down)
        assertFalse(d.consume)
        assertFalse(d.up)
        assertFalse(d.down)
    }

    @Test
    fun otherKeys_doNotStopAHeldDirection() {
        val r = VolumeButtonsResolver()
        r.onKey(listOf(both), 1, down)
        val d = r.onKey(listOf(both), 9, down)
        assertFalse(d.consume)
        assertTrue(d.up)
    }

    @Test
    fun noTargets_consumesNothing_andForgetsHeldKeys() {
        val r = VolumeButtonsResolver()
        r.onKey(listOf(both), 1, down)
        assertFalse(r.onKey(emptyList(), 1, down).consume)
        assertFalse(r.onKey(listOf(both), 9, down).up)
    }
}
