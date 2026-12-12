package com.sliver.gamepanel.foreground

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-process bridge between [com.sliver.gamepanel.service.SliverAccessibilityService] and
 * [com.sliver.gamepanel.service.OverlayService] for two unrelated signals — [isPlacementEditorOpen]
 * and [tapFlashes]. (A third signal, `currentForegroundPackage`, used to bridge the accessibility
 * service's now-removed foreground-package detection to `OverlayService`'s start/stop and
 * notification text; toggle-revamp task 2 deleted that job entirely — see
 * `specs/sliver-toggle-revamp/plan.md`'s Reconciliation section — so this object now holds only the
 * two signals below.)
 *
 * Both services run in the same app process (see `specs/sliver/plan.md`'s "Inter-component
 * coupling" note), so a plain in-process singleton `StateFlow`/`SharedFlow` is sufficient — no
 * IPC/broadcasts needed. Kept as a bare `object` rather than a Hilt/DI-injected singleton since this
 * project has no DI framework and only two consumers.
 *
 * ## [isPlacementEditorOpen] (task P4)
 *
 * [isPlacementEditorOpen] flows from `OverlayService` (which owns the P3 placement-editor window,
 * the writer) to `SliverAccessibilityService`'s `onKeyEvent` filter (P4, the reader). It exists to
 * keep the always-on gameplay key filter from fighting the editor's own focusable-window key
 * capture: because the accessibility InputFilter runs upstream of *all* window dispatch, `onKeyEvent`
 * still fires even while the focusable editor window has focus, so without this signal the filter
 * could consume (or double-handle) a key the editor's add-button prompt is trying to read. While
 * this is `true`, P4's filter passes every key through untouched — editing and playing are mutually
 * exclusive states.
 *
 * ## [tapFlashes] (task P5, a discrete event stream — NOT a StateFlow)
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
    private val _isPlacementEditorOpen = MutableStateFlow(false)
    val isPlacementEditorOpen: StateFlow<Boolean> = _isPlacementEditorOpen.asStateFlow()

    private val _tapFlashes = MutableSharedFlow<TapFlashEvent>(
        replay = 0,
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val tapFlashes: SharedFlow<TapFlashEvent> = _tapFlashes.asSharedFlow()

    /**
     * Called by [com.sliver.gamepanel.service.SliverAccessibilityService] right after it dispatches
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
     * Called by [com.sliver.gamepanel.service.OverlayService] when the P3 placement editor window
     * is added ([open] = true) and torn down ([open] = false). Read by
     * [com.sliver.gamepanel.service.SliverAccessibilityService]'s `onKeyEvent` to fully suspend the
     * gameplay key filter while the editor is open (see the class doc).
     */
    /**
     * True while the shelf's profile-name text box is open. Key capture passes every key through
     * during that time, so a keyboard key that is mapped to a circle still types into the box.
     */
    private val _isShelfTextInputOpen = MutableStateFlow(false)
    val isShelfTextInputOpen: StateFlow<Boolean> = _isShelfTextInputOpen.asStateFlow()

    fun setShelfTextInputOpen(open: Boolean) {
        _isShelfTextInputOpen.value = open
    }

    /** True while the drawer (shelf) is showing, open or being dragged. The stick mouse stays on then, so it can be used on the drawer too. */
    private val _isShelfVisible = MutableStateFlow(false)
    val isShelfVisible: StateFlow<Boolean> = _isShelfVisible.asStateFlow()

    fun setShelfVisible(visible: Boolean) {
        _isShelfVisible.value = visible
    }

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
