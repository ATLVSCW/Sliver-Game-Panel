package com.peteybytes.sliver.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import com.peteybytes.sliver.data.SettingsRepository
import com.peteybytes.sliver.foreground.AppState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

private const val TAG = "SliverA11y"

/**
 * Job (a) from CONTEXT.md's "accessibility service" definition: report foreground-package changes
 * so the overlay can show/hide. Job (b), tap-gesture dispatch, is Phase 2 (task P4/P5) and is
 * deliberately not implemented here.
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
 * ## Watched-apps set caching
 *
 * `SettingsRepository.watchedApps` is a `Flow`; reading it fresh via `runBlocking { .first() }` on
 * every single accessibility event (which can fire frequently) would block the event-dispatch
 * thread on DataStore I/O. Instead, this service collects the flow once in
 * [onServiceConnected] into a locally cached, mutable `Set<String>` (`watchedPackagesCache`),
 * updated on a `CoroutineScope` tied to the service's own lifecycle (created in
 * `onServiceConnected`, cancelled in `onDestroy`). Every event decision reads the cache
 * synchronously — no suspend/blocking calls on the hot path.
 */
class SliverAccessibilityService : AccessibilityService() {

    private var serviceScope: CoroutineScope? = null
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var resolver: ForegroundTransitionResolver

    /** Locally cached mirror of the current watched-apps set; see class doc for why. */
    @Volatile
    private var watchedPackagesCache: Set<String> = emptySet()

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
            flags = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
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
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        val packageName = event.packageName?.toString()
        val transient = isTransientWindow(event)

        when (val transition = resolver.onWindowStateChanged(packageName, transient, watchedPackagesCache)) {
            is ForegroundTransition.EnteredWatched -> {
                Log.i(TAG, "Foreground -> watched app '${transition.packageName}': starting OverlayService")
                AppState.update(transition.packageName)
                ContextCompat.startForegroundService(this, Intent(this, OverlayService::class.java))
            }

            ForegroundTransition.LeftWatched -> {
                Log.i(TAG, "Foreground left watched app (now '$packageName'): stopping OverlayService")
                AppState.update(null)
                stopService(Intent(this, OverlayService::class.java))
            }

            ForegroundTransition.Ignored -> {
                // Transient window, repeat no-op, or our own package — nothing to do. Not logged
                // at info level to avoid log spam on frequent transient events (IME show/hide
                // etc.); left as a no-op rather than a debug log for the same reason.
            }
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
    }

    private companion object {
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
