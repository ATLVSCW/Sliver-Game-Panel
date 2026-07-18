package com.peteybytes.sliver.tile

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import androidx.core.content.ContextCompat
import com.peteybytes.sliver.service.OverlayService
import com.peteybytes.sliver.service.OverlayServiceState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

private const val TAG = "SliverTileService"

/**
 * QuickSettings tile (task 16, AC7): the manual-show fallback for when Accessibility is denied
 * (so [com.peteybytes.sliver.service.SliverAccessibilityService] can never fire and start
 * [OverlayService] on its own). Declared in the manifest with the required
 * `BIND_QUICK_SETTINGS_TILE` permission + `QS_TILE` intent-filter — see `AndroidManifest.xml`.
 *
 * ## Not gated on accessibility state
 *
 * Per this task's brief, tapping the tile force-shows the sliver "even with no watched app
 * foreground and no accessibility service running" — this is deliberately *not* conditioned on
 * [com.peteybytes.sliver.ui.config.isSliverAccessibilityServiceEnabled]. The tile is a general
 * manual-show affordance; it works whether accessibility is granted or denied, matching AC7's
 * literal wording ("the sliver is still showable via a quick-settings/notification tile" when
 * accessibility is denied) without adding a redundant gate that would only make the tile *less*
 * useful in the one case (accessibility already enabled, user just wants the sliver up right now
 * without opening a watched app) it costs nothing to also support.
 *
 * ## Toggle semantics (this task's own UX call, documented per the task brief's instruction)
 *
 * Tapping the tile toggles [OverlayService]'s overall running state, not specifically "this tile's
 * own manual session": if *any* `OverlayService` instance is currently up — whether started
 * normally (a watched app is foreground, task 6) or manually (a prior tile/notification tap) — a
 * tap stops it outright; otherwise a tap starts a fresh manual session
 * ([OverlayService.manualShowIntent]). This was chosen over a design that only ever toggles the
 * tile's "own" manual session (leaving a normal accessibility-triggered session untouched) because
 * distinguishing "did I, the tile, start the currently-running instance" from "did accessibility
 * start it" would require carrying that provenance across the toggle decision, adding real
 * complexity for a corner case (accessibility enabled AND a watched app already foreground AND the
 * user also taps the tile) that isn't this task's core scenario (AC7's whole premise is
 * accessibility *denied*, in which case only the tile/notification path can ever be running at
 * all, and the simpler "toggle the overlay's visibility outright" semantics are exactly correct).
 * A user who taps the tile while a normal session is already up gets the overlay dismissed, which
 * is a reasonable, predictable "make it go away" interpretation of tapping an active tile.
 *
 * ## Active/inactive reflection
 *
 * [OverlayServiceState.isRunning] (task 16, a new in-process `StateFlow` bridge — see that
 * object's doc comment) is collected live while the tile is visible ([onStartListening] /
 * [onStopListening]), mirroring the `CoroutineScope` + `collect` pattern already established by
 * [com.peteybytes.sliver.service.SliverAccessibilityService] and [OverlayService] themselves,
 * rather than only reading it once — the overlay's running state can change for reasons outside
 * this tile's own taps (a watched app entering/leaving foreground while the QS panel happens to be
 * open), and the tile should reflect that live, not just immediately after its own last tap.
 */
class SliverTileService : TileService() {

    private var scope: CoroutineScope? = null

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
        if (wasRunning) {
            Log.i(TAG, "Tile tapped while overlay running — stopping")
            stopService(OverlayService.stopIntent(this))
        } else {
            Log.i(TAG, "Tile tapped while overlay stopped — starting manual-show session")
            ContextCompat.startForegroundService(this, OverlayService.manualShowIntent(this))
        }
        // Reflect the new state immediately rather than waiting for the next
        // OverlayServiceState emission (service start/stop is not perfectly instantaneous, but the
        // tile should feel responsive to the tap that caused it). The live collector in
        // onStartListening will correct this if the actual service start/stop ends up failing.
        applyTileState(running = !wasRunning)
    }

    private fun applyTileState(running: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Sliver"
        tile.subtitle = if (running) "Showing" else "Show sliver"
        tile.updateTile()
    }
}
