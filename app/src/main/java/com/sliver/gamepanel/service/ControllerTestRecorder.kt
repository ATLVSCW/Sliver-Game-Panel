package com.sliver.gamepanel.service

import android.content.Context
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.sliver.gamepanel.data.model.Target
import java.util.Locale
import kotlin.math.abs

/**
 * Writes controller input into [ControllerTestLog] in plain text. A testing tool: it only reads
 * events that Sliver already receives, and changes nothing about how they are handled.
 *
 * `where` says who received the event: "play" is the accessibility service (normal use), "setup" is
 * the button-placing screen while it waits for a button.
 */
object ControllerTestRecorder {

    /** The last movement values written for each controller and axis, to leave out repeats. */
    private val lastAxis = HashMap<Long, Float>()

    /** Turns the record on in test builds and leaves it off in official releases. */
    fun init(context: Context) {
        val version = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull()
        ControllerTestLog.enabled = ControllerTestLog.isTestBuild(version)
    }

    /** A real key event from Android. Held-key repeats are left out. */
    fun key(where: String, event: KeyEvent) {
        if (!ControllerTestLog.enabled) return
        if (event.repeatCount > 0) return
        val action = when (event.action) {
            KeyEvent.ACTION_DOWN -> "down"
            KeyEvent.ACTION_UP -> "up"
            else -> "action" + event.action
        }
        val text = "$where key $action ${codeName(event.keyCode)} scan=${event.scanCode}" +
            " dev=${event.deviceId} src=0x${Integer.toHexString(event.source)}" +
            " flags=0x${Integer.toHexString(event.flags)}"
        ControllerTestLog.note(SystemClock.uptimeMillis(), text)
    }

    /**
     * Controller movement. Written when any axis has moved by [MIN_CHANGE] or more since the last
     * line for that controller. The line lists every axis that is off center.
     */
    fun motion(where: String, event: MotionEvent) {
        if (!ControllerTestLog.enabled) return
        if ((event.source and InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK) return
        val device = event.device ?: return
        val ranges = device.motionRanges.filter {
            (it.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
        }
        var changed = false
        synchronized(lastAxis) {
            for (range in ranges) {
                val key = (event.deviceId.toLong() shl 32) or range.axis.toLong()
                val value = event.getAxisValue(range.axis)
                val last = lastAxis[key]
                if (last == null || abs(value - last) >= MIN_CHANGE) changed = true
            }
            if (!changed) return
            for (range in ranges) {
                val key = (event.deviceId.toLong() shl 32) or range.axis.toLong()
                lastAxis[key] = event.getAxisValue(range.axis)
            }
        }
        val text = StringBuilder("$where move dev=${event.deviceId}")
        var any = false
        for (range in ranges) {
            val value = event.getAxisValue(range.axis)
            if (abs(value) < OFF_CENTER) continue
            any = true
            text.append(' ').append(axisName(range.axis)).append('=').append(two(value))
        }
        if (!any) text.append(" all centered")
        ControllerTestLog.note(SystemClock.uptimeMillis(), text.toString())
    }

    /** A direction press or release that Sliver made from movement (see [StickDirectionTracker]). */
    fun direction(where: String, code: Int, pressed: Boolean) {
        if (!ControllerTestLog.enabled) return
        val text = "$where direction " + (if (pressed) "press " else "release ") + codeName(code)
        ControllerTestLog.note(SystemClock.uptimeMillis(), text)
    }

    /** What each button of the active profile is set to, one line per button. */
    fun describeBindings(targets: List<Target>): String {
        if (targets.isEmpty()) return "(no buttons in this profile)"
        val out = StringBuilder()
        targets.forEachIndexed { index, t ->
            out.append(index + 1).append(". ").append(t.action.name)
            if (!t.label.isNullOrBlank()) out.append(" \"").append(t.label).append('"')
            part(out, "buttons", t.keycodes)
            t.mouseStick?.let { out.append(" stick=").append(it.name) }
            part(out, "leftClick", t.mouseLeftClick)
            part(out, "rightClick", t.mouseRightClick)
            part(out, "back", t.mouseBack)
            part(out, "zoomIn", t.mouseZoomIn)
            part(out, "zoomOut", t.mouseZoomOut)
            part(out, "home", t.systemHome)
            part(out, "recents", t.systemRecents)
            part(out, "sysBack", t.systemBack)
            part(out, "swipeLeft", t.swipeLeft)
            part(out, "swipeRight", t.swipeRight)
            part(out, "volumeUp", t.volumeUp)
            part(out, "volumeDown", t.volumeDown)
            out.append('\n')
        }
        return out.toString()
    }

    /** Every connected controller or keyboard: its name, IDs, and movement axes with their ranges. */
    fun describeDevices(): String {
        val out = StringBuilder()
        for (id in InputDevice.getDeviceIds()) {
            val device = InputDevice.getDevice(id) ?: continue
            if (!device.isExternal) continue
            out.append("device ").append(id).append(": ").append(device.name)
                .append(" vendor=0x").append(Integer.toHexString(device.vendorId))
                .append(" product=0x").append(Integer.toHexString(device.productId))
                .append(" sources=0x").append(Integer.toHexString(device.sources)).append('\n')
            for (range in device.motionRanges) {
                if ((range.source and InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK) continue
                out.append("  axis ").append(axisName(range.axis))
                    .append(' ').append(two(range.min)).append("..").append(two(range.max))
                    .append(" flat=").append(two(range.flat)).append('\n')
            }
        }
        if (out.isEmpty()) out.append("(no controller connected)\n")
        return out.toString()
    }

    private fun part(out: StringBuilder, name: String, codes: Set<Int>) {
        if (codes.isEmpty()) return
        out.append(' ').append(name).append('=').append(codes.joinToString("+") { codeName(it) })
    }

    /** A key or direction code as a name plus its number, such as "DPAD_LEFT(21)". */
    fun codeName(code: Int): String {
        StickKeys.glyph(code)?.let { return "$it($code)" }
        if (code > BindableKeys.SCAN_CODE_BASE) return "scan" + (code - BindableKeys.SCAN_CODE_BASE) + "($code)"
        return KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_") + "($code)"
    }

    private fun axisName(axis: Int): String = MotionEvent.axisToString(axis).removePrefix("AXIS_")

    private fun two(v: Float): String = String.format(Locale.US, "%.2f", v)

    private const val MIN_CHANGE = 0.2f
    private const val OFF_CENTER = 0.05f
}
