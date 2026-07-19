package com.peteybytes.sliver.foreground

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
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
 *
 * ## Second signal: [isPlacementEditorOpen] (task P4, opposite writer/reader direction)
 *
 * [isPlacementEditorOpen] rides the same in-process bridge but flows the *other* way:
 * `OverlayService` (which owns the P3 placement-editor window) is the writer, and
 * `SliverAccessibilityService`'s `onKeyEvent` filter (P4) is the reader. It exists to keep the
 * always-on gameplay key filter from fighting the editor's own focusable-window key capture:
 * because the accessibility InputFilter runs upstream of *all* window dispatch, `onKeyEvent` still
 * fires even while the focusable editor window has focus, so without this signal the filter could
 * consume (or double-handle) a key the editor's add-button prompt is trying to read. While this is
 * `true`, P4's filter passes every key through untouched — editing and playing are mutually
 * exclusive states. Kept on `AppState` (rather than a new singleton) because it is the same kind of
 * thing: a single in-process boolean bridging the same two same-process services with no IPC.
 *
 * ## Third signal: [tapFlashes] (task P5, a discrete event stream — NOT a StateFlow)
 *
 * [tapFlashes] carries "a bound controller press just dispatched a tap at this screen point — flash
 * it" from `SliverAccessibilityService` (writer, on the completing bound press) to `OverlayService`
 * (reader, which owns every overlay window and so is the only component that can actually render the
 * flash — the accessibility service has no `WindowManager` window of its own). It rides the same
 * in-process bridge for the same reason as the two signals above (both services, same process, no
 * IPC), but is deliberately a [MutableSharedFlow] event stream rather than a `StateFlow`: two bound
 * presses in a row at the *same* target must each produce a *separate* visible flash, and a
 * `StateFlow` would coalesce/dedupe identical consecutive values (and re-replay its last value to a
 * late collector — wrong for a one-shot "flash now" event). `replay = 0` so a flash is never
 * re-shown to a collector that subscribes after the fact; a small `extraBufferCapacity` with
 * [BufferOverflow.DROP_OLDEST] lets the writer's non-suspending [MutableSharedFlow.tryEmit] always
 * succeed from the key-dispatch thread without ever blocking it (a dropped flash under an
 * impossibly-fast press burst is a harmless missed *visual*, never a missed tap — the tap dispatch
 * is entirely independent of this flow).
 *
 * The confirmation-flash *setting* (`Settings.confirmationFlashEnabled`) is checked by the
 * accessibility service before it emits here, so an event on this flow always means "flash is
 * enabled AND a tap just fired" — `OverlayService` renders every event unconditionally.
 */
object AppState {
    private val _currentForegroundPackage = MutableStateFlow<String?>(null)
    val currentForegroundPackage: StateFlow<String?> = _currentForegroundPackage.asStateFlow()

    private val _isPlacementEditorOpen = MutableStateFlow(false)
    val isPlacementEditorOpen: StateFlow<Boolean> = _isPlacementEditorOpen.asStateFlow()

    private val _tapFlashes = MutableSharedFlow<TapFlashEvent>(
        replay = 0,
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val tapFlashes: SharedFlow<TapFlashEvent> = _tapFlashes.asSharedFlow()

    /**
     * Called by [com.peteybytes.sliver.service.SliverAccessibilityService] on a real foreground
     * transition. [pkg] is the newly foreground watched package's name, or `null` when leaving all
     * watched apps.
     */
    fun update(pkg: String?) {
        _currentForegroundPackage.value = pkg
    }

    /**
     * Called by [com.peteybytes.sliver.service.SliverAccessibilityService] right after it dispatches
     * a bound-press tap, **only when `Settings.confirmationFlashEnabled` is on** (see [tapFlashes]).
     * All coordinates are absolute screen pixels ([xPx]/[yPx] = tap center, [radiusPx] = the target
     * circle's radius, used to size the flash). Non-suspending [MutableSharedFlow.tryEmit] so it is
     * safe to call from the key-dispatch thread; the boolean result is ignored (a full buffer drops
     * the oldest pending flash, never blocks — see [tapFlashes]).
     */
    fun emitTapFlash(xPx: Float, yPx: Float, radiusPx: Float) {
        _tapFlashes.tryEmit(TapFlashEvent(xPx = xPx, yPx = yPx, radiusPx = radiusPx))
    }

    /**
     * Called by [com.peteybytes.sliver.service.OverlayService] when the P3 placement editor window
     * is added ([open] = true) and torn down ([open] = false). Read by
     * [com.peteybytes.sliver.service.SliverAccessibilityService]'s `onKeyEvent` to fully suspend the
     * gameplay key filter while the editor is open (see the class doc).
     */
    fun setPlacementEditorOpen(open: Boolean) {
        _isPlacementEditorOpen.value = open
    }
}

/**
 * One "flash a tap confirmation here" event carried by [AppState.tapFlashes] (task P5). All fields
 * are absolute screen pixels: [xPx]/[yPx] the tapped point (the target circle's denormalized
 * center), [radiusPx] the target's denormalized radius, so `OverlayService` can size the violet
 * flash to roughly match the mapped circle rather than a fixed size. A plain data holder (no Android
 * types) so it stays trivially constructible and testable.
 */
data class TapFlashEvent(
    val xPx: Float,
    val yPx: Float,
    val radiusPx: Float,
)
