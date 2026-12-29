package com.sliver.gamepanel.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.res.Configuration
import android.media.AudioManager
import android.graphics.Path
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityEvent
import com.sliver.gamepanel.data.SettingsRepository
import com.sliver.gamepanel.data.model.Target
import com.sliver.gamepanel.data.model.TargetAction
import com.sliver.gamepanel.data.model.TurboSettings
import com.sliver.gamepanel.foreground.AppState
import com.sliver.gamepanel.tile.AccessibilityAutoSwitch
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
 *
 * ## Press-and-hold (issue #12)
 *
 * A bound press is not an instantaneous tap: the synthetic pointer goes **down** on the press edge
 * ([onBoundTargetFired] → [pressPointer]) and comes **up** on the release edge
 * ([onBoundTargetsReleased]), so holding a controller button holds the touch — which is what emulators
 * need for a direction or an accelerator. A quick press is the degenerate case of a hold, floored at
 * [TAP_DURATION_MS] so it stays observable to a polled emulator input loop.
 *
 * [dispatchHeldPointers] carries the framework constraints that shape this (no continuation timeout, a
 * non-continuing gesture cancels held strokes, new strokes cannot be mixed with continuations). The
 * consequences worth knowing here:
 *  - Every dispatch describes *all* held pointers, not just the one that changed.
 *  - Pressing a second target while holding a first briefly blips the first (the gesture must restart).
 *  - Nothing in the framework lifts a held pointer, so the release edge is a hard obligation. Three
 *    backstops cover the ways it can go missing: [inputDeviceListener] (controller unplugged
 *    mid-press), [onConfigurationChanged] (rotation moves the tap point), and [MAX_HOLD_MS] (anything
 *    else). [KeyCaptureResolver] owes the matching guarantee that every fired target is reported
 *    released exactly once.
 *
 * The confirmation flash still fires once, on the press edge — it marks "this target activated", not
 * the duration of the hold.
 */
class SliverAccessibilityService : AccessibilityService() {

    private var serviceScope: CoroutineScope? = null
    private lateinit var settingsRepository: SettingsRepository
    private val keyCaptureResolver = KeyCaptureResolver()

    /** Cached global mapping on/off toggle (see class doc's "Controller key capture" section). */
    @Volatile
    private var mappingEnabledCache: Boolean = false

    /**
     * True while Sliver is switched on (the quick settings tile or the switch on the app's main
     * screen; read from [OverlayServiceState.isRunning]). When it is off, Sliver is fully off:
     * nothing is mapped, the stick mouse is gone, and this service stops filtering keys and
     * movement entirely (see [refreshKeyFilter]). The accessibility permission itself stays on.
     */
    private var sliverOnCache: Boolean = false

    /** Mapping works only when its own switch is on AND Sliver is on. */
    private val mappingActive: Boolean get() = mappingEnabledCache && sliverOnCache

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
        ControllerTestRecorder.init(applicationContext)

        // Controller-disconnect safety net for press-and-hold (see [inputDeviceListener]).
        getSystemService(InputManager::class.java)
            ?.registerInputDeviceListener(inputDeviceListener, mainHandler)

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        serviceScope = scope
        // P4 capture-layer caches, non-blocking (never read via a blocking DataStore call on the
        // hot key-dispatch callback).
        scope.launch {
            settingsRepository.settings.collect { settings ->
                mappingEnabledCache = settings.mappingEnabled
                confirmationFlashEnabledCache = settings.confirmationFlashEnabled
                mainHandler.post { refreshStickListening() }
            }
        }
        scope.launch {
            settingsRepository.profilesState.collect { state ->
                val active = state.profiles.firstOrNull { it.id == state.activeProfileId }
                    ?: state.profiles.firstOrNull()
                activeProfileTargetsCache = active?.targets.orEmpty()
                // Controller test record (a testing tool): what each button is set to.
                ControllerTestLog.bindings = ControllerTestRecorder.describeBindings(activeProfileTargetsCache)
                mainHandler.post { refreshStickListening() }
            }
        }
        scope.launch {
            AppState.isPlacementEditorOpen.collect { mainHandler.post { refreshStickListening() } }
        }
        scope.launch {
            AppState.isShelfTextInputOpen.collect { mainHandler.post { refreshStickListening() } }
        }
        scope.launch {
            AppState.isShelfVisible.collect { mainHandler.post { refreshStickListening() } }
        }
        scope.launch {
            OverlayServiceState.isRunning.collect { running ->
                mainHandler.post {
                    val wasOn = sliverOnCache
                    sliverOnCache = running
                    refreshKeyFilter()
                    refreshStickListening()
                    // Optional "fully off when off": Sliver was on and has just been switched off.
                    // With the hand-granted permission (so the tile can switch this service back
                    // on), switch this service off too, so nothing keeps the app's process alive.
                    // Without the permission it stays on, as before.
                    if (wasOn && !running && AccessibilityAutoSwitch.isAllowed(this@SliverAccessibilityService)) {
                        Log.i(TAG, "Sliver switched off, switching the accessibility service off")
                        disableSelf()
                    }
                }
            }
        }
    }

    // ---- stick mouse ----

    /** The stick mouse (see [MouseController]). Main thread only. */
    private val mouse by lazy {
        MouseController(this, mainHandler) {
            // Sliver's own touch replaces whatever was being sent, so held tap pointers are gone.
            if (heldPointers.isNotEmpty()) forgetAllPointers()
        }
    }

    /** Decides when the system buttons fire (see [SystemButtonsResolver]). Main thread only. */
    private val systemButtons = SystemButtonsResolver()

    /**
     * The active profile's system buttons target, or null while mapping is off or the button-placing
     * screen or a drawer text box is open (so those keys work normally there).
     */
    private fun systemTarget(): Target? {
        if (!mappingActive || AppState.isPlacementEditorOpen.value || AppState.isShelfTextInputOpen.value) return null
        return activeProfileTargetsCache.firstOrNull { it.action == TargetAction.SYSTEM }
    }

    /** Decides when the media volume circle is held (see [VolumeButtonsResolver]). Main thread only. */
    private val volumeButtons = VolumeButtonsResolver()

    /** Which way the volume is being stepped by a held input now: +1 up, -1 down, 0 neither. */
    private var volumeHeldDirection = 0

    /** Repeats the volume step while its input stays held (after a first, longer wait). */
    private val volumeRepeat = object : Runnable {
        override fun run() {
            // Stop if mapping was turned off or the circle is gone while the input was held.
            if (volumeHeldDirection == 0 || volumeTargets().isEmpty()) {
                volumeHeldDirection = 0
                return
            }
            stepMediaVolume(volumeHeldDirection > 0)
            mainHandler.postDelayed(this, VOLUME_REPEAT_MS)
        }
    }

    /**
     * The active profile's media volume targets, or none while mapping is off or the button-placing
     * screen or a drawer text box is open (so those keys work normally there).
     */
    private fun volumeTargets(): List<Target> {
        if (!mappingActive || AppState.isPlacementEditorOpen.value || AppState.isShelfTextInputOpen.value) return emptyList()
        return activeProfileTargetsCache.filter { it.action == TargetAction.VOLUME }
    }

    /**
     * Applies the volume circle's held state: a newly held direction steps once now and then keeps
     * stepping; a release stops it. With both directions held, nothing changes.
     */
    private fun applyVolumeHeld(up: Boolean, down: Boolean) {
        val direction = when {
            up && !down -> 1
            down && !up -> -1
            else -> 0
        }
        mainHandler.post {
            if (direction == volumeHeldDirection) return@post
            volumeHeldDirection = direction
            mainHandler.removeCallbacks(volumeRepeat)
            if (direction != 0) {
                stepMediaVolume(direction > 0)
                mainHandler.postDelayed(volumeRepeat, VOLUME_REPEAT_FIRST_MS)
            }
        }
    }

    /**
     * One step of the media volume, showing Android's own volume bar. Only the media stream is
     * touched, so the ringer and Do Not Disturb never change and no permission is needed. Android
     * can still refuse a volume change on some devices; that is logged and ignored.
     */
    private fun stepMediaVolume(up: Boolean) {
        try {
            val audio = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            audio.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                AudioManager.FLAG_SHOW_UI,
            )
        } catch (e: SecurityException) {
            Log.w(TAG, "Media volume change was refused", e)
        }
    }

    /** Decides when the swipe circles swipe (see [SwipeButtonsResolver]). Main thread only. */
    private val swipeButtons = SwipeButtonsResolver()

    /**
     * The active profile's swipe targets, or none while mapping is off or the button-placing screen
     * or a drawer text box is open (so those keys work normally there).
     */
    private fun swipeTargets(): List<Target> {
        if (!mappingActive || AppState.isPlacementEditorOpen.value || AppState.isShelfTextInputOpen.value) return emptyList()
        return activeProfileTargetsCache.filter { it.action == TargetAction.SWIPE }
    }

    /**
     * One sideways swipe through a swipe circle's spot: finger down, straight move, finger up. A
     * circle with no placement for the current orientation does nothing. Like a scroll, this new
     * gesture replaces whatever was being sent, so held tap pointers are dropped.
     */
    private fun sendSwipe(fire: SwipeButtonsResolver.Fire) {
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val placement = TapDispatchResolver.placementForOrientation(fire.target, landscape) ?: return
        val metrics = resources.displayMetrics
        val point = TapDispatchResolver.tapPointPx(
            placement = placement,
            screenWidthPx = metrics.widthPixels.toFloat(),
            screenHeightPx = metrics.heightPixels.toFloat(),
        )
        val line = SwipeGestureMath.swipeLine(
            toLeft = fire.toLeft,
            centerXPx = point.xPx,
            screenWidthPx = metrics.widthPixels.toFloat(),
            distance = fire.target.swipeDistance,
            speed = fire.target.swipeSpeed,
            density = metrics.density,
        )
        mainHandler.post {
            if (heldPointers.isNotEmpty()) forgetAllPointers()
            val path = Path().apply {
                moveTo(line.startXPx, point.yPx)
                lineTo(line.endXPx, point.yPx)
            }
            val stroke = GestureDescription.StrokeDescription(path, 0L, line.durationMs)
            val started = dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
            if (!started) Log.w(TAG, "Swipe dispatchGesture returned false for target=${fire.target.id}")
        }
    }

    /** The active profile's mouse target, if any. */
    private fun mouseTarget(): Target? = activeProfileTargetsCache.firstOrNull { it.action == TargetAction.MOUSE }

    /**
     * Shows or hides the stick mouse. It is on only while mapping is on, the active profile has a
     * mouse, and the button-placing screen and the drawer's text boxes are closed. It stays on while
     * the drawer is open, so the pointer can be used on the drawer too (its window sits above the
     * drawer); it pauses only while a drawer text box is being typed in, so keys go to the box.
     */
    private fun refreshMouse() {
        val allowed = mappingActive &&
            !AppState.isPlacementEditorOpen.value &&
            !AppState.isShelfTextInputOpen.value
        mouse.flashEnabled = confirmationFlashEnabledCache
        mouse.setActive(if (allowed) mouseTarget() else null)
    }

    // ---- stick and D-pad movement (Android 14 and up) ----

    /** Turns stick and D-pad movement into direction presses (see [StickKeys]). Main thread only. */
    private val stickTracker = StickDirectionTracker()

    /** True while this service is reading controller movement. Main thread only. */
    private var listeningToSticks = false

    /**
     * Starts or stops reading controller movement. Android 14 and up let an accessibility service
     * read stick and D-pad movement, but while it does, that movement no longer reaches the app on
     * screen (for every stick and the D-pad, not just the ones mapped). So this is on only when all
     * of these are true:
     *
     * 1. Mapping is on.
     * 2. The active profile has a stick or D-pad direction mapped.
     * 3. The button-placing screen and the drawer's text boxes are closed (the placing screen reads
     *    movement itself to assign directions).
     */
    private fun refreshStickListening() {
        refreshMouse()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val editorOpen = AppState.isPlacementEditorOpen.value || AppState.isShelfTextInputOpen.value
        val mouseT = mouseTarget()
        val mouseNeedsMovement = mouseT != null && (
            mouseT.mouseStick != null ||
                StickKeys.needsMovement(
                    mouseT.mouseLeftClick + mouseT.mouseRightClick + mouseT.mouseBack +
                        mouseT.mouseZoomIn + mouseT.mouseZoomOut,
                )
            )
        val want = mappingActive && !editorOpen &&
            (
                StickKeys.needsMovement(
                    activeProfileTargetsCache.flatMap {
                        it.keycodes + it.systemHome + it.systemRecents + it.systemBack + it.swipeLeft + it.swipeRight +
                            it.volumeUp + it.volumeDown
                    },
                ) || mouseNeedsMovement
                )
        if (want == listeningToSticks) return
        val info = serviceInfo ?: return
        info.motionEventSources = if (want) InputDevice.SOURCE_JOYSTICK else 0
        serviceInfo = info
        listeningToSticks = want
        if (!want) releaseStickDirections()
    }

    /** True while this service asks Android for key events. Main thread only. */
    private var filteringKeys = true

    /**
     * Sliver off: stop asking Android for key events at all, so every button goes straight to the
     * app on screen, and let go of anything held (its release would never arrive). Sliver on: ask
     * for them again.
     */
    private fun refreshKeyFilter() {
        val want = sliverOnCache
        if (want == filteringKeys) return
        val info = serviceInfo ?: return
        info.flags = if (want) {
            info.flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        } else {
            info.flags and AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS.inv()
        }
        serviceInfo = info
        filteringKeys = want
        if (!want) {
            releaseAllHolds("Sliver switched off")
            turboLoops.clear()
            heldScrollTargets.clear()
            endScroll()
            // A held volume input's release would never arrive either.
            volumeButtons.reset()
            volumeHeldDirection = 0
            mainHandler.removeCallbacks(volumeRepeat)
        }
    }

    /** Releases any held stick or D-pad direction, so nothing stays pressed when reading stops. */
    private fun releaseStickDirections() {
        for (code in stickTracker.reset()) handleInput(code, KeyEvent.ACTION_UP)
    }

    /** Controller movement, while [listeningToSticks]: each direction works like a button. */
    override fun onMotionEvent(event: MotionEvent) {
        ControllerTestRecorder.motion("play", event)
        mouse.onMotion(event)
        for (change in stickTracker.update(event)) {
            ControllerTestRecorder.direction("play", change.code, change.pressed)
            handleInput(change.code, if (change.pressed) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP)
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
        ControllerTestRecorder.key("play", event)
        return handleInput(BindableKeys.resolveKeyCode(event.keyCode, event.scanCode), event.action)
    }

    /** One press or release, from a key event or a stick direction. Returns true to consume it. */
    private fun handleInput(keyCode: Int, action: Int): Boolean {
        // The stick mouse's own inputs (click, right click, back, zoom) go to it first.
        if (mouse.onKey(keyCode, action)) return true
        // Then the system buttons (Home, Recents, Back), while mapping is on and nothing is being edited.
        val systemDecision = systemButtons.onKey(systemTarget(), keyCode, action)
        when (systemDecision.fire) {
            SystemButtonsResolver.SystemAction.HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
            SystemButtonsResolver.SystemAction.RECENTS -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            SystemButtonsResolver.SystemAction.BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
            null -> Unit
        }
        if (systemDecision.consume) return true
        // Then the swipe circles (Swipe left, Swipe right), under the same conditions.
        val swipeDecision = swipeButtons.onKey(swipeTargets(), keyCode, action)
        swipeDecision.fire.forEach { sendSwipe(it) }
        if (swipeDecision.consume) return true
        // Then the media volume circle (Volume up, Volume down), under the same conditions.
        val volumeDecision = volumeButtons.onKey(volumeTargets(), keyCode, action)
        applyVolumeHeld(volumeDecision.up, volumeDecision.down)
        if (volumeDecision.consume) return true
        val decision = keyCaptureResolver.onKeyEvent(
            keyCode = keyCode,
            action = action,
            mappingEnabled = mappingActive,
            // The shelf's own text box counts as "editor open" too, so mapped keyboard keys still
            // type into it instead of tapping the screen.
            editorOpen = AppState.isPlacementEditorOpen.value || AppState.isShelfTextInputOpen.value,
            targets = activeProfileTargetsCache,
        )
        decision.firedTarget?.let { onBoundTargetFired(it) }
        if (decision.releasedTargets.isNotEmpty()) onBoundTargetsReleased(decision.releasedTargets)
        return decision.consume
    }

    /**
     * Rotation (or any config change) invalidates every held pointer: a held stroke can only be
     * continued at the *same* screen point (`continueStroke` requires the new path to start where the
     * previous stroke ended), and this target's tap point has just moved to the other orientation's
     * placement. So lift everything rather than try to re-point it — the user is mid-rotation, not
     * mid-input.
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        releaseAllHolds("configuration changed")
    }

    /**
     * Lifts every held pointer and clears the resolver's held/down state, for the cases where the
     * physical release edge will never arrive. Goes through [onBoundTargetsReleased] so these lifts
     * honour the same minimum-hold floor as a normal release.
     */
    private fun releaseAllHolds(reason: String) {
        val stranded = keyCaptureResolver.reset()
        if (stranded.isEmpty()) return
        Log.d(TAG, "Releasing ${stranded.size} held pointer(s): $reason")
        onBoundTargetsReleased(stranded)
    }

    /**
     * A controller disconnecting mid-press is the main way a hold can be left stranded: the button's
     * `ACTION_UP` never arrives, so nothing would ever lift the synthetic pointer and the game is left
     * with a finger jammed on the screen. `onInputDeviceRemoved` is the direct signal for that, so it
     * releases everything held.
     *
     * Device *ids* are not matched against the press that opened each pointer — the framework key event
     * this service filters carries no device attribution through [KeyCaptureResolver], and any
     * disconnect while something is held is a good enough reason to let go. Released-then-reconnected
     * controllers simply start clean.
     */
    private val inputDeviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceRemoved(deviceId: Int) {
            releaseAllHolds("input device $deviceId removed")
        }

        override fun onInputDeviceAdded(deviceId: Int) = Unit

        override fun onInputDeviceChanged(deviceId: Int) = Unit
    }

    /**
     * A bound press just completed [target]'s binding (task P5). Resolve the current orientation's
     * placement; if there is none, **skip** — a target placed only in the other orientation is
     * "suspended" here, not mis-tapped (P6 will add the remap hint to this same skip). Otherwise
     * denormalize its center to screen px (reusing P3's `PlacementEditorMath` via
     * [TapDispatchResolver]) and put a synthetic pointer **down** there — held until the button is
     * released ([onBoundTargetsReleased]) — plus the confirmation flash if enabled. See the class
     * doc's "Tap dispatch" section for the threading/orientation reasoning.
     */
    private fun onBoundTargetFired(target: Target) {
        if (target.action == TargetAction.SCREENSHOT) {
            // The circle is only a placeholder, so this works in either orientation. Posted to the
            // main thread, like every gesture, to keep the key-dispatch thread free.
            mainHandler.post { performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT) }
            return
        }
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

        if (target.action.isScroll) {
            startScroll(target, point.xPx, point.yPx, metrics.heightPixels.toFloat())
            return
        }

        if (target.action == TargetAction.TURBO_TAP) {
            startTurbo(target, point.xPx, point.yPx, point.radiusPx)
            return
        }

        pressPointer(target.id, point.xPx, point.yPx)

        // Gate the *visual* flash on the setting (the tap above already fired regardless). Emitting
        // here rather than in OverlayService keeps the flash renderer a dumb "event in, flash out"
        // consumer — an event on AppState.tapFlashes always means "enabled AND a tap just fired".
        if (confirmationFlashEnabledCache) {
            AppState.emitTapFlash(point.xPx, point.yPx, point.radiusPx)
        }
    }

    /**
     * One synthetic pointer currently held down, keyed by target id in [heldPointers]. [stroke] is the
     * most recently dispatched `StrokeDescription` for this pointer — the handle `continueStroke` needs
     * to keep it down — and is `null` only between a press being recorded and its first dispatch (which
     * is how [dispatchHeldPointers] detects that the pointer set just grew). Main-thread only; no
     * synchronization.
     */
    private class HeldPointer(
        val targetId: String,
        val xPx: Float,
        val yPx: Float,
        val pressedAtUptimeMs: Long,
        var stroke: GestureDescription.StrokeDescription? = null,
        var maxHoldGuard: Runnable? = null,
    )

    /**
     * Synthetic pointers currently down, in press order. Only touched on the main thread (every entry
     * point posts through [mainHandler]), so a plain [LinkedHashMap] is safe.
     */
    private val heldPointers = LinkedHashMap<String, HeldPointer>()

    /** A zero-length path — a touch that doesn't move — at the given point. */
    private fun pathAt(xPx: Float, yPx: Float) = Path().apply { moveTo(xPx, yPx) }

    /**
     * Puts a synthetic pointer **down** at the target's mapped point and leaves it there until the
     * physical button is released. Idempotent per target: a target already held is ignored (the
     * resolver suppresses auto-repeat, but a duplicate press must never open a second pointer).
     *
     * Also arms a [MAX_HOLD_MS] safety lift. Nothing in the framework will ever lift this pointer for
     * us — see [dispatchHeldPointers] — so if the release edge never arrives (controller yanked
     * mid-press, a key event lost), the pointer would otherwise stay down forever and leave the game
     * unusable. The guard is the backstop that makes a stuck touch self-healing.
     */
    private fun pressPointer(targetId: String, xPx: Float, yPx: Float) {
        mainHandler.post {
            if (heldPointers.containsKey(targetId)) return@post
            val pointer = HeldPointer(
                targetId = targetId,
                xPx = xPx,
                yPx = yPx,
                pressedAtUptimeMs = SystemClock.uptimeMillis(),
            )
            heldPointers[targetId] = pointer
            pointer.maxHoldGuard = Runnable {
                Log.w(TAG, "Pointer for target=$targetId held past ${MAX_HOLD_MS}ms with no release; force-lifting")
                liftPointers(setOf(targetId))
            }.also { mainHandler.postDelayed(it, MAX_HOLD_MS) }
            dispatchHeldPointers(liftIds = emptySet())
        }
    }

    /**
     * The held buttons' release edge (see [KeyCaptureResolver]'s press-and-hold section): lifts those
     * pointers, so a physical press maps 1:1 onto a synthetic touch of the same length.
     *
     * A quick press is honoured but floored at [TAP_DURATION_MS]: if the release arrives sooner, the
     * lift is delayed by the remainder. Without that floor a fast tap would cut the touch short and
     * reintroduce exactly the "emulator never observes the press" bug that [TAP_DURATION_MS] fixed —
     * the continuation supersedes the down stroke's remaining time rather than queueing behind it.
     */
    private fun onBoundTargetsReleased(targets: List<Target>) {
        val turboIds = targets.filter { it.action == TargetAction.TURBO_TAP }.map { it.id }
        if (turboIds.isNotEmpty()) {
            // A released turbo button stops tapping; the tap it is on is lifted below like any tap.
            mainHandler.post { turboIds.forEach { turboLoops.remove(it) } }
        }
        val scrollIds = targets.filter { it.action.isScroll }.map { it.id }
        if (scrollIds.isNotEmpty()) {
            // A released scroll button finishes the swipe it is on, then stops (see runScrollChunk).
            mainHandler.post { heldScrollTargets.removeAll(scrollIds.toSet()) }
        }
        val ids = targets.filterNot { it.action.isScroll }.map { it.id }
        if (ids.isEmpty()) return
        mainHandler.post {
            val held = ids.filter { heldPointers.containsKey(it) }.toSet()
            if (held.isEmpty()) return@post
            val now = SystemClock.uptimeMillis()
            // One delay for the whole batch: the longest floor still outstanding across these pointers.
            val floorRemainingMs = held.maxOf { id ->
                val pressedAt = heldPointers.getValue(id).pressedAtUptimeMs
                (TAP_DURATION_MS - (now - pressedAt)).coerceAtLeast(0L)
            }
            if (floorRemainingMs > 0L) {
                mainHandler.postDelayed({ liftPointers(held) }, floorRemainingMs)
            } else {
                liftPointers(held)
            }
        }
    }

    // ---- turbo tap ----

    /** The running tap loop of each held turbo button, by target id. Main thread only. */
    private val turboLoops = HashMap<String, Runnable>()

    /**
     * A turbo tap button was pressed: tap its spot right away, then again every
     * [TurboSettings.periodMs] for as long as the button is held. Each tap is a normal
     * [TAP_DURATION_MS] touch, sent the same way a tap button's is, so other held buttons stay
     * held. Stops by itself after [MAX_HOLD_MS] in case the release never arrives.
     */
    private fun startTurbo(target: Target, xPx: Float, yPx: Float, radiusPx: Float) {
        mainHandler.post {
            if (turboLoops.containsKey(target.id)) return@post
            val periodMs = TurboSettings.periodMs(target.turboTapsPerSecond)
                .coerceAtLeast(TAP_DURATION_MS + TURBO_MIN_GAP_MS)
            val startedAtMs = SystemClock.uptimeMillis()
            val loop = object : Runnable {
                override fun run() {
                    if (turboLoops[target.id] !== this) return
                    if (SystemClock.uptimeMillis() - startedAtMs > MAX_HOLD_MS) {
                        turboLoops.remove(target.id)
                        return
                    }
                    pressPointer(target.id, xPx, yPx)
                    mainHandler.postDelayed({ liftPointers(setOf(target.id)) }, TAP_DURATION_MS)
                    if (confirmationFlashEnabledCache) AppState.emitTapFlash(xPx, yPx, radiusPx)
                    mainHandler.postDelayed(this, periodMs)
                }
            }
            turboLoops[target.id] = loop
            loop.run()
        }
    }

    /** Lifts [ids] (ignoring any already gone — a delayed lift can race a config-change reset). */
    private fun liftPointers(ids: Set<String>) {
        val present = ids.filter { heldPointers.containsKey(it) }.toSet()
        if (present.isEmpty()) return
        dispatchHeldPointers(liftIds = present)
    }

    /**
     * Rebuilds and dispatches the single [GestureDescription] describing **every** held pointer, with
     * the strokes in [liftIds] ending the touch (`willContinue = false`) and the rest keeping it down.
     *
     * Three framework constraints (verified against AOSP `GestureDescription` /
     * `MotionEventInjector`) dictate this shape — see issue #12 for the full notes:
     *  1. **A continued stroke keeps its pointer down after the gesture completes, with no timeout.**
     *     So a hold needs no keepalive loop: press dispatches once, release dispatches once, and the
     *     pointer simply stays down in between. It also means nothing lifts the pointer for us, hence
     *     [HeldPointer.maxHoldGuard].
     *  2. **A gesture that does not continue the down strokes cancels them** (`ACTION_CANCEL`). So
     *     every dispatch must carry a continuation for every *still-held* pointer, not just the one
     *     that changed — otherwise tapping one target would drop an unrelated held one.
     *  3. **A gesture may not mix new strokes with continuations** — the injector rejects the whole
     *     gesture with "unknown continued stroke id". So when the pointer set *grows* there is no way
     *     to add a finger to the existing gesture; every stroke must restart. That restart cancels and
     *     immediately re-presses the pointers already down, i.e. pressing a second target while
     *     holding a first causes a brief blip on the first. Unavoidable via `dispatchGesture`; the
     *     alternative (refusing the second press) would break holding a direction while tapping fire,
     *     which is the whole point of the feature.
     */
    private fun dispatchHeldPointers(liftIds: Set<String>) {
        // Any pointer with no stroke yet is brand new => nothing can be continued (constraint 3).
        val restartAll = heldPointers.values.any { it.stroke == null }
        val builder = GestureDescription.Builder()
        var strokeCount = 0

        for (pointer in heldPointers.values.toList()) {
            val lifting = pointer.targetId in liftIds
            val path = pathAt(pointer.xPx, pointer.yPx)
            val previous = pointer.stroke
            val stroke = if (restartAll || previous == null) {
                GestureDescription.StrokeDescription(path, 0L, TAP_DURATION_MS, !lifting)
            } else {
                // continueStroke requires the new path to start where the previous stroke ended; both
                // are the same zero-length path at this pointer's point, so that holds by construction.
                previous.continueStroke(path, 0L, TAP_DURATION_MS, !lifting)
            }
            builder.addStroke(stroke)
            strokeCount++

            if (lifting) {
                pointer.maxHoldGuard?.let { mainHandler.removeCallbacks(it) }
                heldPointers.remove(pointer.targetId)
            } else {
                pointer.stroke = stroke
            }
        }

        // "Gestures must have at least one stroke" — Builder.build() throws on an empty gesture.
        if (strokeCount == 0) return

        val started = dispatchGesture(builder.build(), tapResultCallback, null)
        if (!started) {
            Log.w(TAG, "dispatchGesture returned false ($strokeCount stroke(s), lifting=${liftIds.size})")
            // The gesture never reached the injector, so those pointers are not down and their stored
            // strokes are stale continuation handles. Drop everything rather than keep bookkeeping that
            // no longer matches reality (a stale handle would fail every later continueStroke anyway).
            forgetAllPointers()
        }
    }

    // ---- special scroll buttons ----

    /** Scroll buttons whose physical button is still held. Main thread only. */
    private val heldScrollTargets = HashSet<String>()

    /** The scroll button whose swipes are running now, or null. One scroll runs at a time. */
    private var scrollChainTargetId: String? = null

    /** When the running scroll started, for the [MAX_HOLD_MS] safety stop. */
    private var scrollChainStartedAtMs = 0L

    /**
     * A scroll button was pressed: do one slow swipe through its spot, then a short still pause so
     * the page stops. While the button stays held, swipes repeat back to back (see [runScrollChunk]).
     *
     * A new gesture replaces whatever was being dispatched, which cancels any held tap pointers, so
     * their bookkeeping is dropped here (constraint 2 in [dispatchHeldPointers]).
     */
    private fun startScroll(target: Target, xPx: Float, yPx: Float, screenHeightPx: Float) {
        mainHandler.post {
            heldScrollTargets.add(target.id)
            if (scrollChainTargetId != null) return@post
            if (heldPointers.isNotEmpty()) forgetAllPointers()
            scrollChainTargetId = target.id
            scrollChainStartedAtMs = SystemClock.uptimeMillis()
            runScrollChunk(target, xPx, yPx, screenHeightPx)
        }
    }

    /**
     * One plain swipe (finger down, slow straight move, finger up) through the button's spot. When
     * it finishes, the next one starts only if the button is still held.
     *
     * This is the simplest gesture Android supports, with no held or continued strokes, so it works
     * the same in every app. Build 7 used a held stroke followed by a still pause, and the scroll
     * buttons did nothing on device.
     */
    private fun runScrollChunk(target: Target, xPx: Float, yPx: Float, screenHeightPx: Float) {
        val line = ScrollGestureMath.swipeLine(
            action = target.action,
            centerYPx = yPx,
            screenHeightPx = screenHeightPx,
            distancePercent = target.scrollDistancePercent,
            speed = target.scrollSpeed,
            density = resources.displayMetrics.density,
        )
        val swipePath = Path().apply {
            moveTo(xPx, line.startYPx)
            lineTo(xPx, line.endYPx)
        }
        val swipe = GestureDescription.StrokeDescription(swipePath, 0L, line.durationMs)
        val started = dispatchGesture(
            GestureDescription.Builder().addStroke(swipe).build(),
            object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    val keepGoing = target.id in heldScrollTargets &&
                        scrollChainTargetId == target.id &&
                        SystemClock.uptimeMillis() - scrollChainStartedAtMs < MAX_HOLD_MS
                    if (keepGoing) runScrollChunk(target, xPx, yPx, screenHeightPx) else endScroll()
                }

                // Another gesture (for example a tap button) took over the screen: stop scrolling.
                override fun onCancelled(gestureDescription: GestureDescription?) = endScroll()
            },
            mainHandler,
        )
        if (!started) {
            Log.w(TAG, "Scroll dispatchGesture returned false for target=${target.id}")
            endScroll()
        }
    }

    private fun endScroll() {
        scrollChainTargetId = null
    }

    /** Drops all pointer bookkeeping + guards without dispatching (the touch is already gone/invalid). */
    private fun forgetAllPointers() {
        heldPointers.values.forEach { pointer ->
            pointer.maxHoldGuard?.let { mainHandler.removeCallbacks(it) }
        }
        heldPointers.clear()
    }

    /**
     * Logging only, deliberately. In particular `onCancelled` must **not** drop the pointer bookkeeping:
     * restarting the gesture to add a pointer (constraint 3 in [dispatchHeldPointers]) cancels the
     * previous gesture by design, so its `onCancelled` arrives *after* the replacement is already in
     * flight — acting on it would wipe pointers that are legitimately down. `MAX_HOLD_MS` is the
     * backstop for a genuinely lost touch instead. Note `onCompleted` fires when the gesture's strokes
     * finish, which for a continued stroke is *not* the pointer coming up.
     */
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
        getSystemService(InputManager::class.java)?.unregisterInputDeviceListener(inputDeviceListener)
        // Lift anything still down, then drop all held-key state so a later reconnect starts clean.
        // Runs on the main thread, so the lift dispatch happens inline rather than via a post that
        // might never run on a dying service.
        val stranded = keyCaptureResolver.reset()
        if (stranded.isNotEmpty()) liftPointers(stranded.map { it.id }.toSet())
        forgetAllPointers()
        turboLoops.clear()
        heldScrollTargets.clear()
        endScroll()
        mouse.setActive(null)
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

        /** Media volume held: wait this long after the first step before repeating. */
        const val VOLUME_REPEAT_FIRST_MS = 400L

        /** Media volume held: time between repeated steps. */
        const val VOLUME_REPEAT_MS = 120L

        /**
         * Hard ceiling on how long a single synthetic pointer stays down without a release edge, after
         * which it is force-lifted (`HeldPointer.maxHoldGuard`).
         *
         * Nothing in the framework will lift a continued stroke for us — the injector has no timeout
         * (see [dispatchHeldPointers]) — so a lost `ACTION_UP` means a touch jammed on the screen until
         * the service restarts, which is far worse than a hold ending early. `onInputDeviceRemoved`
         * covers the common cause (controller disconnected mid-press); this covers everything else.
         *
         * 60 s is well past any plausible deliberate hold (holding a direction across a long level)
         * while still self-healing rather than leaving a touch stuck until the service restarts.
         */
        const val MAX_HOLD_MS = 60_000L

        /** Shortest pause between the end of one turbo tap and the start of the next. */
        const val TURBO_MIN_GAP_MS = 20L
    }
}
