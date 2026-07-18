package com.peteybytes.sliver.foreground

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-process bridge between [com.peteybytes.sliver.service.SliverAccessibilityService] (the sole
 * writer) and [com.peteybytes.sliver.service.OverlayService] (a reader, starting in task 7) for
 * "which watched app is currently in the foreground".
 *
 * Both services run in the same app process (see `specs/sliver/plan.md`'s "Inter-component
 * coupling" note), so a plain in-process singleton `StateFlow` is sufficient — no IPC/broadcasts
 * needed. Kept as a bare `object` rather than a Hilt/DI-injected singleton since this project has
 * no DI framework and only two consumers.
 *
 * Semantics: [currentForegroundPackage] holds the package name of the current foreground
 * **watched** app, or `null` when no watched app is foreground (i.e. the overlay should be
 * hidden/stopped). It is intentionally *not* "whatever package is foreground" — the accessibility
 * service only ever writes a non-null value when transitioning into a watched app, and writes
 * `null` on any transition away from a watched app (Home, an unwatched app, or a transient window
 * that got ignored). This keeps the contract simple for `OverlayService`: non-null means "show,
 * and this is the emulator name to display"; null means "hide/stop".
 */
object AppState {
    private val _currentForegroundPackage = MutableStateFlow<String?>(null)
    val currentForegroundPackage: StateFlow<String?> = _currentForegroundPackage.asStateFlow()

    /**
     * Called by [com.peteybytes.sliver.service.SliverAccessibilityService] on a real foreground
     * transition. [pkg] is the newly foreground watched package's name, or `null` when leaving all
     * watched apps.
     */
    fun update(pkg: String?) {
        _currentForegroundPackage.value = pkg
    }
}
