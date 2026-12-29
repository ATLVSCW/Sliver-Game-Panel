package com.sliver.gamepanel.boot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.sliver.gamepanel.data.SettingsRepository
import com.sliver.gamepanel.service.OverlayService
import com.sliver.gamepanel.tile.AccessibilityAutoSwitch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val TAG = "BootCompletedReceiver"

/**
 * Reboot-resume (toggle-revamp task 8, AC10, Goal 7): restarts the sliver overlay after a device
 * reboot if it was toggled on beforehand.
 *
 * Nothing else in the app listens for `BOOT_COMPLETED` or otherwise persists "should the sliver
 * currently be on" across a process death — [com.sliver.gamepanel.service.OverlayServiceState]
 * .isRunning is an in-memory `StateFlow` that dies with the process. Task 1 added
 * [com.sliver.gamepanel.data.model.Settings.sliverEnabled] as exactly that durable signal,
 * written by [com.sliver.gamepanel.tile.SliverTileService] on every tile tap; this receiver is
 * its only reader.
 *
 * Reuses [OverlayService.manualShowIntent] — the tile's own start path — rather than inventing a
 * second way to start the overlay service outside of its own lifecycle (see plan.md's "Key
 * decision"), keeping exactly one start path in the app.
 *
 * `BroadcastReceiver.onReceive` must return promptly (no suspending work directly in it), but
 * [SettingsRepository.currentSettings] is a suspending DataStore read. [goAsync] extends the
 * receiver's lifetime past `onReceive` returning so the process isn't killed before the coroutine
 * launched here finishes; the receiver's own short-lived [CoroutineScope] is cancelled implicitly
 * once its single coroutine completes (nothing else uses it). `pendingResult.finish()` runs
 * unconditionally after the `runCatching` block (whose failure branch only logs, never rethrows),
 * so it always executes and signals the system this receiver is done.
 */
class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope.launch {
            runCatching {
                val settingsRepository = SettingsRepository(appContext)
                val sliverEnabled = settingsRepository.currentSettings().sliverEnabled
                if (sliverEnabled) {
                    Log.i(TAG, "sliverEnabled=true at boot — restarting overlay")
                    AccessibilityAutoSwitch.enableIfAllowed(appContext)
                    ContextCompat.startForegroundService(appContext, OverlayService.manualShowIntent(appContext))
                } else {
                    Log.i(TAG, "sliverEnabled=false at boot — leaving overlay off")
                }
            }.onFailure { Log.w(TAG, "Failed to resume sliver on boot", it) }
            pendingResult.finish()
        }
    }
}
