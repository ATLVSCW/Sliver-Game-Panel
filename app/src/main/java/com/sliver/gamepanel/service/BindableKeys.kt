package com.sliver.gamepanel.service

import android.view.KeyEvent

/**
 * The one list of keys that button mapping works with. Shared by the placement editor (which keys
 * a new circle can be bound to) and [KeyCaptureResolver] (which keys are consumed during play), so
 * the two always agree.
 *
 * Two groups:
 *
 *  1. **Controller keys:** gamepad buttons and the D-pad.
 *  2. **Keyboard keys:** every key that normally comes on a keyboard: letters, the number row,
 *     the number pad, F1 to F12, Space, Enter, Tab, Escape, Backspace, the punctuation keys, the
 *     navigation keys (Insert, Delete, Home, End, Page Up, Page Down), the modifier keys (Shift,
 *     Ctrl, Alt, Meta/Windows, Fn, Caps Lock, Num Lock, Scroll Lock), Print Screen, Pause, the
 *     Menu key, and the media and volume keys. Keyboard arrow keys arrive as the D-pad keycodes, so
 *     they are covered by group 1.
 *
 * The physical keyboard's Home key (KEYCODE_MOVE_HOME) and Escape are mappable. Left out: the
 * Android Back key and the power key (Android never lets an app catch power), and the Android
 * system Home key (KEYCODE_HOME), which is not a keyboard key. A modifier key used alone or in a
 * combo works like any other key.
 *
 * A mapped keyboard key is consumed while mapping is on, the same as a mapped controller button,
 * so it will not type. Turning mapping off (Mapping tab switch) lets every key through again.
 *
 * Only `KeyEvent.KEYCODE_*` constants are referenced here. They are compile-time constants, so
 * this object stays usable from plain-JVM unit tests.
 */
object BindableKeys {

    private val CONTROLLER_KEYCODES: Set<Int> = setOf(
        // Standard gamepad buttons (KeyEvent.isGamepadButton's core set).
        KeyEvent.KEYCODE_BUTTON_A,
        KeyEvent.KEYCODE_BUTTON_B,
        KeyEvent.KEYCODE_BUTTON_C,
        KeyEvent.KEYCODE_BUTTON_X,
        KeyEvent.KEYCODE_BUTTON_Y,
        KeyEvent.KEYCODE_BUTTON_Z,
        KeyEvent.KEYCODE_BUTTON_L1,
        KeyEvent.KEYCODE_BUTTON_R1,
        KeyEvent.KEYCODE_BUTTON_L2,
        KeyEvent.KEYCODE_BUTTON_R2,
        KeyEvent.KEYCODE_BUTTON_THUMBL,
        KeyEvent.KEYCODE_BUTTON_THUMBR,
        KeyEvent.KEYCODE_BUTTON_START,
        KeyEvent.KEYCODE_BUTTON_SELECT,
        KeyEvent.KEYCODE_BUTTON_MODE,
        // Generic gamepad buttons BUTTON_1..BUTTON_16.
        KeyEvent.KEYCODE_BUTTON_1,
        KeyEvent.KEYCODE_BUTTON_2,
        KeyEvent.KEYCODE_BUTTON_3,
        KeyEvent.KEYCODE_BUTTON_4,
        KeyEvent.KEYCODE_BUTTON_5,
        KeyEvent.KEYCODE_BUTTON_6,
        KeyEvent.KEYCODE_BUTTON_7,
        KeyEvent.KEYCODE_BUTTON_8,
        KeyEvent.KEYCODE_BUTTON_9,
        KeyEvent.KEYCODE_BUTTON_10,
        KeyEvent.KEYCODE_BUTTON_11,
        KeyEvent.KEYCODE_BUTTON_12,
        KeyEvent.KEYCODE_BUTTON_13,
        KeyEvent.KEYCODE_BUTTON_14,
        KeyEvent.KEYCODE_BUTTON_15,
        KeyEvent.KEYCODE_BUTTON_16,
        // D-pad. Keyboard arrow keys also arrive as these.
        KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER,
    )

    private val KEYBOARD_KEYCODES: Set<Int> = buildSet {
        // Letters A to Z (KEYCODE_A..KEYCODE_Z are consecutive).
        addAll(KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z)
        // Number row 0 to 9 (KEYCODE_0..KEYCODE_9 are consecutive).
        addAll(KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9)
        // Number pad 0 to 9 (KEYCODE_NUMPAD_0..KEYCODE_NUMPAD_9 are consecutive).
        addAll(KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9)
        // F1 to F12 (KEYCODE_F1..KEYCODE_F12 are consecutive).
        addAll(KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12)
        addAll(
            listOf(
                KeyEvent.KEYCODE_SPACE,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER,
                KeyEvent.KEYCODE_TAB,
                KeyEvent.KEYCODE_ESCAPE,
                KeyEvent.KEYCODE_MINUS,
                KeyEvent.KEYCODE_EQUALS,
                KeyEvent.KEYCODE_LEFT_BRACKET,
                KeyEvent.KEYCODE_RIGHT_BRACKET,
                KeyEvent.KEYCODE_BACKSLASH,
                KeyEvent.KEYCODE_SEMICOLON,
                KeyEvent.KEYCODE_APOSTROPHE,
                KeyEvent.KEYCODE_COMMA,
                KeyEvent.KEYCODE_PERIOD,
                KeyEvent.KEYCODE_SLASH,
                KeyEvent.KEYCODE_GRAVE,
                KeyEvent.KEYCODE_NUMPAD_ADD,
                KeyEvent.KEYCODE_NUMPAD_SUBTRACT,
                KeyEvent.KEYCODE_NUMPAD_MULTIPLY,
                KeyEvent.KEYCODE_NUMPAD_DIVIDE,
                KeyEvent.KEYCODE_NUMPAD_DOT,
                KeyEvent.KEYCODE_INSERT,
                KeyEvent.KEYCODE_FORWARD_DEL,
                KeyEvent.KEYCODE_MOVE_HOME,
                KeyEvent.KEYCODE_MOVE_END,
                KeyEvent.KEYCODE_PAGE_UP,
                KeyEvent.KEYCODE_PAGE_DOWN,
                KeyEvent.KEYCODE_DEL,
                KeyEvent.KEYCODE_NUMPAD_EQUALS,
                KeyEvent.KEYCODE_NUMPAD_COMMA,
                KeyEvent.KEYCODE_NUMPAD_LEFT_PAREN,
                KeyEvent.KEYCODE_NUMPAD_RIGHT_PAREN,
                // Modifier and lock keys.
                KeyEvent.KEYCODE_SHIFT_LEFT,
                KeyEvent.KEYCODE_SHIFT_RIGHT,
                KeyEvent.KEYCODE_CTRL_LEFT,
                KeyEvent.KEYCODE_CTRL_RIGHT,
                KeyEvent.KEYCODE_ALT_LEFT,
                KeyEvent.KEYCODE_ALT_RIGHT,
                KeyEvent.KEYCODE_META_LEFT,
                KeyEvent.KEYCODE_META_RIGHT,
                KeyEvent.KEYCODE_FUNCTION,
                KeyEvent.KEYCODE_CAPS_LOCK,
                KeyEvent.KEYCODE_NUM_LOCK,
                KeyEvent.KEYCODE_SCROLL_LOCK,
                // Print Screen, Pause/Break, and the Menu (context) key.
                KeyEvent.KEYCODE_SYSRQ,
                KeyEvent.KEYCODE_BREAK,
                KeyEvent.KEYCODE_MENU,
                // Media and volume keys.
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_MEDIA_PLAY,
                KeyEvent.KEYCODE_MEDIA_PAUSE,
                KeyEvent.KEYCODE_MEDIA_STOP,
                KeyEvent.KEYCODE_MEDIA_NEXT,
                KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                KeyEvent.KEYCODE_MEDIA_REWIND,
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                KeyEvent.KEYCODE_VOLUME_UP,
                KeyEvent.KEYCODE_VOLUME_DOWN,
                KeyEvent.KEYCODE_VOLUME_MUTE,
                KeyEvent.KEYCODE_MUTE,
            ),
        )
    }

    /** True if [keyCode] can be bound to a circle and consumed during play. */
    fun isBindable(keyCode: Int): Boolean =
        keyCode in CONTROLLER_KEYCODES || keyCode in KEYBOARD_KEYCODES || keyCode in StickKeys.STICK_CODES

    /**
     * Android's own system keys: Back, Home, Recents, and Power. These are never mapped, even when
     * they come from a controller, so the tablet's own navigation always keeps working.
     */
    private val SYSTEM_KEYCODES: Set<Int> = setOf(
        KeyEvent.KEYCODE_BACK,
        KeyEvent.KEYCODE_HOME,
        KeyEvent.KEYCODE_APP_SWITCH,
        KeyEvent.KEYCODE_POWER,
    )

    /** True if [keyCode] is one of Android's system keys (Back, Home, Recents, Power). */
    fun isSystemKey(keyCode: Int): Boolean = keyCode in SYSTEM_KEYCODES

    /**
     * True if a key that is not on the lists above can still be mapped: it came from a controller or
     * other plugged-in or Bluetooth device ([fromExternalDevice]) and is not a system key. This is how
     * buttons with no standard name (like extra buttons in the middle of some controllers) can be
     * mapped. Such a button shows as "Unknown 1", "Unknown 2", and so on ([UnknownButtonNumbers]).
     */
    fun isMappableUnlisted(keyCode: Int, fromExternalDevice: Boolean): Boolean =
        fromExternalDevice && !isBindable(keyCode) && !isSystemKey(keyCode)

    /**
     * The code to use for a key event, from its Android key code and its hardware button number
     * ([scanCode]).
     *
     * Android gives some buttons no key code (code 0). All such buttons then look like the same
     * button, although their hardware numbers differ. Example: a Nintendo Switch Pro Controller's
     * D-pad arrives as four buttons with code 0. So when the key code is 0:
     *
     * 1. The four D-pad hardware numbers (Linux `BTN_DPAD_UP` to `BTN_DPAD_RIGHT`) become the normal
     *    D-pad key codes, so they map and show like any other D-pad.
     * 2. Any other button gets a code of its own, [SCAN_CODE_BASE] plus its hardware number, well
     *    above every Android key code and the stick codes in [StickKeys]. It shows as "Unknown 1",
     *    "Unknown 2", and so on.
     *
     * A button that has a key code keeps it, so nothing changes for it.
     */
    fun resolveKeyCode(keyCode: Int, scanCode: Int): Int {
        if (keyCode != KeyEvent.KEYCODE_UNKNOWN) return keyCode
        return when {
            scanCode == SCAN_DPAD_UP -> KeyEvent.KEYCODE_DPAD_UP
            scanCode == SCAN_DPAD_DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
            scanCode == SCAN_DPAD_LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
            scanCode == SCAN_DPAD_RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
            scanCode > 0 -> SCAN_CODE_BASE + scanCode
            else -> keyCode
        }
    }

    /** Added to a hardware button number to make the code of a button Android gave no key code. */
    const val SCAN_CODE_BASE = 0x20000

    private const val SCAN_DPAD_UP = 544
    private const val SCAN_DPAD_DOWN = 545
    private const val SCAN_DPAD_LEFT = 546
    private const val SCAN_DPAD_RIGHT = 547

    /** True if [keyCode] is one of the keyboard keys (not a controller button or D-pad key). */
    fun isKeyboardKey(keyCode: Int): Boolean = keyCode in KEYBOARD_KEYCODES
}
