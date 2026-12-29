package com.sliver.gamepanel.tile

import android.content.Context
import androidx.core.content.ContextCompat
import com.sliver.gamepanel.data.SettingsRepository
import com.sliver.gamepanel.service.OverlayService

/**
 * Turns Sliver on or off. Used by the quick settings tile and by the switch on the app's main
 * screen, so both work the same way.
 *
 * On starts the overlay service (the sliver and drawer). Off stops it, and with it everything
 * else: the accessibility service watches [com.sliver.gamepanel.service.OverlayServiceState.isRunning]
 * and, while it is false, maps nothing, hides the stick mouse, and stops filtering keys and
 * movement. The new state is also saved (`Settings.sliverEnabled`) so it comes back after a reboot.
 */
object SliverPower {

    fun set(context: Context, on: Boolean) {
        if (on) {
            // Optional: with the hand-granted permission, the accessibility service was switched
            // off when Sliver went off, so switch it back on first (see AccessibilityAutoSwitch).
            AccessibilityAutoSwitch.enableIfAllowed(context)
            ContextCompat.startForegroundService(context, OverlayService.manualShowIntent(context))
        } else {
            context.stopService(OverlayService.stopIntent(context))
        }
    }

    suspend fun save(context: Context, on: Boolean) {
        SettingsRepository(context.applicationContext).updateSettings { it.copy(sliverEnabled = on) }
    }
}
