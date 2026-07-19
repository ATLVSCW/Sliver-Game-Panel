package com.peteybytes.sliver.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.IBinder
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import com.peteybytes.sliver.data.SettingsRepository
import com.peteybytes.sliver.data.model.DockSide
import com.peteybytes.sliver.data.model.ProfilesState
import com.peteybytes.sliver.data.model.Settings
import com.peteybytes.sliver.data.model.ShelfSizingMode
import com.peteybytes.sliver.data.model.ShelfTab
import com.peteybytes.sliver.data.model.SliverStyle
import com.peteybytes.sliver.cache.CacheAssist
import com.peteybytes.sliver.foreground.AppState
import com.peteybytes.sliver.foreground.TapFlashEvent
import com.peteybytes.sliver.overlay.SHELF_PANEL_WIDTH_DP
import com.peteybytes.sliver.overlay.ShelfDragMath
import com.peteybytes.sliver.overlay.ShelfPanel
import com.peteybytes.sliver.overlay.ShelfTelemetry
import com.peteybytes.sliver.overlay.ShelfWindowLayout
import com.peteybytes.sliver.overlay.PlacementEditor
import com.peteybytes.sliver.overlay.PlacementEditorController
import com.peteybytes.sliver.overlay.SliverCollapsed
import com.peteybytes.sliver.overlay.SliverDragMath
import com.peteybytes.sliver.overlay.SliverWindowLayout
import com.peteybytes.sliver.overlay.TAP_FLASH_GLOW_PADDING_DP
import com.peteybytes.sliver.overlay.TAP_FLASH_MILLIS
import com.peteybytes.sliver.overlay.TAP_FLASH_REDUCED_MILLIS
import com.peteybytes.sliver.overlay.TapConfirmationFlash
import com.peteybytes.sliver.overlay.TempAlertMath
import com.peteybytes.sliver.overlay.shelfTelemetryFrom
import com.peteybytes.sliver.telemetry.FpsEstimator
import com.peteybytes.sliver.telemetry.TelemetrySampler
import com.peteybytes.sliver.ui.config.isUsageAccessGranted
import com.peteybytes.sliver.ui.theme.SliverTheme
import com.peteybytes.sliver.ui.theme.reducedMotionActive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Foreground service that owns the overlay [WindowManager] and draws the collapsed sliver as a
 * `ComposeView` added directly to a window (no host Activity — see [OverlayLifecycleOwner] /
 * ADR-0001).
 *
 * ## When it runs
 *
 * [SliverAccessibilityService] starts this service (via `startForegroundService`) when a watched
 * app enters the foreground and stops it (`stopService`) when the foreground leaves all watched
 * apps. So the whole *existence* of a running `OverlayService` instance already means "a watched
 * app is foreground" — this service does not re-derive that. It only needs the current package
 * *name* (from [AppState.currentForegroundPackage]) for the foreground notification text (and,
 * later, the info-style header / shelf header). Show == service created; hide == service destroyed.
 *
 * ## Foreground-service type
 *
 * Declared as `specialUse` (`FOREGROUND_SERVICE_TYPE_SPECIAL_USE`). There is no dedicated Android
 * foreground-service type for "draw a WindowManager overlay"; per Android 14+/UpsideDownCake
 * guidance, `specialUse` (with a `PropertyName`/subtype declared in the manifest) is the correct
 * catch-all when no more specific type (location, media, camera, connectedDevice, etc.) fits an
 * overlay/telemetry HUD. See the manifest's `<property>` on this service for the subtype string.
 *
 * ## Teardown
 *
 * [onDestroy] removes the sliver view from the WindowManager, destroys the [OverlayLifecycleOwner],
 * and stops foreground/notification. [onTaskRemoved] is handled to stop cleanly if the app's task
 * is swiped away while a watched app is (somehow) still foreground — a defensive belt-and-braces
 * stop, not core logic (the accessibility service is the primary stop trigger).
 */
class OverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var settingsRepository: SettingsRepository

    private var sliverView: ComposeView? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null

    private var serviceScope: CoroutineScope? = null

    /**
     * Task 11: samples CPU/GPU/battery temp, CPU%, and RAM on a ~1.5s cadence. Per the plan's
     * "only while sliver/shelf visible" requirement, started in [onCreate] and stopped in
     * [onDestroy] — this service's own existence already *is* "sliver/shelf visible" (see this
     * class's top doc comment: "Show == service created; hide == service destroyed"), so those
     * two lifecycle hooks are the correct, minimal start/stop points without needing any separate
     * visibility signal. [TelemetrySampler.snapshots] is collected (task 13) inside
     * [addShelfWindow]'s `setContent` block via `collectAsState`, combined with
     * [fpsEstimator]'s own flow into one [ShelfTelemetry] via [shelfTelemetryFrom] and passed down
     * to [ShelfPanel] — see that call site for the actual wiring. Also collected independently
     * inside [addSliverWindow]'s own `setContent` block (task 14, for the temp-alert pulse; task 19,
     * for [SliverStyle.INFO_STYLE]'s live digits) so both stay live even while the shelf is closed.
     *
     * Constructed in [onCreate], not as a property initializer: [TelemetrySampler]'s constructor
     * calls `context.applicationContext`, and a `Service`'s base context isn't attached yet during
     * its own field-initializer/constructor phase (`attachBaseContext` runs after construction) —
     * building this eagerly here throws a `NullPointerException` on every single service start.
     */
    private lateinit var telemetrySampler: TelemetrySampler

    /**
     * Task 12: `Choreographer`-frame-callback-based display-smoothness *estimate* (AC8 — see
     * [FpsEstimator]'s own class doc comment for why this is honestly labeled an estimate, not the
     * watched app's true framerate). Started/stopped identically to [telemetrySampler] — this
     * service's own lifecycle already *is* the "sliver/shelf visible" window (see this class's top
     * doc comment), so `onCreate`/`onDestroy` are the correct, minimal start/stop points here too.
     * [FpsEstimator.fpsEstimate] is collected (task 13) alongside [telemetrySampler.snapshots] —
     * see [addShelfWindow]. Also collected inside [addSliverWindow] (task 19) for
     * [SliverStyle.INFO_STYLE]'s live FPS digit.
     */
    private val fpsEstimator = FpsEstimator()

    /**
     * Current foreground watched-app package, mirrored from [AppState] for the notification text.
     * Backed by Compose state so recomposition could later pick it up (info-style header, etc.).
     */
    private var foregroundPackage by mutableStateOf<String?>(null)

    // ---- Task 16: manual-show mode (QS tile + notification action, AC7) ----
    //
    // Normal path (task 6): SliverAccessibilityService starts this service with a plain,
    // extra-less Intent on watched-app enter. Fallback path (task 16): SliverTileService or
    // ManualShowNotifier's notification action starts it with EXTRA_MANUAL_MODE = true, for use
    // when accessibility is denied (so the normal path can never fire) or whenever the user just
    // wants to force-show the sliver. See ShelfPanel's `manualMode` param / ShelfMappingTab
    // for where this flag surfaces as an explainer.
    //
    // Read-timing note: unlike every other per-session field above (foregroundPackage, dockSide,
    // style, ...), this one is NOT derived in onCreate — Service.onCreate() receives no Intent at
    // all in the Android lifecycle, only onStartCommand(intent, ...) does. onStartCommand always
    // runs once immediately after onCreate for a freshly-started instance (and again, redundantly,
    // if the OS or a caller re-delivers a start while already running — see onStartCommand's own
    // doc comment), so by the time a user could possibly interact with the sliver/shelf (which
    // requires the window to already be on screen), this field already holds the correct,
    // freshly-derived value from the most recent start Intent. Deliberately re-derived (not merged
    // with the previous value) on every onStartCommand call: if a normal accessibility-triggered
    // start Intent arrives on an already-manually-shown instance (a watched app just entered
    // foreground while the manual sliver was up), the instance correctly flips back to
    // non-manual/normal mode — the accessibility-driven reason is now the live, correct one.
    private var manualMode: Boolean = false

    // ---- Task 8: drag/reposition/edge-switch live state ----
    //
    // These mirror what's currently applied to the live WindowManager.LayoutParams while a drag is
    // in progress. They are read/mutated only from the main thread (this service's default
    // dispatcher context and Compose's gesture callbacks both run on Dispatchers.Main), so no
    // synchronization is needed.

    /**
     * Dock side currently applied to the live window (may differ from settings mid-drag). Backed
     * by Compose state (not a plain `var`) so [SliverCollapsed]'s content-alignment recomposes
     * immediately when an edge-switch drag flips it — otherwise the composable would keep pinning
     * its visible line to the *old* edge's alignment inside the (now relocated) window until the
     * next unrelated recomposition.
     */
    private var currentDockSide: DockSide by mutableStateOf(DockSide.RIGHT)

    /**
     * Sliver style applied at the moment the window was last (re)attached (task 7). No longer the
     * source `SliverCollapsed` renders from — task 21 switched that to a live `collectAsState` read
     * (see the "Task 14: temp alert" doc section below, which this now follows the same reasoning
     * as) so the Stats tab's "Info style" toggle takes effect immediately without needing a window
     * re-add. Kept only for [buildLayoutParams]'s window-size calculation at attach time (which,
     * per `SliverWindowLayout.windowSizeDp`'s doc comment, is actually identical for both styles
     * today, but this keeps the call site style-aware in case that ever changes).
     */
    private var currentStyle: SliverStyle = SliverStyle.THIN_LINE

    /**
     * Normalized 0f..1f vertical offset currently applied to the live window, seeded from
     * `Settings.sliverOffsetPortrait`/`sliverOffsetLandscape` (whichever matches the orientation
     * live at attach time) and updated in real time as a vertical drag proceeds.
     */
    private var currentVerticalOffset: Float = 0.5f

    /** Usable vertical travel range in px for the current screen: height minus hit-zone height. */
    private var verticalTravelRangePx: Float = 0f

    /** Screen width in dp, used for the edge-switch drag threshold ([SliverDragMath]). */
    private var screenWidthDp: Float = 0f

    /** Density, cached once per window attach for px<->dp conversions during a live drag. */
    private var density: Float = 1f

    /** True once an edge-switch (long-press) drag has crossed the threshold and flipped sides. */
    private var edgeSwitchAppliedThisGesture: Boolean = false

    // ---- Task 9: shelf/drawer window state ----
    //
    // A second WindowManager window, added lazily the first time the drawer starts opening
    // (either a drag-out from the sliver hit zone or a plain tap) and removed once it's fully
    // closed again — see `addShelfWindow`/`removeShelfWindow`. All fields below are main-thread
    // only, same as the task-8 drag state above.

    /**
     * The window root actually added to the [WindowManager] — a [ShelfWindowRoot] wrapping the
     * shelf's [ComposeView] as its single child (see [ShelfWindowRoot]'s doc comment for why a
     * wrapper is needed rather than adding the `ComposeView` itself).
     */
    private var shelfWindowRoot: android.view.View? = null
    private var shelfLifecycleOwner: OverlayLifecycleOwner? = null

    /** True while the shelf window is added to the WindowManager at all (open, opening, or closing). */
    private val isShelfWindowPresent: Boolean get() = shelfWindowRoot != null

    /** True once the drawer has fully snapped open (post-animation), false otherwise. */
    private var isShelfOpen: Boolean = false

    /** Panel width in px, cached at shelf-window-add time from [SHELF_PANEL_WIDTH_DP] * density. */
    private var shelfPanelWidthPx: Float = 0f

    /**
     * Live reveal distance in px, dragged out from the edge (0 = fully closed/tucked, equal to
     * [shelfPanelWidthPx] = fully open). Backed by Compose state so [ShelfPanel]'s alpha /
     * position recomposes live while a drag is in progress.
     */
    private var shelfDragDistancePx by mutableFloatStateOf(0f)

    /** True while a finger-tracking open or push-back-close drag is actively in progress. */
    private var isShelfDragging: Boolean = false

    private var shelfSnapAnimation: kotlinx.coroutines.Job? = null

    // ---- Task P3: placement editor window state ----
    //
    // A *third* WindowManager window (own root view + own OverlayLifecycleOwner, same reuse pattern
    // as the shelf window), added when the Key adapter is pressed and removed on Done. Unlike the
    // sliver/shelf windows it is intentionally **focusable** (no FLAG_NOT_FOCUSABLE) so its root view
    // can read raw controller KeyEvents for the add-button "press a physical button" prompt — see
    // `buildEditorLayoutParams`/`EditorWindowRoot` and PlacementEditorController's scope-boundary doc
    // comment (this editor-local capture is architecturally separate from P4's always-on gameplay
    // filter). Only ever present while a placement-editor session is open, so nothing here renders
    // during play. All fields main-thread only, same as the shelf state above.

    private var editorWindowRoot: android.view.View? = null
    private var editorLifecycleOwner: OverlayLifecycleOwner? = null
    private var editorController: PlacementEditorController? = null
    private var editorProfileId: String? = null

    private val isEditorPresent: Boolean get() = editorWindowRoot != null

    // ---- Task P5: tap confirmation flash windows ----
    //
    // Each dispatched bound-press tap gets its own short-lived, tap-point-positioned overlay window
    // rendering TapConfirmationFlash, added and then auto-removed after the flash completes (see
    // showTapFlash). A flash needs to render at an arbitrary screen point, so it's its own tiny
    // window rather than part of the edge-docked sliver/shelf windows. Crucially FLAG_NOT_TOUCHABLE
    // so the flash never absorbs a touch over the game underneath (AC10 "disturbing no other
    // input"). Tracked here only so any still-animating flashes are torn down if the service dies
    // mid-flash; the normal removal path is each flash's own timed coroutine. Main-thread only.

    private val activeFlashViews = mutableSetOf<android.view.View>()

    // ---- Task 10: shelf shell state (sizing mode, last tab, header label) ----

    /**
     * `Settings.shelfSizingMode` read once at shelf-window-add time (task 10). Re-read on every
     * [addShelfWindow] call (the window is added/removed per open/close cycle — see this section's
     * top doc comment — so a settings change made while the shelf was closed is picked up
     * naturally on the next open without needing a live-observing collector).
     */
    private var currentShelfSizingMode: ShelfSizingMode = ShelfSizingMode.FULL_HEIGHT

    /**
     * `Settings.lastTab` read once at shelf-window-add time, used as [ShelfPanel]'s initial tab
     * selection so re-opening the drawer remembers the last-active tab (task 10).
     */
    private var currentLastTab: ShelfTab = ShelfTab.STATS

    // ---- Task 14: temp alert ----
    //
    // Unlike dock side/shelf sizing/last tab (all read *once* at the relevant window's add time,
    // per those sections' own doc comments), `tempAlertEnabled`/`tempAlertThresholdCelsius` are
    // collected LIVE via `settingsRepository.settings.collectAsState(...)` inside both
    // `addSliverWindow`'s and `addShelfWindow`'s `setContent` blocks. This is deliberate: the
    // sliver window is long-lived (added once per watched-app session) and must start/stop pulsing
    // the moment the always-running `telemetrySampler` crosses the threshold or the user disables
    // the alert from the (separately windowed) Stats tab — waiting for the next window-add would
    // mean the pulse could only ever change on the next drawer open/close, which fails this task's
    // "disabling stops it" requirement outright. See `TempAlertMath.shouldPulse`'s doc comment for
    // the actual decision logic and trigger-source reasoning, and `SliverCollapsed`'s "Temp alert
    // pulse" doc section for how `pulseAlert` drives the collapsed sliver's glow animation. The
    // Stats tab's toggle/stepper row writes back through the same `settingsRepository.updateSettings
    // { }` transform API already used by every prior settings-writing task
    // (`onTempAlertEnabledChanged`/`onTempAlertThresholdChanged`, below).
    //
    // Task 21 note: `sliverStyle`/`opacityWhenIdle` were *originally* read once at window-add time
    // (like dock side/shelf sizing above) — that was fine while nothing could ever change them
    // (Finding 4: no UI control existed at all). Now that the Stats tab's Display section can
    // change them mid-session, `addSliverWindow` reads them the same LIVE way as
    // `tempAlertEnabled`/`tempAlertThresholdCelsius` above (same `liveSettings` collector, no
    // second collector needed) so the "Info style" toggle and "Idle opacity" stepper apply to the
    // already-open sliver immediately. `shelfSizingMode` stayed read-once-per-open (see that
    // section's doc comment): it drives the shelf *window's* height at `LayoutParams` construction
    // time, not a plain Compose-recomposed value, so a live mid-session resize would need a
    // materially bigger change (tearing down/re-adding the window, or a live `updateViewLayout`
    // height change) than this task's "add the missing write path" scope — the review's own verify
    // line only asks that it "changes drawer height", not that it does so without a close/reopen.

    // ---- Task 15: cache assist ----
    //
    // "Clear cache" (AC6) reads the current foreground watched package at *tap* time (not
    // shelf-open time) via `foregroundPackage` — the same field this class already keeps mirrored
    // from `AppState.currentForegroundPackage` for the notification text — so the deep-link always
    // targets whichever app is actually foreground right now. Cache-*size display*, by contrast, is
    // resolved once per `addShelfWindow()` call (same read-once-per-open pattern as
    // `resolveEmulatorLabel`, task 10): `StorageStatsManager.queryStatsForPackage` is a heavier
    // synchronous I/O call than this service's usual ~1-2s telemetry poll cadence is meant for (see
    // `telemetrySampler`'s own doc comment), and the cache size has no reason to change live while
    // one drawer-open session is in progress, so polling it on every telemetry tick would be pure
    // waste. See `CacheAssist`'s own class doc comment for the Usage-Access gating and
    // Intent-construction contract.

    // ---- Task P2: Mapping tab ----
    //
    // `settingsRepository.profilesState` (task P1) is collected LIVE inside `addShelfWindow`'s
    // `setContent` block, same `collectAsState` pattern/reasoning as `Settings.tempAlertEnabled`
    // above: switching profiles (AC11) must make the newly active profile's targets visible in the
    // already-open drawer immediately, not only on the next drawer open/close cycle. `mappingEnabled`
    // (`Settings.mappingEnabled`, added by this task) rides along on the same already-live
    // `liveSettings` collector `addShelfWindow` already reads for the temp-alert row — no second
    // settings collector needed.
    //
    // Every P2 write (toggle, switch/create/rename profile) reuses this class's established
    // "fire a suspend call on `serviceScope`, let the live collector above pick up the change"
    // pattern (`onTempAlertEnabledChanged` et al.) — see each method below for specifics. Profile
    // name validation (`ProfileNaming.isValidNewName`) happens in `ShelfMappingTab` itself before
    // these callbacks are ever invoked (live, so the confirm button is disabled on invalid input),
    // so the names arriving here are already trimmed/valid; no re-validation is done at this layer.

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "onCreate — starting foreground overlay")

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        settingsRepository = SettingsRepository(applicationContext)
        telemetrySampler = TelemetrySampler(this)
        OverlayServiceState.onServiceCreated()

        foregroundPackage = AppState.currentForegroundPackage.value
        startAsForeground(foregroundPackage)

        // AndroidUiDispatcher.Main (not Dispatchers.Main.immediate) — it's a main-thread dispatcher
        // *combined with* a MonotonicFrameClock (Choreographer-driven), which animateShelfOpen/
        // animateShelfClosed's Animatable.animateTo calls require. Without a frame clock in this
        // scope's context, animateTo throws IllegalStateException("A MonotonicFrameClock is not
        // available...") the first time it's driven — there's no host Composable here to supply one
        // implicitly (cf. OverlayLifecycleOwner's doc comment on why nothing here has a host).
        val scope = CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main)
        serviceScope = scope

        // Keep the notification text (and future info-style header) in sync with the foreground app
        // while this instance lives. The accessibility service still owns start/stop.
        scope.launch {
            AppState.currentForegroundPackage.collect { pkg ->
                if (pkg != null && pkg != foregroundPackage) {
                    foregroundPackage = pkg
                    updateNotification(pkg)
                }
            }
        }

        // Task P5: render a spectral-violet confirmation flash whenever the accessibility service
        // dispatches a bound-press tap. It emits a TapFlashEvent (screen px) only when the flash
        // setting is on, so this renders every event unconditionally — see showTapFlash + AppState.
        scope.launch {
            AppState.tapFlashes.collect { event -> showTapFlash(event) }
        }

        addSliverWindow()
        telemetrySampler.start(scope, settingsRepository)
        fpsEstimator.start(scope)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Foreground promotion + window attach happen in onCreate. If the OS re-delivers a start
        // (it shouldn't, given START_NOT_STICKY and the accessibility-service-driven lifecycle) —
        // or a tile/notification tap starts an already-running instance — ensure we're still
        // foreground and the window is present.
        Log.d(TAG, "onStartCommand")
        // Task 16: re-derive manualMode fresh from this call's Intent every time — see this
        // class's "Task 16: manual-show mode" field doc comment for why this is deliberately not
        // merged with the previous value.
        manualMode = intent?.getBooleanExtra(EXTRA_MANUAL_MODE, false) ?: false
        OverlayServiceState.updateManualMode(manualMode)
        if (sliverView == null) addSliverWindow()
        return START_NOT_STICKY
    }

    /**
     * Builds the collapsed-sliver [ComposeView], wires it with an [OverlayLifecycleOwner], and adds
     * it to the [WindowManager]. Window size comes from [SliverWindowLayout] (pure logic); initial
     * gravity/position is driven by the persisted dock-side + sliver-style + per-orientation
     * vertical-offset settings (read once, synchronously, with sane defaults if the read fails so
     * the sliver always appears).
     *
     * ## Task 8 mechanism: how the visible sliver "follows the finger"
     *
     * The overlay window is intentionally small (wraps the ~24x120dp hit zone, not the full screen
     * — see [SliverWindowLayout]). Two designs were considered for making the visible line track a
     * drag in real time:
     *
     *  1. **Oversized window + internal Compose offset**: size the window to span the *entire*
     *     screen edge height (or width, for edge-switching) and move the visible content inside it
     *     via a Compose `Modifier.offset`, leaving the window itself stationary.
     *  2. **Small window + `WindowManager.updateViewLayout`**: keep the window exactly hit-zone
     *     sized, and physically move the *window* (`LayoutParams.y`/`x`/`gravity`) live as the drag
     *     proceeds.
     *
     * **Chose (2).** A full-height/full-width window would make the *entire* invisible hit zone
     * span the whole edge (or the whole screen, for the edge-switch drag, since dragging crosses
     * the middle of the screen while long-pressed), which would silently absorb touches over the
     * game underneath that currently pass through everywhere except the small 24x120dp hit zone —
     * a real functional regression (this app's core promise is "quick access... without disturbing
     * anything else", CONTEXT.md). `updateViewLayout` keeps the hit zone exactly as small as it's
     * always been, at the cost of one extra system call per drag-frame, which `WindowManager` is
     * designed to handle cheaply for exactly this live-follow-the-finger use case (it's the same
     * mechanism system floating-window apps like Facebook Chat Heads use).
     *
     * Gravity is set to `Gravity.TOP or <horizontal>` (not `CENTER_VERTICAL`) so `LayoutParams.y`
     * is a plain top-anchored pixel offset — [SliverDragMath.offsetToYPx] converts the normalized
     * 0f..1f setting into that same coordinate space.
     */
    private fun addSliverWindow() {
        if (sliverView != null) return

        val settings = runCatching {
            kotlinx.coroutines.runBlocking { settingsRepository.currentSettings() }
        }.getOrNull()
        val dockSide = settings?.dockSide ?: DockSide.RIGHT
        // `idleOpacity` has no local val here (unlike `style`/`dockSide`): it drives no window-size
        // or LayoutParams decision, only a plain composable parameter, so there is nothing for it
        // to seed before the Composable below runs — it's read straight from `liveSettings` there
        // (task 21; see the "Task 21 note" doc comment a few lines up).
        val style = settings?.sliverStyle ?: SliverStyle.THIN_LINE

        density = resources.displayMetrics.density
        val displayMetrics = resources.displayMetrics
        val screenHeightPx = displayMetrics.heightPixels.toFloat()
        screenWidthDp = displayMetrics.widthPixels / density
        val sizeDp = SliverWindowLayout.windowSizeDp(style)
        verticalTravelRangePx = (screenHeightPx - sizeDp.heightDp * density).coerceAtLeast(0f)

        currentDockSide = dockSide
        currentStyle = style
        currentVerticalOffset = offsetForCurrentOrientation(settings ?: Settings())

        val initialSettings = settings ?: Settings()
        // Task 18 (AC9): read the system reduced-motion setting once at window-add time (same
        // read-once pattern as dockSide/style above); when on, SliverCollapsed disables its
        // fade-in/idle-dim/temp-alert-pulse animations.
        val reduceMotion = reducedMotionActive(this)
        val owner = OverlayLifecycleOwner()
        val view = ComposeView(this).apply {
            setContent {
                SliverTheme {
                    // Task 14: live-collected (not read-once) so the pulse both starts the moment a
                    // poll crosses the threshold AND stops the moment the user disables the alert
                    // from the Stats tab — see this section's "Task 14: temp alert" doc note below
                    // and TempAlertMath.shouldPulse's own doc comment for the trigger-source
                    // reasoning. This works "even when the shelf is closed" because both sources are
                    // driven by this service's own always-running telemetrySampler/settingsRepository,
                    // not by anything the (lazily-added) shelf window does.
                    val liveSettings by settingsRepository.settings.collectAsState(initial = initialSettings)
                    // Task 21: sliverStyle/opacityWhenIdle now read from the same live collector as
                    // tempAlertEnabled/tempAlertThresholdCelsius above (see this class's "Task 21
                    // note" in the "Task 14: temp alert" doc section) rather than the once-read
                    // local `style` val above — that local still exists only to build the initial
                    // WindowManager LayoutParams/log line before this Composable has ever run.
                    val snapshot by telemetrySampler.snapshots.collectAsState()
                    // Task 19: same live-collected source addShelfWindow already uses for
                    // ShelfTelemetry (shelfTelemetryFrom) — collected here too so INFO_STYLE's
                    // digits stay live even while the shelf/drawer is closed, matching this
                    // window's existing "no dependency on the shelf window being present at all"
                    // pattern already established for pulseAlert above.
                    val fps by fpsEstimator.fpsEstimate.collectAsState()
                    val pulseAlert = TempAlertMath.shouldPulse(
                        enabled = liveSettings.tempAlertEnabled,
                        thresholdCelsius = liveSettings.tempAlertThresholdCelsius,
                        cpuTempCelsius = snapshot.cpuTempCelsius,
                        gpuTempCelsius = snapshot.gpuTempCelsius,
                        batteryTempCelsius = snapshot.batteryTempCelsius,
                    )
                    SliverCollapsed(
                        dockSide = currentDockSide,
                        style = liveSettings.sliverStyle,
                        idleOpacity = liveSettings.opacityWhenIdle,
                        reduceMotion = reduceMotion,
                        pulseAlert = pulseAlert,
                        cpuTempCelsius = snapshot.cpuTempCelsius,
                        fpsEstimate = fps,
                        onTap = { onSliverTap() },
                        onVerticalDrag = { deltaPx -> onVerticalDrag(deltaPx) },
                        onEdgeSwitchDrag = { cumulativeDeltaPx -> onEdgeSwitchDrag(cumulativeDeltaPx) },
                        onOpenDrawerDrag = { cumulativeDeltaPx -> onOpenDrawerDrag(cumulativeDeltaPx) },
                        onOpenDrawerDragEnd = { velocityPxPerSec -> onOpenDrawerDragEnd(velocityPxPerSec) },
                        onDragEnd = { onDragEnd() },
                    )
                }
            }
        }
        // Owners must be attached BEFORE addView, or Compose won't compose (ADR-0001).
        owner.attachTo(view)

        val params = buildLayoutParams(style)
        runCatching { windowManager.addView(view, params) }
            .onFailure { Log.e(TAG, "Failed to add sliver window", it) }
            .onSuccess {
                sliverView = view
                lifecycleOwner = owner
                Log.i(TAG, "Sliver window added (dock=$dockSide, style=$style)")
            }
    }

    /** Which of `Settings.sliverOffsetPortrait`/`sliverOffsetLandscape` applies right now. */
    private fun offsetForCurrentOrientation(settings: Settings): Float =
        if (isLandscape()) settings.sliverOffsetLandscape else settings.sliverOffsetPortrait

    /**
     * Orientation read choice: `Resources.getSystem().configuration.orientation` (equivalently
     * here, `resources.configuration.orientation` on this Service's own `Resources`, since a
     * Service's `Resources` already reflects the device's current configuration — there is no
     * Activity in this window's hierarchy to consult, so `LocalConfiguration.current` inside the
     * Composable is not a reliable source here: the ComposeView's `Resources` come from this same
     * Service context, not from an Activity that receives live `onConfigurationChanged` recompose
     * triggers). Read fresh at drag-end (persistence time) rather than cached from attach time, so
     * a rotation that happens mid-session before the next drag doesn't persist to the wrong key.
     */
    private fun isLandscape(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun buildLayoutParams(style: SliverStyle): WindowManager.LayoutParams {
        val sizeDp = SliverWindowLayout.windowSizeDp(style)
        return WindowManager.LayoutParams(
            (sizeDp.widthDp * density).toInt(),
            (sizeDp.heightDp * density).toInt(),
            // Modern non-root overlay window type; requires SYSTEM_ALERT_WINDOW (declared, task 1/5).
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // NOT_FOCUSABLE so we never steal input focus from the game underneath. LAYOUT_IN_SCREEN
            // so the window is positioned against the full screen (edge-docked) rather than being
            // inset by system decorations.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = horizontalGravity(currentDockSide) or Gravity.TOP
            y = SliverDragMath.offsetToYPx(currentVerticalOffset, verticalTravelRangePx)
        }
    }

    private fun horizontalGravity(dockSide: DockSide): Int = when (dockSide) {
        DockSide.RIGHT -> Gravity.END
        DockSide.LEFT -> Gravity.START
    }

    // ---- Task 8: live drag handling ----
    //
    // Called from the SliverCollapsed composable's gesture callbacks (SliverCollapsed.kt), which
    // run on the main thread (Compose's default dispatcher for a WindowManager-hosted ComposeView
    // is the main thread here, matching where windowManager.updateViewLayout must be called from).

    /** Plain vertical drag: reposition live, following the finger. */
    private fun onVerticalDrag(deltaPx: Float) {
        val view = sliverView ?: return
        val params = view.layoutParams as? WindowManager.LayoutParams ?: return
        currentVerticalOffset = SliverDragMath.nextOffset(
            currentOffset = currentVerticalOffset,
            deltaPx = deltaPx,
            travelRangePx = verticalTravelRangePx,
        )
        params.y = SliverDragMath.offsetToYPx(currentVerticalOffset, verticalTravelRangePx)
        runCatching { windowManager.updateViewLayout(view, params) }
            .onFailure { Log.w(TAG, "updateViewLayout failed during vertical drag", it) }
    }

    /**
     * Long-press-drag: once [SliverDragMath.crossedEdgeSwitchThreshold] is crossed, flips
     * [currentDockSide] to the opposite edge and moves the window there live via
     * `updateViewLayout` (gravity + x change), matching the same "move the small window, don't
     * enlarge it" mechanism used for vertical reposition — see [addSliverWindow]'s doc comment.
     * Only flips once per gesture (further movement past the threshold within the same drag is a
     * no-op) so the sliver doesn't flicker back and forth if the finger hovers near the midpoint.
     */
    private fun onEdgeSwitchDrag(cumulativeDeltaPx: Float) {
        if (edgeSwitchAppliedThisGesture) return
        val cumulativeDeltaDp = cumulativeDeltaPx / density
        val crossed = SliverDragMath.crossedEdgeSwitchThreshold(
            currentSide = currentDockSide,
            cumulativeDeltaDp = cumulativeDeltaDp,
            screenWidthDp = screenWidthDp,
        )
        if (!crossed) return

        edgeSwitchAppliedThisGesture = true
        currentDockSide = SliverDragMath.oppositeSide(currentDockSide)

        val view = sliverView ?: return
        val params = view.layoutParams as? WindowManager.LayoutParams ?: return
        params.gravity = horizontalGravity(currentDockSide) or Gravity.TOP
        params.x = 0
        runCatching { windowManager.updateViewLayout(view, params) }
            .onFailure { Log.w(TAG, "updateViewLayout failed during edge-switch drag", it) }
    }

    /**
     * Either drag gesture ended (finger lifted): persist the final state via
     * [SettingsRepository.updateSettings], keyed to the orientation live *right now* (see
     * [isLandscape]'s doc comment on why this is read fresh rather than cached).
     */
    private fun onDragEnd() {
        edgeSwitchAppliedThisGesture = false
        val landscape = isLandscape()
        val offset = currentVerticalOffset
        val dockSide = currentDockSide
        serviceScope?.launch {
            settingsRepository.updateSettings { current ->
                val withOffset = if (landscape) {
                    current.copy(sliverOffsetLandscape = offset)
                } else {
                    current.copy(sliverOffsetPortrait = offset)
                }
                withOffset.copy(dockSide = dockSide)
            }
        }
    }

    // ---- Task 9: shelf/drawer open/close ----
    //
    // Mechanism: a *second*, independent WindowManager window (own ComposeView + own
    // OverlayLifecycleOwner, per OverlayLifecycleOwner's doc comment explicitly anticipating this
    // reuse), sized to exactly SHELF_PANEL_WIDTH_DP x (full screen height) — never fullscreen. It
    // is added lazily the first time the drawer starts opening and removed once fully closed
    // again, rather than kept always-present-but-invisible, so there is zero extra touch-routing
    // surface (and zero ACTION_OUTSIDE watching cost) while the drawer has never been opened.
    //
    // ## Live drag-tracking: move the (fixed-size) window horizontally, not resize it
    //
    // Same "move a small window" philosophy as task 8's sliver drag (see addSliverWindow's doc
    // comment) rather than resizing the window's `width` live: `updateViewLayout` on a size change
    // is a full relayout, while moving `x` is cheap and matches the pattern already established.
    // The panel window's `width`/`height` are fixed at SHELF_PANEL_WIDTH_DP x screen-height from
    // the moment it's added; the *live reveal* during a drag is achieved by shifting the window's
    // `x` so only part of it is on-screen (the rest sits off the relevant screen edge), using
    // Android's LayoutParams.x convention for END/START gravity: for a RIGHT-docked (Gravity.END)
    // window, x=0 means the window's right edge is flush with the screen's right edge (fully
    // on-screen); a *negative* x pushes it further right, off-screen (Android subtracts x from the
    // right-aligned position for END gravity). Symmetrically for a LEFT-docked (Gravity.START)
    // window, x=0 is flush-left/on-screen and negative x pushes it further left, off-screen. So in
    // both dock orientations, `x = -(panelWidthPx * (1 - revealFraction))` drives the same "0 =
    // fully closed/hidden, panelWidthPx = fully open/flush" reveal, using shelfDragDistancePx (in
    // the [0, shelfPanelWidthPx] range) as the source of truth for how far revealed the panel is.
    //
    // ## "Tap outside the drawer closes it, but the tap still reaches the game" (the hard part)
    //
    // Standard Android technique for a non-fullscreen overlay window that wants to know about
    // touches outside its own bounds *without* stealing them from the window underneath:
    // `WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH`. Per the platform docs on that flag:
    // "if this window is watching for outside touches, it will receive them for all pointer down
    // events... The event will be a MotionEvent.ACTION_OUTSIDE ... Windows that are full-screen
    // will never receive touch events outside of their window". The window here is deliberately
    // *not* full-screen (SHELF_PANEL_WIDTH_DP wide, not screen-width), which is exactly the
    // precondition that flag's docs call out for outside-touch delivery to work at all. Crucially,
    // ACTION_OUTSIDE is a *notification*, not a consumed touch — it does not call
    // `MotionEvent.setAction`/consume anything on the underlying window's behalf, so the same
    // physical tap still proceeds to whatever window is beneath the shelf window in z-order (the
    // game, since the shelf window sits above it but does not cover that screen region at all).
    // This is different from (and does NOT need) `FLAG_NOT_TOUCHABLE`: that flag would make the
    // window transparent to touches *inside its own bounds too*, which would break drag-to-close
    // and (in task 10) real button taps on the panel itself — FLAG_WATCH_OUTSIDE_TOUCH alone, on a
    // panel-sized (non-fullscreen) window, gives "normal touch handling inside my bounds" AND
    // "notified, non-consuming touches outside my bounds" simultaneously, which is exactly what
    // this requirement needs. See buildShelfLayoutParams() for the actual flag construction, and
    // ShelfWindowRoot.dispatchTouchEvent() below for where ACTION_OUTSIDE is caught (Android
    // delivers ACTION_OUTSIDE through the normal touch-event path, not a separate callback — a
    // window root view must override touch dispatch to observe it, hence that small FrameLayout
    // wrapper — see its own doc comment for why a FrameLayout wrapper rather than a ComposeView
    // subclass).

    /**
     * Plain tap on the collapsed sliver: toggle the drawer. Opens with a full snap-open animation
     * (not drag-tracked, since there was no drag) if currently closed; closes with a snap-close
     * animation if currently open or mid-reveal.
     */
    private fun onSliverTap() {
        if (isShelfOpen) {
            animateShelfClosed()
        } else {
            if (!isShelfWindowPresent) addShelfWindow()
            animateShelfOpen()
        }
    }

    /**
     * Live-tracking callback from the sliver's hit-zone horizontal-drag-out gesture
     * ([SliverCollapsed]'s `onOpenDrawerDrag`). Ensures the shelf window exists, then updates its
     * live position to follow the finger.
     */
    private fun onOpenDrawerDrag(cumulativeDeltaPx: Float) {
        if (!isShelfWindowPresent) addShelfWindow()
        isShelfDragging = true
        shelfSnapAnimation?.cancel()
        val clamped = ShelfDragMath.clampDragDistance(cumulativeDeltaPx, shelfPanelWidthPx)
        shelfDragDistancePx = clamped
        updateShelfWindowPosition(clamped)
    }

    /**
     * Finger lifted after a drag-out from the sliver: decide open vs. closed via
     * [ShelfDragMath.shouldSnapOpen] and animate to the resolved end state over ~300 ms.
     */
    private fun onOpenDrawerDragEnd(velocityPxPerSec: Float) {
        isShelfDragging = false
        val shouldOpen = ShelfDragMath.shouldSnapOpen(
            dragDistancePx = shelfDragDistancePx,
            velocityPxPerSec = velocityPxPerSec,
            panelWidthPx = shelfPanelWidthPx,
        )
        if (shouldOpen) animateShelfOpen() else animateShelfClosed()
    }

    /**
     * Live-tracking callback from the open panel's own push-back-to-close drag
     * ([ShelfPanel]'s `onPushBackDrag`), reported as cumulative px moved *toward* the docked edge
     * (closing direction). Translated into the same "distance revealed" coordinate space used by
     * [shelfDragDistancePx] (panelWidthPx = fully open, 0 = fully closed).
     */
    private fun onShelfPushBackDrag(cumulativeCloseDeltaPx: Float) {
        isShelfDragging = true
        shelfSnapAnimation?.cancel()
        val revealed = (shelfPanelWidthPx - cumulativeCloseDeltaPx.coerceAtLeast(0f))
            .coerceIn(0f, shelfPanelWidthPx)
        shelfDragDistancePx = revealed
        updateShelfWindowPosition(revealed)
    }

    /**
     * Finger lifted after a push-back-toward-the-edge drag on the open panel: decide whether it
     * crossed the close threshold via [ShelfDragMath.shouldSnapClosed] (measured as distance
     * pushed back from fully open) and animate to the resolved end state.
     */
    private fun onShelfPushBackDragEnd() {
        isShelfDragging = false
        val pushedBackPx = (shelfPanelWidthPx - shelfDragDistancePx).coerceIn(0f, shelfPanelWidthPx)
        val shouldClose = ShelfDragMath.shouldSnapClosed(
            pushBackDistancePx = pushedBackPx,
            velocityPxPerSec = 0f, // Panel-body detector doesn't track velocity; distance-only here.
            panelWidthPx = shelfPanelWidthPx,
        )
        if (shouldClose) animateShelfClosed() else animateShelfOpen()
    }

    /**
     * `ACTION_OUTSIDE` observed on the shelf window (a tap landed outside the panel's own bounds,
     * anywhere on the game underneath) — per this section's doc comment, this is a *notification*
     * that does not consume the touch, so the same physical tap also reaches the game window
     * beneath. Sliver's own responsibility here is exactly "close the drawer", nothing else.
     */
    private fun onShelfOutsideTouch() {
        if (isShelfOpen || isShelfDragging) animateShelfClosed()
    }

    /**
     * User switched the shelf's Stats/Mapping tab (task 10): persist the new selection via
     * [SettingsRepository.updateSettings] so re-opening the drawer — even after a full app
     * restart, since this is DataStore-backed, not in-memory — remembers it. Mirrors
     * [onDragEnd]'s "fire the suspend update on the service's scope" pattern; [currentLastTab] is
     * also updated in-memory immediately so a same-session close/reopen (which re-reads settings
     * at the next [addShelfWindow] call) is consistent even if the DataStore write is still
     * in-flight.
     */
    private fun onShelfTabSelected(tab: ShelfTab) {
        currentLastTab = tab
        serviceScope?.launch {
            settingsRepository.updateSettings { it.copy(lastTab = tab) }
        }
    }

    /**
     * User flipped the Stats tab's "Temp alert" switch (task 14): persist via
     * [SettingsRepository.updateSettings], same transform-API pattern as [onShelfTabSelected]/
     * [onDragEnd]. No local in-memory mirror field is needed here (unlike [currentLastTab]) because
     * both `addSliverWindow` and `addShelfWindow` read this setting *live* via `collectAsState`
     * (see this class's "Task 14: temp alert" doc section) rather than once at window-add time, so
     * the DataStore write alone is sufficient to update every observer.
     */
    private fun onTempAlertEnabledChanged(enabled: Boolean) {
        serviceScope?.launch {
            settingsRepository.updateSettings { it.copy(tempAlertEnabled = enabled) }
        }
    }

    /** User tapped the Stats tab's threshold stepper (task 14): persist the new value. See [onTempAlertEnabledChanged]'s doc comment for why no local mirror field is needed. */
    private fun onTempAlertThresholdChanged(thresholdCelsius: Float) {
        serviceScope?.launch {
            settingsRepository.updateSettings { it.copy(tempAlertThresholdCelsius = thresholdCelsius) }
        }
    }

    /**
     * User tapped the Stats tab's "Clear cache" row (task 15, AC6): close the drawer, then
     * deep-link to `ACTION_APPLICATION_DETAILS_SETTINGS` for whatever package is foreground *right
     * now* ([foregroundPackage] — see this class's "Task 15: cache assist" doc section for why this
     * is read at tap time rather than reusing the value cached at shelf-open time, though in
     * practice they're the same value: the shelf can only be open while a watched app is
     * foreground, per [SliverAccessibilityService]/[AppState]'s invariant).
     *
     * The drawer is closed unconditionally first — a harmless, always-correct UI action regardless
     * of whether the deep-link itself can proceed. [foregroundPackage] being `null` here should be
     * unreachable in practice (the shelf only exists while a watched app is foreground), but is
     * defended against explicitly rather than assumed impossible: it's logged and the method
     * returns without crashing or attempting to launch a package-less intent.
     *
     * `startActivity` (not `startActivityForResult`/nothing Activity-specific — this is a `Service`)
     * requires `Intent.FLAG_ACTIVITY_NEW_TASK`, already set by [CacheAssist.appInfoIntent]; without
     * it Android throws `AndroidRuntimeException` when starting an activity from a non-Activity
     * context. The launch itself is wrapped in [runCatching] since no system Settings activity is
     * guaranteed to exist/resolve on every OEM build.
     */
    private fun onClearCacheClicked() {
        val pkg = foregroundPackage
        animateShelfClosed()
        if (pkg == null) {
            Log.w(TAG, "Clear cache tapped with no foreground package known — closing drawer only")
            return
        }
        runCatching { startActivity(CacheAssist.appInfoIntent(pkg)) }
            .onFailure { Log.e(TAG, "Failed to launch App Info settings for $pkg", it) }
    }

    /**
     * User flipped the Mapping tab's on/off toggle (task P2): persist via
     * [SettingsRepository.updateSettings], same transform-API pattern as
     * [onTempAlertEnabledChanged]. No local mirror field is needed for the same reason as that
     * method: `addShelfWindow` reads `Settings.mappingEnabled` live via `collectAsState`.
     */
    private fun onMappingEnabledChanged(enabled: Boolean) {
        serviceScope?.launch {
            settingsRepository.updateSettings { it.copy(mappingEnabled = enabled) }
        }
    }

    /**
     * User flipped the Stats tab's Display-section "Info style" toggle (task 21): persist via
     * [SettingsRepository.updateSettings], same transform-API pattern as
     * [onTempAlertEnabledChanged]/[onMappingEnabledChanged]. No local mirror field is needed, same
     * reason as those two: `addSliverWindow` now reads `Settings.sliverStyle` live via
     * `collectAsState` (see this class's "Task 21 note" doc comment) rather than once at attach
     * time, so this write alone is enough to update the already-open sliver immediately.
     */
    private fun onSliverStyleChanged(style: SliverStyle) {
        serviceScope?.launch {
            settingsRepository.updateSettings { it.copy(sliverStyle = style) }
        }
    }

    /**
     * User tapped the Stats tab's Display-section "Idle opacity" stepper (task 21): persist the new
     * (already-clamped by [IdleOpacityMath.nextOpacity]) value. See [onSliverStyleChanged]'s doc
     * comment for why no local mirror field is needed — `addSliverWindow` reads
     * `Settings.opacityWhenIdle` live the same way.
     */
    private fun onOpacityWhenIdleChanged(opacity: Float) {
        serviceScope?.launch {
            settingsRepository.updateSettings { it.copy(opacityWhenIdle = opacity) }
        }
    }

    /**
     * User flipped the Stats tab's Display-section "Full-height shelf" toggle (task 21): persist
     * via [SettingsRepository.updateSettings]. Unlike [onSliverStyleChanged]/
     * [onOpacityWhenIdleChanged], `Settings.shelfSizingMode` is still read once per
     * [addShelfWindow] call (see `currentShelfSizingMode`'s doc comment and this class's "Task 21
     * note") — it drives the shelf window's actual height at `LayoutParams` construction time, so a
     * change made while the drawer is already open is picked up the next time it's opened (window
     * torn down and re-added on every close, per this section's own "added lazily... removed once
     * fully closed" doc comment), not applied to the currently-visible window live.
     */
    private fun onShelfSizingModeChanged(mode: ShelfSizingMode) {
        serviceScope?.launch {
            settingsRepository.updateSettings { it.copy(shelfSizingMode = mode) }
        }
    }

    /**
     * User tapped the Mapping tab's "Key adapter" button (task P3): run the spec's exact end-to-end
     * placement-editor flow — **drawer closes** ([animateShelfClosed], reusing task 9's own
     * drawer-close animation), then the **movable floating mapping toolbar + existing circles** open
     * in edit mode ([openPlacementEditor]). Done reverses it ([onEditorDone]: save, tear down the
     * toolbar/circles, reopen the drawer). No-op if an editor is somehow already open.
     */
    private fun onKeyAdapterClicked() {
        if (isEditorPresent) return
        Log.i(TAG, "Key adapter tapped — opening placement editor")
        animateShelfClosed()
        openPlacementEditor()
    }

    /**
     * Builds and adds the placement-editor window (task P3): a single fullscreen [ComposeView]
     * (wrapped in an [EditorWindowRoot] for controller key capture — see that class + this class's
     * "Task P3" field section) hosting [PlacementEditor], seeded with the active profile's existing
     * targets so re-entry shows existing circles. Reads the active profile + orientation + screen
     * metrics once at open time (same read-once pattern as [addSliverWindow]/[addShelfWindow]).
     */
    private fun openPlacementEditor() {
        if (isEditorPresent) return

        val profilesState = runCatching {
            kotlinx.coroutines.runBlocking { settingsRepository.currentProfilesState() }
        }.getOrNull() ?: ProfilesState()
        val activeProfile = profilesState.profiles.firstOrNull { it.id == profilesState.activeProfileId }
            ?: profilesState.profiles.firstOrNull()
        editorProfileId = activeProfile?.id

        val displayMetrics = resources.displayMetrics
        val controller = PlacementEditorController(
            initialProfile = activeProfile,
            screenWidthPx = displayMetrics.widthPixels.toFloat(),
            screenHeightPx = displayMetrics.heightPixels.toFloat(),
            densityPx = displayMetrics.density,
            isLandscape = isLandscape(),
        )
        editorController = controller

        val reduceMotion = reducedMotionActive(this)
        val owner = OverlayLifecycleOwner()
        val composeView = ComposeView(this).apply {
            setContent {
                SliverTheme {
                    PlacementEditor(
                        controller = controller,
                        reduceMotion = reduceMotion,
                        onDone = { onEditorDone() },
                    )
                }
            }
        }
        val root = EditorWindowRoot(this, controller).apply {
            addView(
                composeView,
                android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            isFocusable = true
            isFocusableInTouchMode = true
        }
        owner.attachTo(root)

        runCatching { windowManager.addView(root, buildEditorLayoutParams()) }
            .onFailure { Log.e(TAG, "Failed to add placement-editor window", it) }
            .onSuccess {
                editorWindowRoot = root
                editorLifecycleOwner = owner
                root.requestFocus()
                // Suspend P4's always-on gameplay key filter while the editor's own focusable-window
                // key capture is live, so the two don't fight for the same KeyEvent (see AppState).
                AppState.setPlacementEditorOpen(true)
                Log.i(TAG, "Placement editor opened (profile=${activeProfile?.name})")
            }
    }

    /**
     * Fullscreen, **focusable** overlay window for the editor. Deliberately omits FLAG_NOT_FOCUSABLE
     * (which every other Sliver window sets) so [EditorWindowRoot.dispatchKeyEvent] can read raw
     * controller KeyEvents during the add-button prompt — acceptable here (unlike P4's gameplay
     * filter) because the game is dimmed and not expected to take input while a mapping is being
     * placed. FLAG_LAYOUT_IN_SCREEN matches the sliver/shelf windows.
     */
    private fun buildEditorLayoutParams(): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

    /**
     * Toolbar's Done tapped (task P3): persist the edited target set onto the active profile
     * (wholesale-replace its targets with [PlacementEditorController.buildTargets] — every other
     * profile is left untouched, so AC12's "switching never erases bindings" still holds; the
     * per-orientation slots are written correctly per the current orientation, leaving the other
     * orientation's slot as the editor preserved it), tear down the editor window, and reopen the
     * drawer (spec: "Done saves, the toolbar disappears, all targets go invisible, and the drawer
     * reopens" — targets go invisible for free since the editor window is the only thing that ever
     * draws them).
     */
    private fun onEditorDone() {
        val controller = editorController
        val profileId = editorProfileId
        if (controller != null && profileId != null) {
            val targets = controller.buildTargets()
            serviceScope?.launch {
                settingsRepository.updateProfilesState { current ->
                    current.copy(
                        profiles = current.profiles.map { profile ->
                            if (profile.id == profileId) profile.copy(targets = targets) else profile
                        },
                    )
                }
            }
        }
        removePlacementEditor()
        if (!isShelfWindowPresent) addShelfWindow()
        animateShelfOpen()
    }

    /** Removes the placement-editor window from the WindowManager and clears its session state. */
    private fun removePlacementEditor() {
        // Editor closing: resume P4's gameplay key filter. Idempotent, so it's safe to call this on
        // any teardown path (onEditorDone, onDestroy) even if no editor was open.
        AppState.setPlacementEditorOpen(false)
        editorWindowRoot?.let { view ->
            runCatching { windowManager.removeViewImmediate(view) }
                .onFailure { Log.w(TAG, "Failed to remove placement-editor window", it) }
        }
        editorWindowRoot = null
        editorLifecycleOwner?.destroy()
        editorLifecycleOwner = null
        editorController = null
        editorProfileId = null
    }

    // ---- Task P5: tap confirmation flash ----

    /**
     * Renders one spectral-violet tap confirmation flash (task P5 / AC10) at [event]'s screen point,
     * in its own tiny, `FLAG_NOT_TOUCHABLE` overlay window (see the "Task P5" field section), then
     * removes it after the flash completes. The window is sized to the tapped circle plus a glow
     * pad (+ scale-pop headroom) and positioned so its center sits exactly on the tapped point.
     *
     * Reduced-motion (AC9): [reducedMotionActive] gates whether [TapConfirmationFlash] animates; the
     * removal delay matches ([TAP_FLASH_REDUCED_MILLIS] vs [TAP_FLASH_MILLIS] + a small buffer so the
     * fade-out finishes before teardown). Runs on [serviceScope] (main dispatcher) — the required
     * thread for `WindowManager.addView`/`removeViewImmediate`.
     */
    private fun showTapFlash(event: TapFlashEvent) {
        val reduceMotion = reducedMotionActive(this)
        val glowPaddingPx = TAP_FLASH_GLOW_PADDING_DP * density
        // Half-extent = tapped radius + scale-pop headroom (~1.1x) + glow padding, so neither the
        // soft glow nor the pop is clipped by the window bounds.
        val halfSizePx = (event.radiusPx * 1.1f + glowPaddingPx).coerceAtLeast(1f)
        val sizePx = (halfSizePx * 2f).toInt()

        val owner = OverlayLifecycleOwner()
        val view = ComposeView(this).apply {
            setContent {
                SliverTheme {
                    TapConfirmationFlash(radiusPx = event.radiusPx, reduceMotion = reduceMotion)
                }
            }
        }
        owner.attachTo(view)

        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // NOT_FOCUSABLE + NOT_TOUCHABLE: the flash is purely decorative and must never take focus
            // or absorb a touch over the game (AC10). LAYOUT_IN_SCREEN so x/y are full-screen
            // absolute, matching the coordinate space the tap was denormalized against.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (event.xPx - halfSizePx).toInt()
            y = (event.yPx - halfSizePx).toInt()
        }

        val added = runCatching { windowManager.addView(view, params) }
            .onFailure { Log.w(TAG, "Failed to add tap-flash window", it) }
            .isSuccess
        if (!added) {
            owner.destroy()
            return
        }
        activeFlashViews.add(view)

        val holdMillis = if (reduceMotion) TAP_FLASH_REDUCED_MILLIS.toLong() else TAP_FLASH_MILLIS + 60L
        serviceScope?.launch {
            delay(holdMillis)
            removeFlashView(view, owner)
        } ?: removeFlashView(view, owner)
    }

    /** Removes a single flash window + destroys its lifecycle owner. Idempotent per view. */
    private fun removeFlashView(view: android.view.View, owner: OverlayLifecycleOwner) {
        if (!activeFlashViews.remove(view)) return
        runCatching { windowManager.removeViewImmediate(view) }
            .onFailure { Log.w(TAG, "Failed to remove tap-flash window", it) }
        owner.destroy()
    }

    /** Tears down any still-animating flash windows on service destroy (belt-and-braces). */
    private fun removeAllFlashWindows() {
        activeFlashViews.toList().forEach { view ->
            runCatching { windowManager.removeViewImmediate(view) }
                .onFailure { Log.w(TAG, "Failed to remove tap-flash window on destroy", it) }
        }
        activeFlashViews.clear()
    }

    /**
     * User picked a different profile from the Mapping tab's switch dialog (task P2, AC11):
     * persist via [SettingsRepository.setActiveProfile]. No local mirror field is needed —
     * `addShelfWindow` reads `ProfilesState` live via `collectAsState` (see this class's "Task P2:
     * Mapping tab" doc section), so the newly active profile's targets appear the moment this
     * write lands, with the previous profile's targets left untouched in [ProfilesState.profiles]
     * (AC12 — switching never erases anything, it's a plain list plus an id reference).
     */
    private fun onSwitchProfileRequested(profileId: String) {
        serviceScope?.launch {
            settingsRepository.setActiveProfile(profileId)
        }
    }

    /**
     * User confirmed "+ New profile" (task P2) with an already-validated, trimmed name (validated
     * live in [ShelfMappingTab] via `ProfileNaming.isValidNewName`, so no re-validation happens
     * here — see this class's "Task P2: Mapping tab" doc section). The freshly created profile is
     * immediately made active ([SettingsRepository.setActiveProfile]): a "+ New profile" tap is a
     * request to *work in* that new profile next (there is nothing else to place targets into
     * yet), so switching to it immediately is the more useful default over leaving the previous
     * profile active and requiring a second manual switch.
     */
    private fun onCreateProfileRequested(name: String) {
        serviceScope?.launch {
            val newProfileId = settingsRepository.addProfile(name)
            settingsRepository.setActiveProfile(newProfileId)
        }
    }

    /**
     * User confirmed a rename of the active profile (task P2) with an already-validated, trimmed
     * new name. The target profile id is re-read fresh via
     * [SettingsRepository.currentProfilesState] at write time (not a cached field) — renaming is a
     * rare, tap-driven action, not a per-frame read, so a fresh suspend read here is simpler than
     * threading an extra always-live "current active profile id" field through this service purely
     * for this one call site.
     */
    private fun onRenameActiveProfileRequested(newName: String) {
        serviceScope?.launch {
            val activeProfileId = settingsRepository.currentProfilesState().activeProfileId
            settingsRepository.renameProfile(activeProfileId, newName)
        }
    }

    /**
     * Resolves [pkg] to a human-readable app label for the shelf header via
     * `PackageManager.getApplicationInfo(pkg, 0).loadLabel(pm)` (task 10), with a graceful
     * fallback chain: null package (state hasn't settled yet) or a `NameNotFoundException`/any
     * other resolution failure both fall back to the raw package name if available, or the
     * generic "Emulator" placeholder if not even that is available.
     */
    private fun resolveEmulatorLabel(pkg: String?): String {
        if (pkg == null) return "Emulator"
        val pm = packageManager
        return runCatching {
            pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString()
        }.getOrElse { pkg }
    }

    /**
     * Snap-open animation: ~300 ms decelerate ([FastOutSlowInEasing], Compose's standard
     * decelerate-style curve). Task 18 (AC9): when system reduced-motion is on, the ~300 ms slide is
     * disabled — the panel jumps straight to fully open (verify line: "reduced-motion disables
     * slide/pulse animation").
     */
    private fun animateShelfOpen() {
        shelfSnapAnimation?.cancel()
        val scope = serviceScope ?: return
        if (reducedMotionActive(this)) {
            shelfDragDistancePx = shelfPanelWidthPx
            updateShelfWindowPosition(shelfPanelWidthPx)
            isShelfOpen = true
            return
        }
        shelfSnapAnimation = scope.launch {
            val anim = Animatable(shelfDragDistancePx)
            anim.animateTo(
                targetValue = shelfPanelWidthPx,
                animationSpec = tween(durationMillis = SHELF_SNAP_MILLIS, easing = FastOutSlowInEasing),
            ) {
                shelfDragDistancePx = value
                updateShelfWindowPosition(value)
            }
            isShelfOpen = true
        }
    }

    /**
     * Snap-closed animation: ~300 ms decelerate; removes the shelf window once fully tucked away.
     * Task 18 (AC9): when system reduced-motion is on, the slide is disabled — the panel jumps
     * straight to fully closed and the window is removed immediately.
     */
    private fun animateShelfClosed() {
        shelfSnapAnimation?.cancel()
        val scope = serviceScope ?: return
        if (reducedMotionActive(this)) {
            shelfDragDistancePx = 0f
            updateShelfWindowPosition(0f)
            isShelfOpen = false
            removeShelfWindow()
            return
        }
        shelfSnapAnimation = scope.launch {
            val anim = Animatable(shelfDragDistancePx)
            anim.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = SHELF_SNAP_MILLIS, easing = FastOutSlowInEasing),
            ) {
                shelfDragDistancePx = value
                updateShelfWindowPosition(value)
            }
            isShelfOpen = false
            removeShelfWindow()
        }
    }

    /**
     * Builds the shelf [ComposeView] (wrapped in a [ShelfWindowRoot] for `ACTION_OUTSIDE`
     * observation — see that class's doc comment) + [OverlayLifecycleOwner], and adds the wrapper
     * to the [WindowManager], positioned fully closed (off-screen at the docked edge) so the
     * caller can then animate/drag it into view. No-op if already present.
     *
     * Task 10: also reads `Settings.shelfSizingMode`/`Settings.lastTab` (synchronously, same
     * read-once-with-sane-defaults pattern as [addSliverWindow]) so [buildShelfLayoutParams] can
     * branch on sizing mode and [ShelfPanel] opens on the last-active tab, and resolves the
     * current foreground app's human-readable label for the header.
     */
    private fun addShelfWindow() {
        if (isShelfWindowPresent) return

        val dockSide = currentDockSide
        shelfPanelWidthPx = SHELF_PANEL_WIDTH_DP * density
        shelfDragDistancePx = 0f

        val settings = runCatching {
            kotlinx.coroutines.runBlocking { settingsRepository.currentSettings() }
        }.getOrNull()
        currentShelfSizingMode = settings?.shelfSizingMode ?: ShelfSizingMode.FULL_HEIGHT
        currentLastTab = settings?.lastTab ?: ShelfTab.STATS

        val emulatorLabel = resolveEmulatorLabel(foregroundPackage)
        val initialSettingsForShelf = settings ?: Settings()

        // Task P6: read the current orientation once, here, the same read-once-per-shelf-open way
        // as dockSide/emulatorLabel/currentShelfSizingMode/currentLastTab above (and exactly
        // [isLandscape]'s own doc comment, which already explains why: there is no Activity in this
        // ComposeView's hierarchy, so `LocalConfiguration.current` cannot live-recompose it on a
        // physical rotation — the same reason [offsetForCurrentOrientation] reads fresh only at
        // drag-end rather than holding a live Compose value). Threaded down through [ShelfPanel] to
        // [ShelfMappingTab] so its targets list can mark a target "suspended" (no placement for this
        // orientation) via `TapDispatchResolver.placementForOrientation`. This also matches this
        // service's actual window lifecycle: grepping this file confirms there is no
        // `onConfigurationChanged`/`ComponentCallbacks2`/display-listener anywhere, so a live
        // rotation while the shelf is already open does not currently re-layout anything else about
        // this window either — a read-once value here is no less "live" than the rest of the open
        // shelf window already is. See the P6 task note for the full reasoning.
        val isLandscapeForShelf = isLandscape()

        // Task P2: read-once fallback for the live `profilesState.collectAsState` call below,
        // same "sane default while the first live read settles" pattern as `initialSettingsForShelf`
        // above — see this class's "Task P2: Mapping tab" doc section for why this is collected
        // live rather than read-once like `settings`/`currentShelfSizingMode` above.
        val initialProfilesStateForShelf = runCatching {
            kotlinx.coroutines.runBlocking { settingsRepository.currentProfilesState() }
        }.getOrNull() ?: ProfilesState()

        // Task 15: resolve the Clear-cache subtitle once per shelf-open — see this class's "Task
        // 15: cache assist" doc section. null (Usage Access not granted, no foreground package
        // known, or the query itself failed) falls back to ShelfStatsTab's own default subtitle;
        // the button's core deep-link function is never gated on any of this.
        val cacheSizeText: String? = if (isUsageAccessGranted(this)) {
            foregroundPackage?.let { pkg -> CacheAssist.formatCacheSize(CacheAssist.queryCacheBytes(this, pkg)) }
        } else {
            null
        }

        val owner = OverlayLifecycleOwner()
        val composeView = ComposeView(this).apply {
            setContent {
                SliverTheme {
                    // Task 13: collect both live telemetry StateFlows here, at the top of the
                    // shelf's Compose tree — the same `collectAsState`-at-the-call-site pattern
                    // already used elsewhere in this codebase (e.g. MainActivity's
                    // `watchedApps.collectAsState`) — and combine them into one ShelfTelemetry
                    // snapshot so ShelfPanel/ShelfTelemetryRail/ShelfStatsTab stay plain
                    // "data in, UI out" composables with no Flow-collection of their own.
                    val snapshot by telemetrySampler.snapshots.collectAsState()
                    val fps by fpsEstimator.fpsEstimate.collectAsState()
                    // Task 14: live settings (not the once-read `settings` above), same reasoning
                    // as addSliverWindow's matching collectAsState — see this class's "Task 14:
                    // temp alert" doc section.
                    val liveSettings by settingsRepository.settings.collectAsState(initial = initialSettingsForShelf)
                    // Task P2: live-collected (not read-once) so switching/creating/renaming a
                    // profile updates this tab immediately while the drawer stays open — see this
                    // class's "Task P2: Mapping tab" doc section.
                    val liveProfilesState by settingsRepository.profilesState.collectAsState(
                        initial = initialProfilesStateForShelf,
                    )
                    ShelfPanel(
                        dockSide = dockSide,
                        emulatorLabel = emulatorLabel,
                        initialTab = currentLastTab,
                        onTabSelected = { tab -> onShelfTabSelected(tab) },
                        revealFraction = 1f, // Window position (not content alpha) drives the reveal.
                        onPushBackDrag = { d -> onShelfPushBackDrag(d) },
                        onPushBackDragEnd = { onShelfPushBackDragEnd() },
                        telemetry = shelfTelemetryFrom(snapshot, fps),
                        tempAlertEnabled = liveSettings.tempAlertEnabled,
                        tempAlertThresholdCelsius = liveSettings.tempAlertThresholdCelsius,
                        onTempAlertEnabledChange = { enabled -> onTempAlertEnabledChanged(enabled) },
                        onTempAlertThresholdChange = { threshold -> onTempAlertThresholdChanged(threshold) },
                        cacheSizeText = cacheSizeText,
                        onClearCacheClick = { onClearCacheClicked() },
                        // Task 16 (AC7): read once at shelf-open time, same pattern as
                        // currentShelfSizingMode/currentLastTab above — manualMode itself is only
                        // ever flipped by a fresh onStartCommand call, which (per that field's doc
                        // comment) always happens before the user could possibly open the drawer,
                        // so a read-once-per-open is equivalent to live here without needing a
                        // StateFlow collector for a value that cannot change mid-session in
                        // practice.
                        manualMode = manualMode,
                        isLandscape = isLandscapeForShelf,
                        profilesState = liveProfilesState,
                        mappingEnabled = liveSettings.mappingEnabled,
                        onMappingEnabledChange = { enabled -> onMappingEnabledChanged(enabled) },
                        onKeyAdapterClick = { onKeyAdapterClicked() },
                        onSwitchProfile = { profileId -> onSwitchProfileRequested(profileId) },
                        onCreateProfile = { name -> onCreateProfileRequested(name) },
                        // Task 21: live-collected the same way tempAlertEnabled/mappingEnabled are
                        // above (see this class's "Task 21 note" doc comment) so the Display
                        // section's rows never disagree with a change written from the sliver's own
                        // live-collected read in addSliverWindow.
                        sliverStyle = liveSettings.sliverStyle,
                        onSliverStyleChange = { style -> onSliverStyleChanged(style) },
                        opacityWhenIdle = liveSettings.opacityWhenIdle,
                        onOpacityWhenIdleChange = { opacity -> onOpacityWhenIdleChanged(opacity) },
                        shelfSizingMode = liveSettings.shelfSizingMode,
                        onShelfSizingModeChange = { mode -> onShelfSizingModeChanged(mode) },
                        onRenameActiveProfile = { name -> onRenameActiveProfileRequested(name) },
                    )
                }
            }
        }

        val root = ShelfWindowRoot(this, onOutsideTouch = { onShelfOutsideTouch() }).apply {
            addView(
                composeView,
                android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
        }
        // Owner must attach to `root` — the view actually added to the WindowManager below — not
        // `composeView`; Compose's window recomposer looks up the ViewTree owners starting from the
        // window root, and a wrapped ComposeView's own tag isn't visible from there (see
        // OverlayLifecycleOwner.attachTo's doc comment).
        owner.attachTo(root)

        val params = buildShelfLayoutParams(dockSide, revealPx = 0f)
        runCatching { windowManager.addView(root, params) }
            .onFailure { Log.e(TAG, "Failed to add shelf window", it) }
            .onSuccess {
                shelfWindowRoot = root
                shelfLifecycleOwner = owner
                Log.i(TAG, "Shelf window added (dock=$dockSide)")
            }
    }

    /** Removes the shelf window from the WindowManager and destroys its lifecycle owner. */
    private fun removeShelfWindow() {
        shelfWindowRoot?.let { view ->
            runCatching { windowManager.removeViewImmediate(view) }
                .onFailure { Log.w(TAG, "Failed to remove shelf window", it) }
        }
        shelfWindowRoot = null
        shelfLifecycleOwner?.destroy()
        shelfLifecycleOwner = null
    }

    /** Live-updates the shelf window's x position given a reveal distance in px (see section doc comment). */
    private fun updateShelfWindowPosition(revealPx: Float) {
        val view = shelfWindowRoot ?: return
        val params = view.layoutParams as? WindowManager.LayoutParams ?: return
        params.x = -(shelfPanelWidthPx - revealPx).toInt()
        runCatching { windowManager.updateViewLayout(view, params) }
            .onFailure { Log.w(TAG, "updateViewLayout failed during shelf drag/animation", it) }
    }

    /**
     * Builds the shelf window's [WindowManager.LayoutParams]: sized to exactly the panel's own
     * bounds (SHELF_PANEL_WIDTH_DP wide; height per [ShelfWindowLayout.windowHeightDp] — full
     * screen height for [ShelfSizingMode.FULL_HEIGHT], or a smaller estimated-content height for
     * [ShelfSizingMode.CONTENT_HEIGHT], task 10 — never fullscreen), with
     * `FLAG_WATCH_OUTSIDE_TOUCH` so ACTION_OUTSIDE is delivered for taps outside those bounds
     * without consuming them (see this section's top doc comment for the full reasoning).
     *
     * Task 10 content-height vertical placement: [ShelfWindowLayout.shouldCenterVertically]
     * decides whether `y` centers the (shorter-than-screen) window rather than pinning it to the
     * top, per this task's brief ("likely centered or anchored per the mockup") — the mockups
     * themselves only ever show the full-height drawer, so there is no literal mockup pixel value
     * to match for content-height mode; centered is the documented, reasoned choice here (see task
     * note for the "approximated, not verified against a mockup" callout).
     */
    private fun buildShelfLayoutParams(dockSide: DockSide, revealPx: Float): WindowManager.LayoutParams {
        val screenHeightPx = resources.displayMetrics.heightPixels.toFloat()
        val screenHeightDp = screenHeightPx / density
        val heightDp = ShelfWindowLayout.windowHeightDp(currentShelfSizingMode, screenHeightDp)
        val heightPx = (heightDp * density).toInt()
        val centered = ShelfWindowLayout.shouldCenterVertically(currentShelfSizingMode)
        return WindowManager.LayoutParams(
            shelfPanelWidthPx.toInt(),
            heightPx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // NOT_FOCUSABLE: never steal input focus from the game. WATCH_OUTSIDE_TOUCH: deliver
            // ACTION_OUTSIDE for taps beyond this (non-fullscreen) window's bounds, without
            // consuming them — the documented mechanism for "tap outside dismisses me, but the
            // game still receives that same tap" (see the section doc comment above). LAYOUT_IN_SCREEN
            // so positioning isn't inset by system decorations, matching the sliver window (task 7/8).
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = horizontalGravity(dockSide) or (if (centered) Gravity.CENTER_VERTICAL else Gravity.TOP)
            x = -(shelfPanelWidthPx - revealPx).toInt()
            y = 0
        }
    }

    // ---- Foreground notification ----

    private fun startAsForeground(pkg: String?) {
        ensureChannel()
        val notification = buildNotification(pkg)
        // API 34+ (target 36) requires the foreground-service type at startForeground time.
        startForeground(
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
    }

    private fun updateNotification(pkg: String?) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification(pkg))
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Sliver overlay",
                // MIN keeps it silent and collapsed — this is a required-by-Android housekeeping
                // notification, not something the user needs to act on.
                NotificationManager.IMPORTANCE_MIN,
            ).apply {
                description = "Shown while the Sliver overlay is active over a watched app."
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(pkg: String?): Notification {
        val text = if (pkg != null) "Sliver is active over $pkg" else "Sliver is active"
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Sliver")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .setShowWhen(false)
            .build()
    }

    // ---- Teardown ----

    override fun onTaskRemoved(rootIntent: Intent?) {
        // If the user swipes the app's task away, tear down defensively. Normally the accessibility
        // service's stopService is the trigger; this is belt-and-braces.
        Log.i(TAG, "onTaskRemoved — stopping overlay")
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        Log.i(TAG, "onDestroy — tearing down overlay")
        telemetrySampler.stop()
        fpsEstimator.stop()
        shelfSnapAnimation?.cancel()
        serviceScope?.cancel()
        serviceScope = null

        removeSliverWindow()
        removeShelfWindow()
        removePlacementEditor()
        removeAllFlashWindows()

        stopForeground(STOP_FOREGROUND_REMOVE)
        OverlayServiceState.onServiceDestroyed()
        super.onDestroy()
    }

    /**
     * Removes the sliver view from the WindowManager and destroys its lifecycle owner.
     *
     * Fade-out limitation: a proper fade-out animation would require the view to remain attached
     * for ~200 ms after the OS calls [onDestroy], but `onDestroy` must return promptly and the
     * window is torn down immediately, so a reliable animated fade-out isn't feasible here. The
     * removal is therefore immediate; fade-out is deferred/best-effort and documented as such. In
     * practice the whole window vanishing on watched-app-leave reads acceptably given the tiny,
     * near-invisible sliver. (A future task could pre-run a fade before stopService is called from
     * the accessibility service, but that's out of task-7 scope.)
     */
    private fun removeSliverWindow() {
        sliverView?.let { view ->
            runCatching { windowManager.removeViewImmediate(view) }
                .onFailure { Log.w(TAG, "Failed to remove sliver window", it) }
        }
        sliverView = null

        lifecycleOwner?.destroy()
        lifecycleOwner = null
    }

    companion object {
        private const val TAG = "OverlayService"
        private const val CHANNEL_ID = "sliver_overlay"
        private const val NOTIFICATION_ID = 1001

        /**
         * Duration of the shelf/drawer snap-open and snap-closed animations (task 9's "~300 ms
         * decelerate motion"). [androidx.compose.animation.core.FastOutSlowInEasing] is Compose's
         * standard decelerate-style easing curve (a "fast out, slow in" cubic-bezier — it's also
         * the curve Material components use for their own enter/exit transitions), used here
         * rather than a linear or custom curve so the motion reads as a deliberate settle, not a
         * mechanical slide.
         */
        private const val SHELF_SNAP_MILLIS = 300

        /**
         * Boolean [Intent] extra (task 16, AC7): present and `true` on a start `Intent` means
         * "show the sliver even though no watched app is foreground / accessibility may be
         * denied" (tile/notification-triggered), as opposed to a plain accessibility-triggered
         * start (task 6), which never sets this extra. See [manualMode]'s field doc comment for
         * the full read-timing contract.
         */
        const val EXTRA_MANUAL_MODE = "manual_mode"

        /**
         * Builds the shared start [Intent] used by both
         * [com.peteybytes.sliver.tile.SliverTileService] and [ManualShowNotifier]'s notification
         * action (task 16) — a single source of truth for "how do you manually force-show the
         * sliver", so the two entry points can never drift out of sync on the extra's key/value.
         */
        fun manualShowIntent(context: android.content.Context): Intent =
            Intent(context, OverlayService::class.java).putExtra(EXTRA_MANUAL_MODE, true)

        /** Plain stop [Intent] for this service, reused by [com.peteybytes.sliver.tile.SliverTileService]'s toggle-off path. */
        fun stopIntent(context: android.content.Context): Intent = Intent(context, OverlayService::class.java)
    }
}

/**
 * A [android.widget.FrameLayout] wrapper hosting the shelf's [ComposeView] as its single child, so
 * it can observe `MotionEvent.ACTION_OUTSIDE` and report it via [onOutsideTouch] — see
 * [OverlayService]'s "Task 9: shelf/drawer open/close" section doc comment for why
 * `FLAG_WATCH_OUTSIDE_TOUCH` + a non-fullscreen window is the correct mechanism for "tap outside
 * the panel closes it, but the same tap still reaches the game underneath", and why observing
 * `ACTION_OUTSIDE` requires overriding touch dispatch (Android delivers it through the normal
 * touch-event path to the window that requested it, not a separate callback/listener API).
 *
 * A wrapping [android.widget.FrameLayout] is used (rather than subclassing [ComposeView] directly)
 * because androidx.compose.ui.platform.ComposeView is `final` in the version of Compose UI this
 * project depends on and cannot be extended — confirmed by a real compile error hit while building
 * this task (`This type is final, so it cannot be extended`). The wrapper is added to the
 * WindowManager instead of the `ComposeView` directly; the `ComposeView` becomes its one child,
 * filling it via `MATCH_PARENT` layout params, so nothing about the panel's Compose content is
 * otherwise affected.
 *
 * [onOutsideTouch] is invoked and the event is then passed to `super.dispatchTouchEvent` as
 * normal (there is nothing further for this window to do with an ACTION_OUTSIDE event — it is by
 * definition not a touch inside this view's own bounds).
 */
private class ShelfWindowRoot(
    context: android.content.Context,
    private val onOutsideTouch: () -> Unit,
) : android.widget.FrameLayout(context) {
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_OUTSIDE) {
            onOutsideTouch()
        }
        return super.dispatchTouchEvent(event)
    }
}

/**
 * Root view for the **focusable** placement-editor window (task P3), hosting the editor's
 * [ComposeView] as its single child so it can intercept raw controller [KeyEvent]s for the
 * add-button "press a physical button" prompt.
 *
 * Key events dispatch only to the currently-focused window (there is no key analogue of
 * `FLAG_WATCH_OUTSIDE_TOUCH` — see ADR-0003), so the editor window is added *without*
 * `FLAG_NOT_FOCUSABLE` (unlike every other Sliver window) specifically so this override is invoked
 * for controller buttons. While a capture prompt is active
 * ([PlacementEditorController.isCapturing]) the event is forwarded to the controller, which
 * accumulates the pressed keycode(s) (combos supported) and consumes them; otherwise — and for
 * non-gamepad keys like BACK/volume — the event falls through to normal dispatch.
 *
 * This is a deliberately narrow, editor-only key reader; it is **not** P4's always-on gameplay
 * capture filter (that lives in `SliverAccessibilityService`, over `FLAG_NOT_FOCUSABLE` windows) —
 * see [PlacementEditorController]'s class doc comment for the full scope boundary.
 */
private class EditorWindowRoot(
    context: android.content.Context,
    private val controller: PlacementEditorController,
) : android.widget.FrameLayout(context) {
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (controller.isCapturing && controller.onKeyEvent(event)) return true
        return super.dispatchKeyEvent(event)
    }
}
