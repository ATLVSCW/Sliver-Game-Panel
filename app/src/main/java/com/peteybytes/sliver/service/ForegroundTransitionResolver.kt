package com.peteybytes.sliver.service

/**
 * Outcome of feeding one candidate foreground-window observation into
 * [ForegroundTransitionResolver.onWindowStateChanged].
 *
 * This is deliberately a closed, exhaustive result type (not booleans/nullable strings) so
 * callers — in practice just [SliverAccessibilityService] — can `when`-exhaust it and can't
 * accidentally forget to handle a case.
 */
sealed interface ForegroundTransition {
    /** The event was ignored: a transient window, a no-op repeat, or our own package. */
    data object Ignored : ForegroundTransition

    /** A real transition into a newly-foreground watched package. Start the overlay. */
    data class EnteredWatched(val packageName: String) : ForegroundTransition

    /** A real transition out of a watched package (to Home/an unwatched app). Stop the overlay. */
    data object LeftWatched : ForegroundTransition
}

/**
 * Pure, Android-framework-free foreground-transition decision logic, extracted out of
 * [SliverAccessibilityService] specifically so it can be exercised by plain JVM unit tests
 * (`ForegroundTransitionResolverTest`) without Robolectric/instrumentation — the accessibility
 * service base class, `AccessibilityEvent`, and `Settings.Secure` are all real-device/emulator-only
 * APIs that can't run in this sandbox.
 *
 * Holds exactly the two pieces of mutable state the decision needs:
 *  - the last package name written to [ForegroundTransition] (to suppress repeat-event no-ops —
 *    the accessibility service can fire `TYPE_WINDOW_STATE_CHANGED` more than once for what is,
 *    from our perspective, the same still-foreground window)
 *  - nothing else; the watched-apps set is passed in per call rather than cached here, since
 *    [SliverAccessibilityService] owns that caching (see its own doc comment for why).
 *
 * Not thread-safe by design — [SliverAccessibilityService] only ever calls this from the single
 * accessibility event-dispatch thread, so no synchronization is added.
 */
class ForegroundTransitionResolver(
    private val ownPackageName: String,
) {
    /** The last package name we resolved as "really" foreground (post-transient-filtering). */
    private var lastResolvedPackage: String? = null

    /**
     * Feed one candidate foreground-window observation (already extracted from an
     * `AccessibilityEvent` by the caller) through transient-window filtering and transition
     * detection.
     *
     * @param packageName the event's candidate foreground package name (`event.packageName`), or
     *   null if the event had none.
     * @param isTransientWindow true if the caller's window-type/class-name heuristic identified
     *   this window as transient (IME, system dialog/toast, etc.) and it should never be treated
     *   as a real foreground-app change.
     * @param watchedPackages the current watched-apps set, as of this call.
     */
    fun onWindowStateChanged(
        packageName: String?,
        isTransientWindow: Boolean,
        watchedPackages: Set<String>,
    ): ForegroundTransition {
        if (packageName == null) return ForegroundTransition.Ignored
        if (isTransientWindow) return ForegroundTransition.Ignored
        if (packageName == ownPackageName) return ForegroundTransition.Ignored

        // No-op: still the same resolved foreground package as last time (e.g. repeat
        // TYPE_WINDOW_STATE_CHANGED events for a window that hasn't actually changed).
        if (packageName == lastResolvedPackage) return ForegroundTransition.Ignored

        val previousPackage = lastResolvedPackage
        lastResolvedPackage = packageName

        val enteringWatched = packageName in watchedPackages
        val wasInWatched = previousPackage != null && previousPackage in watchedPackages

        return when {
            enteringWatched -> ForegroundTransition.EnteredWatched(packageName)
            wasInWatched -> ForegroundTransition.LeftWatched
            // Neither the new nor the previous package is watched (e.g. Home -> Settings, or
            // unwatched-app -> unwatched-app): nothing for the overlay to do.
            else -> ForegroundTransition.Ignored
        }
    }
}
