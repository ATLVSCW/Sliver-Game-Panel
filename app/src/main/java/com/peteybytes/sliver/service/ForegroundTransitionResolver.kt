package com.peteybytes.sliver.service

/**
 * Outcome of feeding one candidate foreground-window observation into
 * [ForegroundTransitionResolver.onWindowStateChanged], or of a later grace-window recheck via
 * [ForegroundTransitionResolver.resolveGraceExpiry].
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

    /**
     * A real, *confirmed* transition out of a watched package (to Home/an unwatched app), only
     * ever produced by [ForegroundTransitionResolver.resolveGraceExpiry] once its grace window has
     * elapsed without the foreground genuinely returning to a watched package. Stop the overlay.
     */
    data object LeftWatched : ForegroundTransition

    /**
     * A candidate leave from a watched package (the incoming window is real — not flagged
     * transient — but not itself a watched package). Task 19 (see `specs/sliver/review.md` Finding
     * 1): this is deliberately **not** acted on immediately, because momentary real system windows
     * during a gesture-nav edge-swipe (`com.android.systemui`) or a back-navigation animation
     * (`com.android.settings`) look identical to a genuine app-switch at the moment they're first
     * observed — the only way to tell them apart is to wait and see.
     *
     * The caller must not stop the overlay yet. Instead it should schedule a recheck after
     * [graceMillis] and call [ForegroundTransitionResolver.resolveGraceExpiry] with [token] and the
     * *actual* current foreground package resampled fresh at that later time (not whatever arrived
     * via the next accessibility event, which may never come — see that method's doc comment for
     * why). [token] must be echoed back unchanged so a recheck that's been superseded by a newer
     * event (e.g. the watched app already came back, or the foreground moved on to a third package)
     * is recognized as stale and safely ignored rather than acting on out-of-date information.
     */
    data class PendingLeftWatched(val graceMillis: Long, val token: Int) : ForegroundTransition
}

/**
 * Pure, Android-framework-free foreground-transition decision logic, extracted out of
 * [SliverAccessibilityService] specifically so it can be exercised by plain JVM unit tests
 * (`ForegroundTransitionResolverTest`) without Robolectric/instrumentation — the accessibility
 * service base class, `AccessibilityEvent`, and `Settings.Secure` are all real-device/emulator-only
 * APIs that can't run in this sandbox.
 *
 * ## Grace window on leaving a watched app (task 19)
 *
 * A real-device review pass (`specs/sliver/review.md` Finding 1) found two related repros where a
 * momentary, *real* (not [SliverAccessibilityService.isTransientWindow]-flagged) system window
 * during a gesture or animation gets mistaken for a genuine app-switch and tears the whole overlay
 * down with no automatic recovery:
 *  - **Edge-swipe drag on a gesture-nav device**: opening the sliver races Android's own edge-back
 *    gesture; a `com.android.systemui` window briefly reports foreground mid-drag.
 *  - **Clear cache → App Info → Back**: the back-navigation animation fires a *second*,
 *    `com.android.settings` `TYPE_WINDOW_STATE_CHANGED` event ~389ms after the watched app (Chrome)
 *    is already back in the foreground — a stale/duplicate event trailing the animation, not an
 *    actual foreground change. Critically, because the true foreground genuinely never left the
 *    watched app in this case, there is no further accessibility event to signal "we're back" —
 *    waiting for a corroborating *event* alone would never self-heal this repro.
 *
 * Neither `com.android.systemui` nor `com.android.settings` can simply be added to the
 * transient-window exclusion list: both are perfectly legitimate genuine-leave targets (the user
 * really can switch to Settings and stay there). So instead of trying to enumerate every possible
 * momentary-vs-real system package, a leave is treated as provisional: [onWindowStateChanged] never
 * returns [ForegroundTransition.LeftWatched] directly. When it observes a real, non-watched package
 * while the overlay is believed to be running, it returns [ForegroundTransition.PendingLeftWatched]
 * instead, and the caller defers the teardown by [ForegroundTransition.PendingLeftWatched.graceMillis]
 * before calling [resolveGraceExpiry] with a **freshly resampled** actual foreground package (e.g.
 * via `AccessibilityService.getRootInActiveWindow()`), which is what makes this self-heal even in
 * the "no further event ever arrives" case above: [resolveGraceExpiry] doesn't wait for a *event*
 * confirming the watched app is still there, it actively re-queries ground truth. Only if that
 * resample still isn't a watched package does the leave get confirmed.
 *
 * A later real, non-watched foreground event arriving before the grace window elapses (e.g. the
 * user genuinely moves on to a third app) supersedes the pending leave with a fresh one — see
 * [onWindowStateChanged] — rather than silently dropping the pending state, so a genuine leave is
 * never permanently swallowed by an interposing transient hop; it's just correctly delayed.
 *
 * `EnteredWatched` is deliberately **not** debounced — the moment a watched package is genuinely
 * observed foreground, the overlay starts immediately, exactly as before task 19. Only the
 * leave-side detection gained the grace window, per the task's explicit "without weakening real
 * app-switch detection".
 *
 * ## Other state
 *
 * Also holds:
 *  - the last package name written to [ForegroundTransition] (to suppress repeat-event no-ops —
 *    the accessibility service can fire `TYPE_WINDOW_STATE_CHANGED` more than once for what is,
 *    from our perspective, the same still-foreground window)
 *  - nothing else; the watched-apps set is passed in per call rather than cached here, since
 *    [SliverAccessibilityService] owns that caching (see its own doc comment for why).
 *
 * Not thread-safe by design — [SliverAccessibilityService] only ever calls this from the single
 * main-thread accessibility-event-dispatch / `Handler` callback path, so no synchronization is
 * added.
 */
class ForegroundTransitionResolver(
    private val ownPackageName: String,
    private val leaveGraceMillis: Long = DEFAULT_LEAVE_GRACE_MILLIS,
) {
    /** The last package name we resolved as "really" foreground (post-transient-filtering). */
    private var lastResolvedPackage: String? = null

    /**
     * The watched package the overlay is currently believed to be running for, or `null` if the
     * overlay is believed stopped. Distinct from [lastResolvedPackage] (which tracks the raw
     * last-observed package for repeat suppression): this survives one or more intervening
     * candidate-leave observations until a leave is actually *confirmed* via [resolveGraceExpiry],
     * so a transient hop landing between two "real" events can never cause a genuine leave to be
     * silently dropped (see class doc).
     */
    private var overlayActiveForPackage: String? = null

    /**
     * Token of the currently outstanding pending-leave grace check, or 0 if none is outstanding.
     * Incremented (via [nextToken]) every time a new [ForegroundTransition.PendingLeftWatched] is
     * issued, so a stale [resolveGraceExpiry] call (superseded by a newer event) can be recognized
     * and ignored rather than acting on out-of-date information.
     */
    private var pendingLeaveToken: Int = 0
    private var nextToken: Int = 1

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
        // TYPE_WINDOW_STATE_CHANGED events for a window that hasn't actually changed). Deliberately
        // does not touch overlayActiveForPackage/pendingLeaveToken — a repeat of an
        // already-pending-leave candidate must not spawn a second grace check.
        if (packageName == lastResolvedPackage) return ForegroundTransition.Ignored

        lastResolvedPackage = packageName

        return if (packageName in watchedPackages) {
            // Genuine (or self-healing) entry into a watched package. Any outstanding pending-leave
            // grace check is now moot.
            pendingLeaveToken = 0
            overlayActiveForPackage = packageName
            ForegroundTransition.EnteredWatched(packageName)
        } else if (overlayActiveForPackage != null) {
            // The overlay is believed running, and this real (non-transient) window is not itself
            // watched: a candidate leave. Don't act yet — issue a fresh grace token (superseding any
            // prior one) and let the caller schedule the recheck.
            val token = nextToken++
            pendingLeaveToken = token
            ForegroundTransition.PendingLeftWatched(leaveGraceMillis, token)
        } else {
            // Not watched, and the overlay isn't believed running for anything: nothing to do (e.g.
            // Home -> Settings, or unwatched-app -> unwatched-app).
            ForegroundTransition.Ignored
        }
    }

    /**
     * Called by [SliverAccessibilityService] after the grace window named in a
     * [ForegroundTransition.PendingLeftWatched] has elapsed, to resolve whether that candidate leave
     * should now be confirmed.
     *
     * @param token the [ForegroundTransition.PendingLeftWatched.token] this recheck corresponds to.
     *   If it no longer matches the most recently issued token (because a newer event already
     *   resolved things — a self-heal via [onWindowStateChanged], or a fresh candidate leave
     *   superseding this one), this call is a stale no-op: returns [ForegroundTransition.Ignored]
     *   without touching any state.
     * @param currentForegroundPackage the actual current foreground package, **resampled fresh at
     *   call time** (e.g. via `AccessibilityService.getRootInActiveWindow()?.packageName`) — not
     *   whatever package arrived via the last accessibility event. This is the crux of task 19's
     *   fix: a stale/duplicate `TYPE_WINDOW_STATE_CHANGED` event for a back-navigation animation can
     *   fire *after* the true foreground has already settled back on a watched app, with no further
     *   event ever following it to say so — only an active resample at grace-expiry time can catch
     *   that case. `null` (couldn't be resolved, e.g. a degraded OEM build without
     *   `canRetrieveWindowContent`) is treated the same as "not a watched package" — fails open to
     *   the pre-task-19 behavior of tearing down rather than risk the overlay getting stuck open
     *   forever over an app the user genuinely left.
     * @param watchedPackages the current watched-apps set, as of this call.
     * @return [ForegroundTransition.LeftWatched] if the leave is confirmed (stop the overlay), or
     *   [ForegroundTransition.Ignored] if the token is stale or the resample shows we're still (or
     *   again) in a watched package (self-healed; the overlay was never actually stopped so there is
     *   nothing further to do).
     */
    fun resolveGraceExpiry(
        token: Int,
        currentForegroundPackage: String?,
        watchedPackages: Set<String>,
    ): ForegroundTransition {
        if (token == 0 || token != pendingLeaveToken) return ForegroundTransition.Ignored
        pendingLeaveToken = 0

        val stillWatched = currentForegroundPackage != null && currentForegroundPackage in watchedPackages
        return if (stillWatched) {
            // Self-heal: whatever's actually foreground right now is a watched package. Reconcile
            // resolved state to it; the overlay was never torn down, so there's nothing else to do.
            lastResolvedPackage = currentForegroundPackage
            overlayActiveForPackage = currentForegroundPackage
            ForegroundTransition.Ignored
        } else {
            overlayActiveForPackage = null
            if (currentForegroundPackage != null) lastResolvedPackage = currentForegroundPackage
            ForegroundTransition.LeftWatched
        }
    }

    private companion object {
        /**
         * Default grace window (task 19): long enough to outlast a typical gesture-nav edge-swipe
         * drag or back-navigation transition animation (both well under this on stock AOSP timing),
         * short enough that a genuine app-switch away is still recognized promptly. Not derived from
         * a measured device value (none was available in this sandbox — see the task's verification
         * note); chosen as a conservative round number in the task's suggested 500ms-1s range.
         */
        const val DEFAULT_LEAVE_GRACE_MILLIS = 600L
    }
}
