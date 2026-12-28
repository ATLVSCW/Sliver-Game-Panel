package com.sliver.gamepanel.service

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Plain-JVM tests for [BindableKeys]. Only `KeyEvent.KEYCODE_*` constants are referenced. */
class BindableKeysTest {

    @Test
    fun `controller buttons and D-pad are bindable but not keyboard keys`() {
        listOf(
            KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_BUTTON_L1,
            KeyEvent.KEYCODE_BUTTON_16,
            KeyEvent.KEYCODE_DPAD_UP,
        ).forEach {
            assertTrue(BindableKeys.isBindable(it))
            assertFalse(BindableKeys.isKeyboardKey(it))
        }
    }

    @Test
    fun `common keyboard keys are bindable`() {
        listOf(
            KeyEvent.KEYCODE_A,
            KeyEvent.KEYCODE_Z,
            KeyEvent.KEYCODE_0,
            KeyEvent.KEYCODE_9,
            KeyEvent.KEYCODE_NUMPAD_5,
            KeyEvent.KEYCODE_F1,
            KeyEvent.KEYCODE_F12,
            KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_ESCAPE,
            KeyEvent.KEYCODE_COMMA,
            KeyEvent.KEYCODE_PAGE_DOWN,
            KeyEvent.KEYCODE_DEL,
            KeyEvent.KEYCODE_SHIFT_LEFT,
            KeyEvent.KEYCODE_CTRL_LEFT,
            KeyEvent.KEYCODE_ALT_LEFT,
            KeyEvent.KEYCODE_META_LEFT,
            KeyEvent.KEYCODE_CAPS_LOCK,
            KeyEvent.KEYCODE_SYSRQ,
            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_VOLUME_UP,
        ).forEach {
            assertTrue(BindableKeys.isBindable(it))
            assertTrue(BindableKeys.isKeyboardKey(it))
        }
    }

    @Test
    fun `Back, Home, and power are never bindable`() {
        listOf(
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_HOME,
            KeyEvent.KEYCODE_POWER,
        ).forEach { assertFalse(BindableKeys.isBindable(it)) }
    }

    @Test
    fun `unlisted key from a controller can be mapped`() {
        assertTrue(BindableKeys.isMappableUnlisted(300, fromExternalDevice = true))
    }

    @Test
    fun `unlisted key from the tablet itself cannot be mapped`() {
        assertFalse(BindableKeys.isMappableUnlisted(300, fromExternalDevice = false))
    }

    @Test
    fun `system keys are never mapped, even from a controller`() {
        listOf(
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_HOME,
            KeyEvent.KEYCODE_APP_SWITCH,
            KeyEvent.KEYCODE_POWER,
        ).forEach {
            assertTrue(BindableKeys.isSystemKey(it))
            assertFalse(BindableKeys.isMappableUnlisted(it, fromExternalDevice = true))
        }
    }

    @Test
    fun `listed keys are not counted as unlisted`() {
        assertFalse(BindableKeys.isMappableUnlisted(KeyEvent.KEYCODE_BUTTON_A, fromExternalDevice = true))
    }

    @Test
    fun `a button with a key code keeps it`() {
        assertEquals(KeyEvent.KEYCODE_BUTTON_A, BindableKeys.resolveKeyCode(KeyEvent.KEYCODE_BUTTON_A, 304))
        assertEquals(KeyEvent.KEYCODE_DPAD_LEFT, BindableKeys.resolveKeyCode(KeyEvent.KEYCODE_DPAD_LEFT, 105))
    }

    @Test
    fun `D-pad buttons with no key code become the D-pad keys`() {
        assertEquals(KeyEvent.KEYCODE_DPAD_UP, BindableKeys.resolveKeyCode(KeyEvent.KEYCODE_UNKNOWN, 544))
        assertEquals(KeyEvent.KEYCODE_DPAD_DOWN, BindableKeys.resolveKeyCode(KeyEvent.KEYCODE_UNKNOWN, 545))
        assertEquals(KeyEvent.KEYCODE_DPAD_LEFT, BindableKeys.resolveKeyCode(KeyEvent.KEYCODE_UNKNOWN, 546))
        assertEquals(KeyEvent.KEYCODE_DPAD_RIGHT, BindableKeys.resolveKeyCode(KeyEvent.KEYCODE_UNKNOWN, 547))
    }

    @Test
    fun `other buttons with no key code each get their own code`() {
        val one = BindableKeys.resolveKeyCode(KeyEvent.KEYCODE_UNKNOWN, 700)
        val two = BindableKeys.resolveKeyCode(KeyEvent.KEYCODE_UNKNOWN, 701)
        assertEquals(BindableKeys.SCAN_CODE_BASE + 700, one)
        assertTrue(one != two)
        assertFalse(BindableKeys.isBindable(one))
        assertTrue(BindableKeys.isMappableUnlisted(one, fromExternalDevice = true))
    }

    @Test
    fun `no key code and no hardware number stays as it is`() {
        assertEquals(KeyEvent.KEYCODE_UNKNOWN, BindableKeys.resolveKeyCode(KeyEvent.KEYCODE_UNKNOWN, 0))
    }
}
