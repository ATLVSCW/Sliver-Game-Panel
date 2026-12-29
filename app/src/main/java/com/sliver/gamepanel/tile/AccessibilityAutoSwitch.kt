package com.sliver.gamepanel.tile

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log
import com.sliver.gamepanel.ui.config.ACCESSIBILITY_SERVICE_COMPONENT
import com.sliver.gamepanel.ui.config.withAccessibilityServiceAdded

private const val TAG = "AccessibilityAutoSwitch"

/**
 * Optional "fully off when off".
 *
 * Android keeps every enabled accessibility service connected, so while Sliver's is enabled the
 * app's process stays alive even with Sliver switched off. An app can switch its own accessibility
 * service off, but only something holding `WRITE_SECURE_SETTINGS` can switch one on. Android never
 * grants that permission to an app that asks; the person grants it by hand, once, with ADB or a
 * Shizuku shell (see the manifest).
 *
 * With the permission: turning Sliver on switches the accessibility service on first
 * ([enableIfAllowed]), and turning Sliver off switches it off again (the service does that itself,
 * see `SliverAccessibilityService`). Without the permission nothing here does anything and the app
 * works as before: the service stays on until the person switches it off in Settings.
 */
object AccessibilityAutoSwitch {

    /** True when the person has granted `WRITE_SECURE_SETTINGS` by hand. */
    fun isAllowed(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Switches Sliver's own accessibility service on, if allowed. Adds Sliver's entry to Android's
     * list of enabled accessibility services and leaves every other entry as it is. Does nothing
     * when the permission is missing or the service is already on. Never throws.
     */
    fun enableIfAllowed(context: Context) {
        if (!isAllowed(context)) return
        runCatching {
            val resolver = context.contentResolver
            val current = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            val updated = withAccessibilityServiceAdded(current, ACCESSIBILITY_SERVICE_COMPONENT)
            if (updated != current.orEmpty()) {
                Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, updated)
                Log.i(TAG, "Accessibility service switched on")
            }
            if (Settings.Secure.getInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) != 1) {
                Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            }
        }.onFailure { Log.w(TAG, "Could not switch the accessibility service on", it) }
    }
}
