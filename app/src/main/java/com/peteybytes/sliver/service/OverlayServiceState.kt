package com.peteybytes.sliver.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-process bridge exposing [OverlayService]'s own running/manual-mode state to components that
 * cannot observe the `Service` instance directly: [com.peteybytes.sliver.tile.SliverTileService]
 * (task 16, reflects tile active/inactive state and decides toggle direction) and
 * [ManualShowNotifier] (task 16, decides whether the accessibility-denied notification's "Show
 * Sliver" action should still be offered). Same "plain in-process singleton `StateFlow`, no DI"
 * rationale as [com.peteybytes.sliver.foreground.AppState] (see that class's doc comment) — both
 * services/components run in the same app process, so no IPC is needed.
 *
 * ## Two independent booleans, not one enum
 *
 * [isRunning] is true whenever *any* `OverlayService` instance exists, regardless of what started
 * it (accessibility-triggered watched-app entry, task 6, or a manual tile/notification tap, task
 * 16) — this is exactly what the QS tile needs to decide "tapping now should stop the overlay"
 * vs. "tapping now should start it" (see [com.peteybytes.sliver.tile.SliverTileService]'s doc
 * comment for the chosen toggle semantics: the tile toggles the overlay's visibility outright,
 * independent of why it's currently showing).
 *
 * [isManualMode] additionally distinguishes *why* the currently-running instance (if any) was
 * started: true only when the most recent start `Intent` carried [OverlayService.EXTRA_MANUAL_MODE]
 * `= true` (tile/notification-triggered), false for a normal accessibility-triggered start. This
 * is what [OverlayService] threads down to [com.peteybytes.sliver.overlay.ShelfPanel]'s
 * `manualMode` param to decide whether the Mapping tab's "mapping is unavailable" explainer should
 * mention the manual-show/no-accessibility reason (AC7) — see that composable's doc comment.
 * Kept as a *separate* flow from [isRunning] (rather than a single 3-state enum) because
 * [isRunning] is meaningful even while [isManualMode] is stale/leftover-false immediately after
 * `onCreate` but before the first `onStartCommand` has run (see [OverlayService]'s own doc comment
 * on why `manualMode` can only be read starting from `onStartCommand`, not `onCreate`) — a single
 * enum would force an artificial third "starting up" state to model that gap; two booleans model
 * it naturally (running=true, manualMode=false-until-the-real-value-lands, which is already correct
 * for the non-manual case and self-corrects for the manual case within the same event loop turn,
 * well before any UI could observe the gap).
 */
object OverlayServiceState {
    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _isManualMode = MutableStateFlow(false)
    val isManualMode: StateFlow<Boolean> = _isManualMode.asStateFlow()

    /** Called from [OverlayService.onCreate]. */
    fun onServiceCreated() {
        _isRunning.value = true
    }

    /** Called from [OverlayService.onStartCommand] with that call's freshly-derived manual-mode flag. */
    fun updateManualMode(manual: Boolean) {
        _isManualMode.value = manual
    }

    /** Called from [OverlayService.onDestroy]. */
    fun onServiceDestroyed() {
        _isRunning.value = false
        _isManualMode.value = false
    }
}
