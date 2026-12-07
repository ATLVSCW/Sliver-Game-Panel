package com.sliver.gamepanel.service

import android.view.KeyEvent
import com.sliver.gamepanel.data.model.Target
import com.sliver.gamepanel.data.model.TargetAction
import com.sliver.gamepanel.service.SystemButtonsResolver.SystemAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemButtonsResolverTest {

    private val down = KeyEvent.ACTION_DOWN
    private val up = KeyEvent.ACTION_UP
    private val target = Target(
        action = TargetAction.SYSTEM,
        systemHome = setOf(1),
        systemBack = setOf(2, 3),
    )

    @Test
    fun press_firesOnce_untilReleased() {
        val r = SystemButtonsResolver()
        assertEquals(SystemAction.HOME, r.onKey(target, 1, down).fire)
        assertNull(r.onKey(target, 1, down).fire)
        assertTrue(r.onKey(target, 1, up).consume)
        assertEquals(SystemAction.HOME, r.onKey(target, 1, down).fire)
    }

    @Test
    fun combo_firesOnlyWhenAllHeld() {
        val r = SystemButtonsResolver()
        assertNull(r.onKey(target, 2, down).fire)
        assertEquals(SystemAction.BACK, r.onKey(target, 3, down).fire)
    }

    @Test
    fun emptyRow_isNotUsed_andOtherKeysPassThrough() {
        val r = SystemButtonsResolver()
        val d = r.onKey(target, 9, down)
        assertFalse(d.consume)
        assertNull(d.fire)
    }

    @Test
    fun noTarget_consumesNothing() {
        assertFalse(SystemButtonsResolver().onKey(null, 1, down).consume)
    }
}
