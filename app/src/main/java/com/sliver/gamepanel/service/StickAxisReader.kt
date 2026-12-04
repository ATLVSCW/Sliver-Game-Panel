package com.sliver.gamepanel.service

import android.view.InputDevice
import android.view.MotionEvent

/**
 * Reads a controller movement event into [StickDirectionTracker]. Shared by the button-placing
 * screen (to assign a direction) and the accessibility service (to use it).
 *
 * The right stick is reported on different axes by different controllers: some use Z and RZ, others
 * RX and RY (where Z and RZ are the triggers). The pair whose range goes below zero is the stick,
 * since triggers only go from 0 up.
 *
 * @return the direction changes, or an empty list if [event] is not controller movement.
 */
fun StickDirectionTracker.update(event: MotionEvent): List<StickDirectionTracker.Change> {
    if ((event.source and InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK) return emptyList()
    if (event.action != MotionEvent.ACTION_MOVE) return emptyList()
    val device = event.device
    val (rxAxis, ryAxis) = rightStickAxes(device)
    return update(
        leftX = event.getAxisValue(MotionEvent.AXIS_X),
        leftY = event.getAxisValue(MotionEvent.AXIS_Y),
        rightX = if (rxAxis >= 0) event.getAxisValue(rxAxis) else 0f,
        rightY = if (ryAxis >= 0) event.getAxisValue(ryAxis) else 0f,
        hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X),
        hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y),
    )
}

internal fun rightStickAxes(device: InputDevice?): Pair<Int, Int> {
    if (device == null) return MotionEvent.AXIS_Z to MotionEvent.AXIS_RZ
    fun isStick(axis: Int): Boolean {
        val range = device.getMotionRange(axis, InputDevice.SOURCE_JOYSTICK) ?: return false
        return range.min < 0f
    }
    return when {
        isStick(MotionEvent.AXIS_Z) && isStick(MotionEvent.AXIS_RZ) -> MotionEvent.AXIS_Z to MotionEvent.AXIS_RZ
        isStick(MotionEvent.AXIS_RX) && isStick(MotionEvent.AXIS_RY) -> MotionEvent.AXIS_RX to MotionEvent.AXIS_RY
        else -> -1 to -1
    }
}
