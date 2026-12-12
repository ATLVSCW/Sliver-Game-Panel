package com.sliver.gamepanel.service

import android.view.KeyEvent
import com.sliver.gamepanel.data.model.Target
import com.sliver.gamepanel.data.model.TargetAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeButtonsResolverTest {

    private val down = KeyEvent.ACTION_DOWN
    private val up = KeyEvent.ACTION_UP
    private val both = Target(id = "a", action = TargetAction.SWIPE, swipeLeft = setOf(1), swipeRight = setOf(2))
    private val leftOnly = Target(id = "b", action = TargetAction.SWIPE, swipeLeft = setOf(3, 4))

    @Test
    fun press_firesOnce_untilReleased() {
        val r = SwipeButtonsResolver()
        val first = r.onKey(listOf(both), 1, down)
        assertTrue(first.consume)
        assertEquals(listOf(SwipeButtonsResolver.Fire(both, toLeft = true)), first.fire)
        assertTrue(r.onKey(listOf(both), 1, down).fire.isEmpty())
        assertTrue(r.onKey(listOf(both), 1, up).fire.isEmpty())
        assertEquals(1, r.onKey(listOf(both), 1, down).fire.size)
    }

    @Test
    fun rightRow_swipesRight() {
        val fire = SwipeButtonsResolver().onKey(listOf(both), 2, down).fire
        assertEquals(listOf(SwipeButtonsResolver.Fire(both, toLeft = false)), fire)
    }

    @Test
    fun combo_firesOnlyWhenAllHeld() {
        val r = SwipeButtonsResolver()
        assertTrue(r.onKey(listOf(leftOnly), 3, down).fire.isEmpty())
        assertEquals(listOf(SwipeButtonsResolver.Fire(leftOnly, toLeft = true)), r.onKey(listOf(leftOnly), 4, down).fire)
    }

    @Test
    fun emptyRow_isNotUsed_andOtherKeysPassThrough() {
        val d = SwipeButtonsResolver().onKey(listOf(leftOnly), 9, down)
        assertFalse(d.consume)
        assertTrue(d.fire.isEmpty())
    }

    @Test
    fun twoCircles_eachFireFromTheirOwnInput() {
        val r = SwipeButtonsResolver()
        val targets = listOf(both, leftOnly)
        assertEquals(both, r.onKey(targets, 1, down).fire.single().target)
        r.onKey(targets, 3, down)
        assertEquals(leftOnly, r.onKey(targets, 4, down).fire.single().target)
    }

    @Test
    fun noTargets_consumesNothing() {
        assertFalse(SwipeButtonsResolver().onKey(emptyList(), 1, down).consume)
    }
}
