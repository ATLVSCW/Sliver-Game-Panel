package com.peteybytes.sliver.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import com.peteybytes.sliver.data.SettingsRepository
import com.peteybytes.sliver.data.model.Target
import com.peteybytes.sliver.foreground.AppState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

private const val TAG = "SliverA11y"

/**
 * Job (a) from CONTEXT.md's "accessibility service" definition: report foreground-package changes
 * so the overlay can show/hide. Job (b), controller key capture (P4) + tap-gesture dispatch (P5),
 * is implemented here too — see the "Controller key capture" and "Tap dispatch" sections below.
 *
 * ## Transient-window filtering heuristic
 *
 * `TYPE_WINDOW_STATE_CHANGED` fires for far more than "the user switched apps" — IME popups,
 * system dialogs/toasts, permission prompts, and (if we're not careful) our own overlay's windows
 * all generate this event with their own `packageName`/`className`. Treating every one of these as
 * a real foreground-app transition would make the overlay flap open/closed rapidly (e.g. every
 * time the on-screen keyboard shows over a watched emulator's text field). This is called out
 * explicitly in the task as "the one part most likely to need future tuning", so the heuristic is
 * intentionally simple and documented here rather than hidden:
 *
 * 1. **IME windows** — checked via [AccessibilityEvent.getWindowId] resolved against
 *    [android.view.accessibility.AccessibilityWindowInfo.getType] `== TYPE_INPUT_METHOD` (using
 *    `windows` from the service's own window list). Requires `canRetrieveWindowContent="true"` and
 *    `flagRetrieveInteractiveWindows` in the service config (set in
 *    `res/xml/accessibility_service_config.xml`) — without those flags `windows` is empty and this
 *    check is a no-op, so it degrades gracefully rather than crashing.
 * 2. **System dialogs/toasts** — a pragmatic class-name allow-deny heuristic:
 *    `event.className` is checked against a small set of well-known system/dialog class name
 *    substrings (`"Toast"`, `"Dialog"`, `"PopupWindow"`, and the platform permission-grant
 *    activities under `com.android.permissioncontroller`/`com.android.packageinstaller`). This is
 *    not exhaustive — it will not catch every OEM skin's custom dialog class — but standard AOSP
 *    dialogs and toasts, plus the permission-grant UI (relevant since this app's own onboarding
 *    flow triggers system permission dialogs), all match. Documented explicitly as an area for
 *    future tuning per OEM/device testing.
 * 3. **Our own package** — `event.packageName == packageName` (this app's own package) is always
 *    ignored outright, regardless of window type. This matters even before `OverlayService`'s real
 *    windows exist (task 7) because `MainActivity`/onboarding screens and any `SYSTEM_ALERT_WINDOW`
 *    content we draw must never be mistaken for "a watched app is foreground".
 * 4. **Repeat no-ops** — [ForegroundTransitionResolver] separately suppresses consecutive events
 *    for the same already-current resolved package, so even if a watched app's own window fires
 *    `TYPE_WINDOW_STATE_CHANGED` more than once without truly changing foreground, we don't
 *    re-start/re-stop `OverlayService` needlessly.
 *
 * Known limitation: window-type retrieval requires the accessibility window-list APIs, which are
 * only reliably available when the service has `canRetrieveWindowContent`; some OEM
 * accessibility-restricted builds may withhold this. In that degraded case we fall back to
 * class-name heuristics alone (case 2 above still applies).
 *
 * ## Leave grace window (task 19)
 *
 * A real (non-transient) window that isn't itself a watched package doesn't immediately tear down
 * the overlay: [ForegroundTransitionResolver.onWindowStateChanged] returns
 * [ForegroundTransition.PendingLeftWatched] instead of [ForegroundTransition.LeftWatched] directly,
 * and [onAccessibilityEvent] defers the teardown by [ForegroundTransition.PendingLeftWatched]'s
 * grace window (posted via [mainHandler]) before calling
 * [ForegroundTransitionResolver.resolveGraceExpiry] with a freshly resampled
 * [getRootInActiveWindow] package — see that method's and the resolver class's doc comments for the
 * full rationale (real-device review findings: a gesture-nav edge-swipe or a back-navigation
 * animation can produce a real, momentary, non-watched foreground hop that looks identical to a
 * genuine app-switch at the moment it's observed).
 *
 * ## Watched-apps set caching
 *
 * `SettingsRepository.watchedApps` is a `Flow`; reading it fresh via `runBlocking { .first() }` on
 * every single accessibility event (which can fire frequently) would block the event-dispatch
 * thread on DataStore I/O. Instead, this service collects the flow once in
 * [onServiceConnected] into a locally cached, mutable `Set<String>` (`watchedPackagesCache`),
 * updated on a `CoroutineScope` tied to the service's own lifecycle (created in
 * `onServiceConnected`, cancelled in `onDestroy`). Every event decision reads the cache
 * synchronously — no suspend/blocking calls on the hot path.
 *
 * ## Controller key capture (task P4 / ADR-0003)
 *
 * Alongside foreground detection this service is also Phase 2's capture layer. With
 * `canRequestFilterKeyEvents="true"` (XML config) + `FLAG_REQUEST_FILTER_KEY_EVENTS` (set in
 * [onServiceConnected] below), [onKeyEvent] is invoked for every key event *before* it reaches the
 * focused app; `return true` consumes a bound, enabled button (the emulator never sees it) and
 * `return false` passes everything else through untouched — exactly AC14. The overlay windows stay
 * `FLAG_NOT_FOCUSABLE` and are *not* involved (ADR-0003 rejects the overlay-focus mechanism); this
 * is why the capture layer lives here, not on `OverlayService`.
 *
 * The pure consume/pass-through + combo decision is in [KeyCaptureResolver] (plain-JVM unit-tested,
 * mirroring [ForegroundTransitionResolver]); [onKeyEvent] is a thin adapter that reads the framework
 * event and feeds the resolver its cached inputs. Those inputs use the **same non-blocking caching
 * pattern** as `watchedPackagesCache`: `Settings.mappingEnabled` and the active profile's targets
 * are each collected once into a `@Volatile` field on [serviceScope], never read via a blocking
 * DataStore call on the hot key-dispatch callback. The "is the placement editor open" gate is read
 * straight off [AppState.isPlacementEditorOpen]'s `StateFlow.value` (a cheap volatile read, no
 * caching needed) so P4's filter stays fully suspended while P3's editor owns key input.
 *
 * ## Tap dispatch + confirmation flash (task P5 / AC10)
 *
 * When [KeyCaptureResolver] reports a non-null `firedTarget` (a binding's full keycode set just
 * completed), [onKeyEvent] dispatches an actual tap at that target's mapped point via
 * `dispatchGesture` (requires `canPerformGestures="true"` in the XML config — added for P5) and,
 * when `Settings.confirmationFlashEnabled` is on, emits a [AppState.emitTapFlash] event so
 * `OverlayService` (the only component with a `WindowManager`) can render the spectral-violet flash.
 *
 * Two things guard the dispatch, both handled here rather than in the pure resolver:
 *  1. **Orientation safety (the in-scope half of P6).** The `firedTarget` is orientation-independent
 *     (see [KeyCaptureResolver]); before tapping we look up the *current* orientation's placement via
 *     [TapDispatchResolver.placementForOrientation]. A `null` result means "no placement for this
 *     orientation" — we **skip the dispatch entirely** (do not mis-tap a nonexistent point). P6 will
 *     later attach a "remap for this orientation" hint to that same skip; P5 only owns not-misfiring.
 *  2. **Threading.** [onKeyEvent] runs on the framework key-dispatch thread. The pure point math runs
 *     inline (cheap), but the `dispatchGesture` call itself is posted to the main thread via
 *     [mainHandler] — both to avoid any risk from calling it off the main thread and to never block
 *     the key-dispatch thread on gesture injection. Screen metrics/orientation are read fresh at
 *     dispatch time (a rare, press-driven event) from this service's own `resources`, so a rotation
 *     mid-session taps the right coordinate space.
 *
 * The tap fires regardless of `confirmationFlashEnabled`; only the *visual* flash is gated by it.
 */
class SliverAccessibilityService : AccessibilityService() {

    private var serviceScope: CoroutineScope? = null
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var resolver: ForegroundTransitionResolver
    private val keyCaptureResolver = KeyCaptureResolver()

    /** Locally cached mirror of the current watched-apps set; see class doc for why. */
    @Volatile
    private var watchedPackagesCache: Set<String> = emptySet()

    /** Cached global mapping on/off toggle (see class doc's "Controller key capture" section). */
    @Volatile
    private var mappingEnabledCache: Boolean = false

    /** Cached active-profile targets — the "currently-enabled bound buttons" source for [onKeyEvent]. */
    @Volatile
    private var activeProfileTargetsCache: List<Target> = emptyList()

    /**
     * Cached `Settings.confirmationFlashEnabled` (task P5), same non-blocking pattern as
     * [mappingEnabledCache] — read on the hot key-dispatch path to decide whether to emit a flash
     * event after a tap. Only gates the *visual* flash; the tap itself always dispatches.
     */
    @Volatile
    private var confirmationFlashEnabledCache: Boolean = true

    /**
     * Main-thread handler used to post [dispatchGesture] off the key-dispatch thread (see the class
     * doc's "Threading" note). Created lazily on first use; the main looper always exists for a
     * running service.
     */
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * The currently-scheduled leave-grace recheck (task 19), if any — at most one outstanding at a
     * time. Cancelled/replaced whenever a newer [ForegroundTransition.PendingLeftWatched] or
     * [ForegroundTransition.EnteredWatched] arrives, so a superseded recheck doesn't needlessly run
     * (the resolver's token check in [ForegroundTransitionResolver.resolveGraceExpiry] would catch a
     * stale one too, but cancelling here avoids the pointless wake).
     */
    private var pendingLeaveRunnable: Runnable? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.i(TAG, "onServiceConnected")

        serviceInfo = AccessibilityServiceInfo().apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            notificationTimeout = 100
            // Needed to resolve AccessibilityWindowInfo.type for IME/system-window filtering (see
            // class doc, filtering heuristic point 1). No FLAG_REQUEST_TOUCH_EXPLORATION_MODE or
            // similar — not needed for foreground-package detection, and Phase 2 tap dispatch
            // (task P4/P5) uses dispatchGesture, not touch exploration.
            //
            // canRetrieveWindowContent is intentionally not set here: it's a read-only derived
            // property on AccessibilityServiceInfo (getCanRetrieveWindowContent() has no matching
            // setter on this SDK) — its true/false value is instead controlled by
            // FLAG_RETRIEVE_INTERACTIVE_WINDOWS above and by the canRetrieveWindowContent="true"
            // attribute in res/xml/accessibility_service_config.xml (which the system reads on
            // service registration, before onServiceConnected ever runs).
            // FLAG_REQUEST_FILTER_KEY_EVENTS enables the P4 controller key-capture filter
            // ([onKeyEvent]); it is the code-side counterpart to canRequestFilterKeyEvents="true" +
            // flagRequestFilterKeyEvents in res/xml/accessibility_service_config.xml (the system
            // reads the XML capability on registration; this flag arms the callback at runtime).
            flags = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        }

        settingsRepository = SettingsRepository(applicationContext)
        resolver = ForegroundTransitionResolver(ownPackageName = applicationContext.packageName)

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        serviceScope = scope
        scope.launch {
            settingsRepository.watchedApps.collect { watchedApps ->
                watchedPackagesCache = watchedApps.packages
            }
        }
        // P4 capture-layer caches, same non-blocking pattern as watchedPackagesCache above.
        scope.launch {
            settingsRepository.settings.collect { settings ->
                mappingEnabledCache = settings.mappingEnabled
                confirmationFlashEnabledCache = settings.confirmationFlashEnabled
            }
        }
        scope.launch {
            settingsRepository.profilesState.collect { state ->
                val active = state.profiles.firstOrNull { it.id == state.activeProfileId }
                    ?: state.profiles.firstOrNull()
                activeProfileTargetsCache = active?.targets.orEmpty()
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        val packageName = event.packageName?.toString()
        val transient = isTransientWindow(event)

        when (val transition = resolver.onWindowStateChanged(packageName, transient, watchedPackagesCache)) {
            is ForegroundTransition.EnteredWatched -> {
                Log.i(TAG, "Foreground -> watched app '${transition.packageName}': starting OverlayService")
                cancelPendingLeaveCheck()
                AppState.update(transition.packageName)
                ContextCompat.startForegroundService(this, Intent(this, OverlayService::class.java))
            }

            ForegroundTransition.LeftWatched -> {
                // Never produced by onWindowStateChanged (task 19) — only resolveGraceExpiry, from
                // checkPendingLeaveExpiry below. Handled there instead of here.
            }

            is ForegroundTransition.PendingLeftWatched -> {
                Log.d(
                    TAG,
                    "Foreground possibly left watched app (now '$packageName'); deferring " +
                        "${transition.graceMillis}ms grace check (token=${transition.token})",
                )
                cancelPendingLeaveCheck()
                val runnable = Runnable { checkPendingLeaveExpiry(transition.token) }
                pendingLeaveRunnable = runnable
                mainHandler.postDelayed(runnable, transition.graceMillis)
            }

            ForegroundTransition.Ignored -> {
                // Transient window, repeat no-op, or our own package — nothing to do. Not logged
                // at info level to avoid log spam on frequent transient events (IME show/hide
                // etc.); left as a no-op rather than a debug log for the same reason.
            }
        }
    }

    /**
     * Runs after a [ForegroundTransition.PendingLeftWatched]'s grace window elapses (task 19).
     * Resamples the *actual* current foreground package fresh (not whatever arrived via the last
     * accessibility event — see [ForegroundTransitionResolver.resolveGraceExpiry]'s doc comment for
     * why that matters) and hands it to the resolver to decide whether the candidate leave is now
     * confirmed.
     */
    private fun checkPendingLeaveExpiry(token: Int) {
        pendingLeaveRunnable = null
        val currentForegroundPackage = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()

        when (resolver.resolveGraceExpiry(token, currentForegroundPackage, watchedPackagesCache)) {
            ForegroundTransition.LeftWatched -> {
                Log.i(
                    TAG,
                    "Grace window elapsed, foreground still not a watched app (now " +
                        "'$currentForegroundPackage'): stopping OverlayService",
                )
                AppState.update(null)
                stopService(Intent(this, OverlayService::class.java))
            }

            else -> {
                // Ignored: either a stale/superseded token, or the resample confirmed we're
                // still/again in a watched package (self-healed — the overlay was never stopped, so
                // there's nothing further to do).
                Log.d(TAG, "Grace window elapsed; no teardown needed (now '$currentForegroundPackage')")
            }
        }
    }

    /** Cancels any outstanding leave-grace recheck (task 19). Safe to call when none is pending. */
    private fun cancelPendingLeaveCheck() {
        pendingLeaveRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingLeaveRunnable = null
    }

    /**
     * The P4 controller key-capture filter (ADR-0003). Invoked for every key event *before* it
     * reaches the focused app; returning `true` consumes it (the emulator never sees it), `false`
     * passes it through untouched. All the decision logic lives in [keyCaptureResolver] (pure,
     * unit-tested); this override only reads the framework event + cached state and forwards the
     * result. On a completed binding ([KeyCaptureDecision.firedTarget] non-null) it dispatches the
     * P5 tap + confirmation flash — see [onBoundTargetFired].
     */
    override fun onKeyEvent(event: KeyEvent): Boolean {
        val decision = keyCaptureResolver.onKeyEvent(
            keyCode = event.keyCode,
            action = event.action,
            mappingEnabled = mappingEnabledCache,
            editorOpen = AppState.isPlacementEditorOpen.value,
            targets = activeProfileTargetsCache,
        )
        decision.firedTarget?.let { onBoundTargetFired(it) }
        return decision.consume
    }

    /**
     * A bound press just completed [target]'s binding (task P5). Resolve the current orientation's
     * placement; if there is none, **skip** — a target placed only in the other orientation is
     * "suspended" here, not mis-tapped (P6 will add the remap hint to this same skip). Otherwise
     * denormalize its center to screen px (reusing P3's `PlacementEditorMath` via
     * [TapDispatchResolver]) and dispatch a synthetic tap there, plus the confirmation flash if
     * enabled. See the class doc's "Tap dispatch" section for the threading/orientation reasoning.
     */
    private fun onBoundTargetFired(target: Target) {
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val placement = TapDispatchResolver.placementForOrientation(target, landscape)
        if (placement == null) {
            // No placement for the current orientation: do NOT tap (would mis-fire at a nonexistent
            // point). P6 will surface a "remap for this orientation" hint here.
            Log.d(TAG, "Bound press for target=${target.id} has no ${if (landscape) "landscape" else "portrait"} placement; suspended (no tap)")
            return
        }

        val metrics = resources.displayMetrics
        val point = TapDispatchResolver.tapPointPx(
            placement = placement,
            screenWidthPx = metrics.widthPixels.toFloat(),
            screenHeightPx = metrics.heightPixels.toFloat(),
        )

        dispatchTap(point.xPx, point.yPx)

        // Gate the *visual* flash on the setting (the tap above already fired regardless). Emitting
        // here rather than in OverlayService keeps the flash renderer a dumb "event in, flash out"
        // consumer — an event on AppState.tapFlashes always means "enabled AND a tap just fired".
        if (confirmationFlashEnabledCache) {
            AppState.emitTapFlash(point.xPx, point.yPx, point.radiusPx)
        }
    }

    /**
     * Builds a single-point synthetic tap [GestureDescription] and dispatches it, posted to the main
     * thread (see the class doc's "Threading" note). The stroke is a zero-length path ([Path.moveTo]
     * only) with a [TAP_DURATION_MS]-ms duration — the canonical Android recipe for a synthetic tap
     * (short enough to register as a tap, not a long-press). The [GestureResultCallback] only logs at
     * debug, useful for future on-device debugging without spamming the log.
     */
    private fun dispatchTap(xPx: Float, yPx: Float) {
        val path = Path().apply { moveTo(xPx, yPx) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, TAP_DURATION_MS))
            .build()
        mainHandler.post {
            val started = dispatchGesture(gesture, tapResultCallback, null)
            if (!started) Log.w(TAG, "dispatchGesture returned false (tap not injected) at ($xPx, $yPx)")
        }
    }

    private val tapResultCallback = object : AccessibilityService.GestureResultCallback() {
        override fun onCompleted(gestureDescription: GestureDescription?) {
            Log.d(TAG, "Tap gesture completed")
        }

        override fun onCancelled(gestureDescription: GestureDescription?) {
            Log.d(TAG, "Tap gesture cancelled")
        }
    }

    /**
     * Applies the class-name + window-type transient-window heuristic documented on the class.
     * Returns true if [event] should never be treated as a real foreground-app change.
     */
    private fun isTransientWindow(event: AccessibilityEvent): Boolean {
        val className = event.className?.toString().orEmpty()
        if (TRANSIENT_CLASS_NAME_SUBSTRINGS.any { className.contains(it, ignoreCase = true) }) {
            return true
        }

        val windowType = resolveWindowType(event.windowId)
        if (windowType == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD ||
            windowType == android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM
        ) {
            return true
        }

        return false
    }

    /**
     * Resolves an [AccessibilityEvent.getWindowId] to its [AccessibilityWindowInfo.getType], or
     * null if window info isn't available (e.g. `canRetrieveWindowContent` denied by the OEM, or
     * the window already closed by the time we look it up). Wrapped defensively — window lookups
     * can throw/return stale data around rapid window churn, and this is a best-effort heuristic,
     * not a critical path.
     */
    private fun resolveWindowType(windowId: Int): Int? = runCatching {
        windows?.firstOrNull { it.id == windowId }?.type
    }.getOrNull()

    override fun onInterrupt() {
        Log.i(TAG, "onInterrupt")
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope?.cancel()
        serviceScope = null
        // Drop any held-key state so a later reconnect starts clean.
        keyCaptureResolver.reset()
        // Drop any outstanding leave-grace recheck (task 19) so a later reconnect starts clean too.
        cancelPendingLeaveCheck()
    }

    private companion object {
        /**
         * Duration (ms) of the synthetic tap stroke handed to `dispatchGesture` (task P5). 1 ms is
         * the canonical Android recipe for a *tap* (as opposed to a long-press): a
         * `StrokeDescription` with a zero-length path and a very short duration registers as a
         * single tap at the point. Anything well under the ~500 ms long-press timeout works; 1 ms
         * matches Android's own `GestureDescription` "dispatch a click" documentation example.
         */
        const val TAP_DURATION_MS = 1L

        /**
         * Class-name substrings (case-insensitive) identifying transient system windows: standard
         * AOSP toasts/dialogs/popups, plus the platform permission-grant UI (relevant since this
         * app's own onboarding flow triggers system permission dialogs). Not exhaustive across OEM
         * skins — see class doc's "known limitation".
         */
        val TRANSIENT_CLASS_NAME_SUBSTRINGS = listOf(
            "Toast",
            "Dialog",
            "PopupWindow",
            "com.android.permissioncontroller",
            "com.android.packageinstaller",
        )
    }
}
