package com.peteybytes.sliver.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-process bridge exposing [OverlayService]'s own running state to components that cannot
 * observe the `Service` instance directly: [com.peteybytes.sliver.tile.SliverTileService], which
 * is the sole primary control for showing/hiding the sliver (toggle-revamp task 1) — it reflects
 * tile active/inactive state and decides toggle direction from [isRunning]. Same "plain in-process
 * singleton `StateFlow`, no DI" rationale as [com.peteybytes.sliver.foreground.AppState] (see that
 * class's doc comment) — both components run in the same app process, so no IPC is needed.
 *
 * [isRunning] is true whenever an `OverlayService` instance exists — this is exactly what the QS
 * tile needs to decide "tapping now should stop the overlay" vs. "tapping now should start it".
 */
object OverlayServiceState {
    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    /** Called from [OverlayService.onCreate]. */
    fun onServiceCreated() {
        _isRunning.value = true
    }

    /** Called from [OverlayService.onDestroy]. */
    fun onServiceDestroyed() {
        _isRunning.value = false
    }
}
