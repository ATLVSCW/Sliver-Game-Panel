package com.sliver.gamepanel.service

import android.view.KeyEvent

/**
 * Stick and D-pad directions as bindable "keys".
 *
 * Controller sticks, and the D-pad on many controllers (for example the DualShock), are not
 * buttons: they report movement (axes), not key presses. Android turns the left stick and the D-pad
 * into arrow presses inside the focused app, after Sliver could see them, and does nothing with the
 * right stick. To bind them, Sliver reads the movement itself and turns each direction into a
 * press and release of a code below, so the rest of the mapping code treats them like buttons.
 *
 * 1. D-pad directions use the normal `KEYCODE_DPAD_*` codes, so a D-pad that sends real key
 *    presses and one that sends movement bind the same way.
 * 2. Stick directions use codes well above every Android keycode, so they never clash.
 */
object StickKeys {
    const val LEFT_STICK_UP = 0x10001
    const val LEFT_STICK_DOWN = 0x10002
    const val LEFT_STICK_LEFT = 0x10003
    const val LEFT_STICK_RIGHT = 0x10004
    const val RIGHT_STICK_UP = 0x10011
    const val RIGHT_STICK_DOWN = 0x10012
    const val RIGHT_STICK_LEFT = 0x10013
    const val RIGHT_STICK_RIGHT = 0x10014

    val STICK_CODES: Set<Int> = setOf(
        LEFT_STICK_UP, LEFT_STICK_DOWN, LEFT_STICK_LEFT, LEFT_STICK_RIGHT,
        RIGHT_STICK_UP, RIGHT_STICK_DOWN, RIGHT_STICK_LEFT, RIGHT_STICK_RIGHT,
    )

    val DPAD_CODES: Set<Int> = setOf(
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
    )

    /** True if a binding uses a stick or D-pad direction, so Sliver needs to read controller movement. */
    fun needsMovement(keycodes: Collection<Int>): Boolean =
        keycodes.any { it in STICK_CODES || it in DPAD_CODES }

    /** Short name shown in the button-placing screen, or null if [code] is not a stick direction. */
    fun glyph(code: Int): String? = when (code) {
        LEFT_STICK_UP -> "L↑"
        LEFT_STICK_DOWN -> "L↓"
        LEFT_STICK_LEFT -> "L←"
        LEFT_STICK_RIGHT -> "L→"
        RIGHT_STICK_UP -> "R↑"
        RIGHT_STICK_DOWN -> "R↓"
        RIGHT_STICK_LEFT -> "R←"
        RIGHT_STICK_RIGHT -> "R→"
        else -> null
    }
}

/**
 * Turns raw stick and D-pad movement into direction presses and releases. Pure (no Android input
 * classes), so it can be unit-tested.
 *
 * A stick direction counts as pressed once the stick is pushed past [PRESS_AT] that way, and as
 * released once it comes back under [RELEASE_AT]. The gap stops a stick resting near the edge from
 * flickering on and off.
 *
 * Axis values follow Android: -1 is left or up, +1 is right or down.
 */
class StickDirectionTracker {

    private val down = LinkedHashSet<Int>()

    /** One change: [code] went down ([pressed] true) or came up. */
    data class Change(val code: Int, val pressed: Boolean)

    /**
     * Feeds the newest axis values and returns what changed since the last call. Pass 0 for any
     * axis the controller does not have.
     */
    fun update(
        leftX: Float,
        leftY: Float,
        rightX: Float,
        rightY: Float,
        hatX: Float,
        hatY: Float,
    ): List<Change> {
        val changes = ArrayList<Change>()
        axis(leftY, StickKeys.LEFT_STICK_UP, StickKeys.LEFT_STICK_DOWN, changes)
        axis(leftX, StickKeys.LEFT_STICK_LEFT, StickKeys.LEFT_STICK_RIGHT, changes)
        axis(rightY, StickKeys.RIGHT_STICK_UP, StickKeys.RIGHT_STICK_DOWN, changes)
        axis(rightX, StickKeys.RIGHT_STICK_LEFT, StickKeys.RIGHT_STICK_RIGHT, changes)
        axis(hatY, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, changes)
        axis(hatX, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, changes)
        return changes
    }

    /** Forgets everything held and returns the codes that were down, so the caller can release them. */
    fun reset(): List<Int> {
        val held = down.toList()
        down.clear()
        return held
    }

    private fun axis(value: Float, negativeCode: Int, positiveCode: Int, out: MutableList<Change>) {
        step(negativeCode, if (negativeCode in down) value < -RELEASE_AT else value <= -PRESS_AT, out)
        step(positiveCode, if (positiveCode in down) value > RELEASE_AT else value >= PRESS_AT, out)
    }

    private fun step(code: Int, nowDown: Boolean, out: MutableList<Change>) {
        val wasDown = code in down
        if (nowDown && !wasDown) {
            down.add(code)
            out.add(Change(code, pressed = true))
        } else if (!nowDown && wasDown) {
            down.remove(code)
            out.add(Change(code, pressed = false))
        }
    }

    companion object {
        const val PRESS_AT = 0.6f
        const val RELEASE_AT = 0.35f
    }
}
