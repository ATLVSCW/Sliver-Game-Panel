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
import com.peteybytes.sliver.data.model.Settings
import com.peteybytes.sliver.data.model.ShelfSizingMode
import com.peteybytes.sliver.data.model.ShelfTab
import com.peteybytes.sliver.data.model.SliverStyle
import com.peteybytes.sliver.cache.CacheAssist
import com.peteybytes.sliver.foreground.AppState
import com.peteybytes.sliver.overlay.SHELF_PANEL_WIDTH_DP
import com.peteybytes.sliver.overlay.ShelfDragMath
import com.peteybytes.sliver.overlay.ShelfPanel
import com.peteybytes.sliver.overlay.ShelfTelemetry
import com.peteybytes.sliver.overlay.ShelfWindowLayout
import com.peteybytes.sliver.overlay.SliverCollapsed
import com.peteybytes.sliver.overlay.SliverDragMath
import com.peteybytes.sliver.overlay.SliverWindowLayout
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
     * to [ShelfPanel] — see that call site for the actual wiring.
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
     * see [addShelfWindow].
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
    // wants to force-show the sliver. See ShelfPanel's `manualMode` param / ShelfMappingPlaceholder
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

    /** Sliver style currently applied (read once at attach, per task 7 — unchanged by task 8). */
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
    // Unlike every other `Settings` field this service reads (dock side, style, idle opacity,
    // shelf sizing, last tab — all read *once* at the relevant window's add time, per those
    // sections' own doc comments), `tempAlertEnabled`/`tempAlertThresholdCelsius` are collected
    // LIVE via `settingsRepository.settings.collectAsState(...)` inside both `addSliverWindow`'s
    // and `addShelfWindow`'s `setContent` blocks. This is deliberate: the sliver window is
    // long-lived (added once per watched-app session) and must start/stop pulsing the moment the
    // always-running `telemetrySampler` crosses the threshold or the user disables the alert from
    // the (separately windowed) Stats tab — waiting for the next window-add would mean the pulse
    // could only ever change on the next drawer open/close, which fails this task's "disabling
    // stops it" requirement outright. See `TempAlertMath.shouldPulse`'s doc comment for the actual
    // decision logic and trigger-source reasoning, and `SliverCollapsed`'s "Temp alert pulse" doc
    // section for how `pulseAlert` drives the collapsed sliver's glow animation. The Stats tab's
    // toggle/stepper row writes back through the same `settingsRepository.updateSettings { }`
    // transform API already used by every prior settings-writing task (`onTempAlertEnabledChanged`/
    // `onTempAlertThresholdChanged`, below).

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
        val style = settings?.sliverStyle ?: SliverStyle.THIN_LINE
        val idleOpacity = settings?.opacityWhenIdle ?: 1.0f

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
                    val snapshot by telemetrySampler.snapshots.collectAsState()
                    val pulseAlert = TempAlertMath.shouldPulse(
                        enabled = liveSettings.tempAlertEnabled,
                        thresholdCelsius = liveSettings.tempAlertThresholdCelsius,
                        cpuTempCelsius = snapshot.cpuTempCelsius,
                        gpuTempCelsius = snapshot.gpuTempCelsius,
                        batteryTempCelsius = snapshot.batteryTempCelsius,
                    )
                    SliverCollapsed(
                        dockSide = currentDockSide,
                        style = currentStyle,
                        idleOpacity = idleOpacity,
                        reduceMotion = reduceMotion,
                        pulseAlert = pulseAlert,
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
