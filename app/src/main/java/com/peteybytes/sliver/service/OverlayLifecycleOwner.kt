package com.peteybytes.sliver.service

import android.view.View
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * Lifecycle/SavedState/ViewModelStore context for a Compose [ComposeView] hosted directly in a
 * `WindowManager` window (i.e. with no host Activity to supply these owners).
 *
 * ## Why this exists (ADR-0001)
 *
 * A `ComposeView` normally discovers its [LifecycleOwner], [SavedStateRegistryOwner], and
 * [ViewModelStoreOwner] by walking up the view tree to the hosting Activity/Fragment. When we add
 * a `ComposeView` to a raw `WindowManager` window there is no such host, so those owners are
 * absent — and Compose's `AbstractComposeView` refuses to start composition (or crashes on the
 * first recomposition / on state restoration) without at least a lifecycle and saved-state owner.
 * The observed failure mode is exactly the "blank overlay or crash on recomposition" called out in
 * ADR-0001.
 *
 * The fix is to supply all three owners manually via the `ViewTree*` setters *before* the view is
 * attached to the window, and to drive the [LifecycleRegistry] up to [Lifecycle.State.RESUMED] so
 * Compose considers the view started/resumed and will both render and stay interactive.
 *
 * ## Reuse
 *
 * This is deliberately generic: one instance is created per overlay window. It is used for the
 * collapsed-sliver window in task 7 and is designed to be reused verbatim for the shelf/drawer
 * window in tasks 9/10 — construct a second instance, [attachTo] the second [ComposeView], done.
 * Nothing here assumes there is only one window.
 *
 * ## Lifecycle transitions
 *
 * - [attachTo] wires the owners onto the view, restores saved state, then moves the lifecycle
 *   CREATED -> STARTED -> RESUMED. `ON_CREATE` must fire *after* `performRestore` per the
 *   SavedState contract; `STARTED`/`RESUMED` are what make Compose actually draw and accept input.
 * - [destroy] moves the lifecycle down to DESTROYED and clears the [ViewModelStore]. After this the
 *   owner must not be reused; create a fresh instance for a new window.
 */
class OverlayLifecycleOwner :
    LifecycleOwner,
    SavedStateRegistryOwner,
    ViewModelStoreOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    override val viewModelStore: ViewModelStore = ViewModelStore()

    /**
     * Attaches this owner to [view] and drives it to RESUMED. Call once, before the view is added
     * to the `WindowManager`. There is no persisted Bundle to restore for an overlay window (its
     * state is ephemeral and dies with the service), so [performRestore] is passed `null`.
     *
     * [view] must be the actual root added to the `WindowManager` (the view with no parent once
     * attached) — the `ViewTree*` owners are discovered by walking *up* from wherever Compose
     * looks them up, so setting them on anything other than the window root leaves the root
     * without an owner. When a `ComposeView` is wrapped in another `ViewGroup` for the window
     * (e.g. [ShelfWindowRoot]), attach to that wrapper, not the inner `ComposeView` — the wrapper
     * is what `WindowManager.addView` actually receives, so it's the wrapper that needs the tag.
     */
    fun attachTo(view: View) {
        // Restore saved state first — ON_CREATE must be dispatched only after this.
        savedStateRegistryController.performRestore(null)

        view.setViewTreeLifecycleOwner(this)
        view.setViewTreeSavedStateRegistryOwner(this)
        view.setViewTreeViewModelStoreOwner(this)

        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
    }

    /**
     * Tears the lifecycle down to DESTROYED and clears the ViewModel store. Call from the service's
     * teardown path, after the view has been (or is about to be) removed from the WindowManager.
     */
    fun destroy() {
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        viewModelStore.clear()
    }
}
