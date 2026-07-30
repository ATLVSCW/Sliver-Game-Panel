package com.peteybytes.sliver.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.content.res.Configuration
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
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
 * Has exactly one job (toggle-revamp task 2 — this service previously also detected foreground-app
 * transitions to start/stop `OverlayService`; that job is gone, per `CONTEXT.md`'s "Accessibility
 * service" entry: the tile is now the sole starter/stopper): controller key capture (P4) + tap
 * dispatch (P5), per ADR-0003. See the "Controller key capture" and "Tap dispatch" sections below.
 *
 * ## Controller key capture (task P4 / ADR-0003)
 *
 * With `canRequestFilterKeyEvents="true"` (XML config) + `FLAG_REQUEST_FILTER_KEY_EVENTS` (set in
 * [onServiceConnected] below), [onKeyEvent] is invoked for every key event *before* it reaches the
 * focused app; `return true` consumes a bound, enabled button (the emulator never sees it) and
 * `return false` passes everything else through untouched — exactly AC14. The overlay windows stay
 * `FLAG_NOT_FOCUSABLE` and are *not* involved (ADR-0003 rejects the overlay-focus mechanism); this
 * is why the capture layer lives here, not on `OverlayService`.
 *
 * The pure consume/pass-through + combo decision is in [KeyCaptureResolver] (plain-JVM
 * unit-tested); [onKeyEvent] is a thin adapter that reads the framework event and feeds the
 * resolver its cached inputs. Those inputs use a non-blocking caching pattern: `Settings
 * .mappingEnabled` and the active profile's targets are each collected once into a `@Volatile`
 * field on [serviceScope], never read via a blocking DataStore call on the hot key-dispatch
 * callback. The "is the placement editor open" gate is read straight off
 * [AppState.isPlacementEditorOpen]'s `StateFlow.value` (a cheap volatile read, no caching needed)
 * so P4's filter stays fully suspended while P3's editor owns key input.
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
    private val keyCaptureResolver = KeyCaptureResolver()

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
    private var confirmationFlashEnabledCache: Boolean = false

    /**
     * Main-thread handler used to post [dispatchGesture] off the key-dispatch thread (see the class
     * doc's "Threading" note). Created lazily on first use; the main looper always exists for a
     * running service.
     */
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.i(TAG, "onServiceConnected")

        serviceInfo = AccessibilityServiceInfo().apply {
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            notificationTimeout = 100
            // FLAG_REQUEST_FILTER_KEY_EVENTS enables the P4 controller key-capture filter
            // ([onKeyEvent]); it is the code-side counterpart to canRequestFilterKeyEvents="true" +
            // flagRequestFilterKeyEvents in res/xml/accessibility_service_config.xml (the system
            // reads the XML capability on registration; this flag arms the callback at runtime).
            flags = AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        }

        settingsRepository = SettingsRepository(applicationContext)

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        serviceScope = scope
        // P4 capture-layer caches, non-blocking (never read via a blocking DataStore call on the
        // hot key-dispatch callback).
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

    /**
     * No longer used for anything (this service no longer registers for any `AccessibilityEvent`
     * types — see the class doc comment), but `AccessibilityService` requires the override.
     */
    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        // Intentionally empty.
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
     * only) held for [TAP_DURATION_MS] ms — long enough for an emulator's polled input loop to
     * actually observe the touch, still far under the ~500 ms long-press timeout (see the constant's
     * doc for why the canonical 1 ms recipe was not enough). The [GestureResultCallback] only logs at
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

    override fun onInterrupt() {
        Log.i(TAG, "onInterrupt")
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope?.cancel()
        serviceScope = null
        // Drop any held-key state so a later reconnect starts clean.
        keyCaptureResolver.reset()
    }

    private companion object {
        /**
         * Duration (ms) the synthetic tap stroke handed to `dispatchGesture` holds the touch down.
         *
         * This was originally 1 ms — Android's own `GestureDescription` "dispatch a click"
         * documentation example, and the canonical recipe for a *tap* as opposed to a long-press.
         * That works fine for ordinary Android views, which are **event-driven**: `ViewRootImpl`
         * delivers `ACTION_DOWN`/`ACTION_UP` as they arrive, so a 1 ms gap between them is
         * irrelevant.
         *
         * It does **not** work for emulators, Sliver's primary target. Emulators render into a
         * `SurfaceView`/native surface and *poll* input state on their own loop, typically at frame
         * boundaries. A touch that goes down and back up within 1 ms can begin and end entirely
         * between two polls, so the emulator never observes a pressed state at all — the reported
         * symptom was having to press a bound controller button 3–5+ times before one tap
         * registered, while the same binding worked first-try in normal apps.
         *
         * 60 ms is chosen to span several frames at any plausible emulator refresh rate (~4 frames
         * at 60 Hz, ~2 at 30 Hz) while staying well under the ~500 ms long-press timeout, so this
         * is still unambiguously a tap. It also caps the theoretical tap rate at ~16/s — above a
         * human rapid-tap rate, but note that `dispatchGesture` effectively runs one gesture at a
         * time, so a longer stroke does narrow the window for rapid presses. If that turns out to
         * matter in practice, serializing taps through a queue is the fix (see issue #9).
         */
        const val TAP_DURATION_MS = 60L
    }
}
