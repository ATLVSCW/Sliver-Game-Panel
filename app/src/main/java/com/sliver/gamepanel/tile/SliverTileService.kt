package com.sliver.gamepanel.tile

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import androidx.core.content.ContextCompat
import com.sliver.gamepanel.data.SettingsRepository
import com.sliver.gamepanel.service.OverlayService
import com.sliver.gamepanel.service.OverlayServiceState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

private const val TAG = "SliverTileService"

/**
 * QuickSettings tile: the sole primary way to show/hide the sliver overlay (toggle-revamp task 1,
 * replacing the retired "watched app" auto-show model). Declared in the manifest with the required
 * `BIND_QUICK_SETTINGS_TILE` permission + `QS_TILE` intent-filter — see `AndroidManifest.xml`.
 *
 * ## Toggle semantics
 *
 * Tapping the tile toggles [OverlayService]'s overall running state via
 * [OverlayServiceState.isRunning]: if an `OverlayService` instance is currently up, a tap stops it
 * outright; otherwise a tap starts one ([OverlayService.manualShowIntent]). This live in-memory
 * flow remains the source of truth for the running overlay itself. Alongside that start/stop, each
 * tap also persists the new desired state to [Settings.sliverEnabled] via [SettingsRepository] —
 * not needed for the toggle itself, but read by the reboot-resume receiver (added in a later task)
 * so the sliver's on/off state survives a process death or device restart.
 *
 * ## Active/inactive reflection
 *
 * [OverlayServiceState.isRunning] is collected live while the tile is visible
 * ([onStartListening] / [onStopListening]), mirroring the `CoroutineScope` + `collect` pattern
 * already established elsewhere in the app, rather than only reading it once — the overlay's
 * running state can change for reasons outside this tile's own taps, and the tile should reflect
 * that live, not just immediately after its own last tap.
 */
class SliverTileService : TileService() {

    private var scope: CoroutineScope? = null

    private val settingsRepository: SettingsRepository by lazy { SettingsRepository(applicationContext) }

    override fun onStartListening() {
        super.onStartListening()
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        s.launch {
            OverlayServiceState.isRunning.collect { running ->
                applyTileState(running)
            }
        }
    }

    override fun onStopListening() {
        super.onStopListening()
        scope?.cancel()
        scope = null
    }

    override fun onClick() {
        super.onClick()
        val wasRunning = OverlayServiceState.isRunning.value
        val nowRunning = !wasRunning
        if (wasRunning) {
            Log.i(TAG, "Tile tapped while overlay running — stopping")
            stopService(OverlayService.stopIntent(this))
        } else {
            Log.i(TAG, "Tile tapped while overlay stopped — starting")
            ContextCompat.startForegroundService(this, OverlayService.manualShowIntent(this))
        }
        // Persist the new desired state (task 1, AC10 groundwork) so a reboot-resume receiver has
        // something durable to read later — the live toggle above is unaffected by this write.
        scope?.launch {
            settingsRepository.updateSettings { it.copy(sliverEnabled = nowRunning) }
        }
        // Reflect the new state immediately rather than waiting for the next
        // OverlayServiceState emission (service start/stop is not perfectly instantaneous, but the
        // tile should feel responsive to the tap that caused it). The live collector in
        // onStartListening will correct this if the actual service start/stop ends up failing.
        applyTileState(running = nowRunning)
    }

    private fun applyTileState(running: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Sliver Game Panel"
        tile.subtitle = if (running) "Showing" else "Show sliver"
        tile.updateTile()
    }
}
