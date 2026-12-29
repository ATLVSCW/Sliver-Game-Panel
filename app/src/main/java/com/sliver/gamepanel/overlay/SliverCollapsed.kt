package com.sliver.gamepanel.overlay

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import com.sliver.gamepanel.data.model.DockSide
import com.sliver.gamepanel.data.model.SliverStyle
import com.sliver.gamepanel.data.model.TemperatureUnit
import com.sliver.gamepanel.ui.theme.MonoCaption
import com.sliver.gamepanel.ui.theme.MonoLabel
import com.sliver.gamepanel.ui.theme.Rose
import com.sliver.gamepanel.ui.theme.SliverLine
import com.sliver.gamepanel.ui.theme.SliverLineSoft
import com.sliver.gamepanel.ui.theme.Spectral
import com.sliver.gamepanel.ui.theme.SpectralSoft
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/**
 * Duration of the one-shot fade-in when the collapsed sliver first appears (~200 ms per task 7).
 */
private const val FADE_IN_MILLIS = 200

/**
 * Delay after the fade-in completes before the idle-opacity dim-down starts (task 8). Chosen so
 * the sliver reads as "settling" rather than immediately dimming the instant it finishes
 * appearing — an arbitrary-but-reasonable beat, not specified by the spec.
 */
private const val IDLE_DIM_START_DELAY_MILLIS = 400

/** Duration of the fade from full opacity down to [Settings.opacityWhenIdle] (task 8). */
private const val IDLE_DIM_DURATION_MILLIS = 400

/** Duration of the snap back to full opacity when a drag begins/ends (task 8). */
private const val DRAG_OPACITY_MILLIS = 120

/**
 * Duration of one temp-alert pulse half-cycle (task 14): the glow eases from transparent to full
 * and back over two of these, i.e. a ~1.3 s breathing period. Chosen to read as an urgent-but-not-
 * frantic "something needs attention" cue, distinct from the much snappier [DRAG_OPACITY_MILLIS]
 * drag feedback and the one-shot [FADE_IN_MILLIS] appearance — a slow, deliberate breathing pulse
 * is the standard "sustained alert" idiom (as opposed to a fast flash, which reads as a one-off
 * confirmation, per CONTEXT.md's separate "confirmation flash" concept).
 */
private const val PULSE_HALF_CYCLE_MILLIS = 650

/** Duration of the glow easing back to fully off once the alert condition clears. */
private const val PULSE_STOP_MILLIS = 250

/** Peak glow alpha at the top of each pulse cycle; kept under 1.0 so the line itself stays legible. */
private const val PULSE_MAX_ALPHA = 0.9f

/**
 * A [MotionDurationScale] that always reports a scale of `1.0` — "animate at real time, regardless of
 * the device's system animation-scale settings."
 *
 * Compose's default `MotionDurationScale` (supplied by the UI dispatcher) multiplies every animation's
 * duration by [Settings.Global.ANIMATOR_DURATION_SCALE][android.provider.Settings.Global.ANIMATOR_DURATION_SCALE].
 * When the user turns animations down or off in Developer Options (window / transition / animator
 * duration scale) — or via One UI's "Remove animations" toggle, which drives the same global — that
 * scale reaches `0`, and any `tween`/`infiniteRepeatable` collapses to an instant snap: the temp-alert
 * glow jumps to a value and freezes there (the "static red bar" symptom).
 *
 * Supplying this object into the pulse animation's coroutine context (via `withContext`) overrides the
 * system-derived scale for that one animation only, so the thermal warning keeps flashing at its
 * intended cadence no matter the device animation settings. Every other animation in the app is left
 * untouched and continues to honor the system setting.
 */
private val FullMotionDurationScale = object : MotionDurationScale {
    override val scaleFactor: Float = 1f
}

/**
 * The collapsed sliver — the slim tab docked to a screen edge while the overlay is on.
 *
 * Two styles (from [SliverStyle], read from user settings by the service):
 *  - [SliverStyle.THIN_LINE] (default): a ~3 dp x ~75 dp lit line carrying the spectral-violet glow
 *    seam, near-invisible over the game.
 *  - [SliverStyle.INFO_STYLE]: a wider (~24 dp) element showing live temp + FPS digits, fed by
 *    [cpuTempCelsius]/[fpsEstimate] (task 19 — wired to the caller's already-running
 *    `TelemetrySampler.snapshots`/`FpsEstimator.fpsEstimate`, the same live sources
 *    [com.sliver.gamepanel.service.OverlayService] already collects for the temp-alert pulse and
 *    the shelf's [ShelfTelemetry]).
 *
 * Around the visible content sits an invisible **hit zone** (~24 x 120 dp), larger than the drawn
 * line so the thin sliver stays easy to grab.
 *
 * ## Gestures (tasks 8 + 9)
 *
 * The hit zone recognizes four distinct gestures, disambiguated by a manual
 * [androidx.compose.ui.input.pointer.awaitPointerEventScope] loop (not several independent
 * `pointerInput` blocks, which would all try to consume the same pointer and race each other):
 *
 *  1. **Plain vertical drag** (finger moves before a long-press fires, predominantly vertically,
 *     or horizontally *toward* the docked edge with nowhere further to go): reposition along the
 *     docked edge. Reported live via [onVerticalDrag] (raw px delta, applied immediately by the
 *     caller so the window visually follows the finger — see [com.sliver.gamepanel.service.OverlayService]'s
 *     `updateViewLayout` doc comment for why the *window itself* has to move rather than an
 *     internal Compose offset) and finalized via [onDragEnd].
 *  2. **Long-press then drag**: switch docked edge. Once the pointer survives past
 *     `viewConfiguration.longPressTimeoutMillis` without moving past the touch-slop, subsequent
 *     horizontal movement is reported live via [onEdgeSwitchDrag] (cumulative px delta since the
 *     long-press fired) and finalized via [onDragEnd].
 *  3. **Horizontal drag-out, away from the docked edge, into the screen** (task 9): opens the
 *     drawer interactively. Reported live via [onOpenDrawerDrag] (cumulative px delta into the
 *     screen since the drag started, always >= 0) and finalized via [onOpenDrawerDragEnd] with the
 *     release velocity in px/s so the caller can apply [ShelfDragMath.shouldSnapOpen]. This mode is
 *     chosen over gesture 1 specifically when the first slop-exceeding move is predominantly
 *     horizontal *and* pointed away from the current dock edge (i.e. there's screen to reveal a
 *     drawer into) — see the algorithm note below for why this doesn't collide with gesture 1 or 2.
 *  4. **Plain tap** (released before any drag or the long-press timer fires): reported via
 *     [onTap] — the caller toggles the drawer open/closed (task 9; a no-op placeholder through
 *     task 8).
 *
 * While gesture 1, 2, or 3 is in progress the sliver renders at full opacity for clearer drag
 * feedback (judgment call, documented on [DRAG_OPACITY_MILLIS]); [isDragging] drives that.
 *
 * Fade-in: on first composition the whole content animates alpha 0 -> 1 over ~200 ms via an
 * [Animatable]. A short beat after fade-in completes (and only while idle, not mid-drag), it
 * further dims to [idleOpacity] over ~400 ms — the task-8 "opacity when idle" setting.
 *
 * ## Temp alert pulse (task 14)
 *
 * When [pulseAlert] is true, a rose-colored glow breathes behind the visible line/digits on a
 * ~1.3 s cycle ([PULSE_HALF_CYCLE_MILLIS] up, same back down, repeating) via a second
 * [Animatable] driven by `infiniteRepeatable`. This runs independently of [fade]/[idle] above (it
 * is layered underneath the existing content, not multiplied into the same alpha), so the pulse is
 * visible regardless of idle-dim state, and — per this task's requirement — works purely off
 * whatever the caller passes into [pulseAlert] each recomposition, with no dependency on the shelf
 * window being present at all. The caller ([com.sliver.gamepanel.service.OverlayService]) derives
 * [pulseAlert] from [TempAlertMath.shouldPulse] fed by its own always-running
 * `TelemetrySampler.snapshots` + live `SettingsRepository.settings` collection, so this composable
 * itself does no telemetry/settings reads — same "data in, UI out" separation as everywhere else in
 * this file.
 *
 * **Color choice — rose, not spectral violet:** CONTEXT.md's theme rule reserves spectral violet
 * "strictly for active/live elements (lit seam, filling bars, pressed states, selected tab,
 * confirmation flash)" and separately defines rose as the metric-band color for a "hot/critical"
 * reading. A temp-threshold crossing is semantically a heat *warning*, not a generic "the app is
 * alive" signal — the existing violet seam and fade/idle-dim animations already cover "alive" — so
 * this pulse reuses [Rose] (the same color already used for `MetricBand.Critical` bars in
 * `ShelfTelemetryRail`/`ShelfStatsTab`), treating the temp alert as an extension of the existing
 * thermal metric-band vocabulary onto the collapsed sliver rather than inventing a new color or
 * conflating it with the "alive" violet language.
 *
 * @param dockSide which edge the sliver docks to; positions the visible line on that edge.
 * @param style thin-line vs info-style.
 * @param idleOpacity target alpha once idle (post fade-in, no drag in progress); from
 *   `Settings.opacityWhenIdle`.
 * @param reduceMotion when true (system reduced-motion / "remove animations" is on — see
 *   [com.sliver.gamepanel.ui.theme.reducedMotionActive]), the app's *non-critical* animated
 *   transitions are disabled per AC9 ("motion respects system reduced-motion"): the fade-in snaps
 *   straight to visible and the idle-dim snaps straight to [idleOpacity] with no settling beat.
 *
 *   The **temp-alert pulse is deliberately exempt** — it keeps flashing regardless of this flag (and
 *   regardless of the device's window / transition / animator duration-scale developer settings that
 *   feed it; see [FullMotionDurationScale]). A temp alert means the device is overheating, so the
 *   warning is treated as a critical safety signal that must remain visibly *in motion* rather than
 *   degrading to a static bar the user cannot distinguish from a frozen/stuck overlay. This is an
 *   intentional departure from the "show the end state, drop the animation" reduced-motion idiom used
 *   for the cosmetic fade/idle transitions.
 * @param pulseAlert whether the temp-alert condition is currently true (`Settings.tempAlertEnabled`
 *   AND the hottest tracked reading has reached `Settings.tempAlertThresholdCelsius` — see
 *   [TempAlertMath.shouldPulse]). Recomposes live as the caller's collected telemetry/settings
 *   change; going from true back to false eases the glow out over [PULSE_STOP_MILLIS] rather than
 *   snapping off, satisfying this task's "disabling stops it" requirement smoothly.
 * @param cpuTempCelsius live CPU/SoC thermal-zone reading (task 19), i.e.
 *   `TelemetrySampler.snapshots.value.cpuTempCelsius` — CPU specifically, not GPU/battery, matching
 *   what a single-line collapsed readout means by "temp" (the rail/Stats tab show all three zones
 *   side by side because they have room to; the collapsed sliver has room for exactly one number,
 *   and CPU is the zone [TempAlertMath.shouldPulse]/the rest of this file already treat as the
 *   headline reading). Null before the sampler's first poll completes, or if no thermal zone could
 *   be resolved at all — only used when [style] is [SliverStyle.INFO_STYLE], ignored for
 *   [SliverStyle.THIN_LINE].
 * @param fpsEstimate live FPS reading (task 19) from `FpsEstimator.fpsEstimate`, i.e. `0f` before
 *   the estimator's first frame-interval window completes (the estimator itself has no "not yet
 *   sampled" null state — see [com.sliver.gamepanel.telemetry.FpsEstimator]). Only used when
 *   [style] is [SliverStyle.INFO_STYLE].
 * @param onTap invoked on a plain tap inside the hit zone. The caller toggles the drawer open/
 *   closed (task 9).
 * @param onVerticalDrag invoked repeatedly during a plain vertical drag with the raw pointer delta
 *   in px for this frame (positive = finger moved down). The caller is responsible for moving the
 *   overlay window live (`WindowManager.updateViewLayout`) and clamping.
 * @param onEdgeSwitchDrag invoked repeatedly during a long-press-then-drag with the *cumulative*
 *   horizontal px delta since the long-press fired (positive = finger moved right). The caller
 *   decides (via [SliverDragMath.crossedEdgeSwitchThreshold]) whether this has crossed into
 *   switch-edge territory and moves the window live if so.
 * @param onOpenDrawerDrag invoked repeatedly during a horizontal drag-out away from the docked
 *   edge (task 9) with the *cumulative* px distance dragged into the screen since the drag started
 *   (always >= 0; already clamped to the caller's panel width via [ShelfDragMath.clampDragDistance]
 *   is the caller's responsibility, not this composable's). The caller uses this to live-track the
 *   drawer's partial reveal.
 * @param onOpenDrawerDragEnd invoked once when the drawer-open drag ends (finger lifted), with the
 *   release velocity in px/s (positive = still moving further into the screen) so the caller can
 *   apply [ShelfDragMath.shouldSnapOpen].
 * @param onDragEnd invoked once when the vertical-reposition or long-press-edge-switch drag gesture
 *   ends (finger lifted), so the caller can persist the final position/side. Not invoked for the
 *   open-drawer drag gesture, which uses [onOpenDrawerDragEnd] instead (different payload shape).
 */
@Composable
fun SliverCollapsed(
    dockSide: DockSide,
    style: SliverStyle,
    idleOpacity: Float = 1.0f,
    reduceMotion: Boolean = false,
    pulseAlert: Boolean = false,
    cpuTempCelsius: Float? = null,
    gpuTempCelsius: Float? = null,
    temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
    fpsEstimate: Float = 0f,
    modifier: Modifier = Modifier,
    onTap: () -> Unit = {},
    onVerticalDrag: (deltaPx: Float) -> Unit = {},
    onEdgeSwitchDrag: (cumulativeDeltaPx: Float) -> Unit = {},
    onOpenDrawerDrag: (cumulativeDeltaPx: Float) -> Unit = {},
    onOpenDrawerDragEnd: (velocityPxPerSec: Float) -> Unit = {},
    onDragEnd: () -> Unit = {},
) {
    val fade = remember { Animatable(0f) }
    var isDragging by remember { mutableStateOf(false) }
    val idle = remember { Animatable(1f) }
    val pulse = remember { Animatable(0f) }

    // Fade-in (task 7). Reduced-motion (task 18/AC9): snap straight to visible, no fade.
    LaunchedEffect(reduceMotion) {
        if (reduceMotion) {
            fade.snapTo(1f)
        } else {
            fade.animateTo(1f, animationSpec = tween(durationMillis = FADE_IN_MILLIS))
        }
    }

    // Temp-alert pulse (task 14): while pulseAlert is true, breathe the glow alpha 0 -> PULSE_MAX_ALPHA
    // -> 0 indefinitely via infiniteRepeatable; when it goes false, ease back down to 0 once and stop
    // (infiniteRepeatable itself never completes, so animateTo only "finishes" — letting this
    // LaunchedEffect body fall through past it — when pulseAlert flips false and this block restarts
    // with the plain animateTo(0f) branch below).
    //
    // Runs INDEPENDENTLY of the device's system animation-scale settings (Developer Options' window /
    // transition / animator duration scales, and One UI's "Remove animations" toggle — which all feed
    // Settings.Global.ANIMATOR_DURATION_SCALE). A temp alert means the device is overheating, so this
    // must keep flashing even when the user has animations turned down or off system-wide. Unlike the
    // fade/idle transitions above, it therefore does NOT take a reduced-motion "snap to a static glow"
    // path — a frozen red bar (the exact symptom this guards against) is not an acceptable substitute
    // for a heat warning. It also runs inside withContext([FullMotionDurationScale]) so Compose keeps
    // animating it at real time instead of collapsing the tween to an instant snap when the system
    // scale is 0 (which is what otherwise made the bar stand still).
    LaunchedEffect(pulseAlert) {
        withContext(FullMotionDurationScale) {
            if (pulseAlert) {
                pulse.animateTo(
                    targetValue = PULSE_MAX_ALPHA,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = PULSE_HALF_CYCLE_MILLIS, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse,
                    ),
                )
            } else {
                pulse.animateTo(0f, animationSpec = tween(durationMillis = PULSE_STOP_MILLIS))
            }
        }
    }

    // Idle dim-down: after fade-in settles, ease from full opacity to idleOpacity, but only while
    // not actively being dragged (dragging jumps back to full opacity for feedback — see below).
    // Reduced-motion (task 18/AC9): keep the *setting* (the sliver still rests at idleOpacity) but
    // drop the transition — snap straight to the target with no settling beat/ease either way.
    LaunchedEffect(isDragging, idleOpacity, reduceMotion) {
        if (reduceMotion) {
            idle.snapTo(if (isDragging) 1f else idleOpacity.coerceIn(0f, 1f))
        } else if (isDragging) {
            idle.animateTo(1f, animationSpec = tween(durationMillis = DRAG_OPACITY_MILLIS))
        } else {
            idle.snapTo(1f)
            delay(IDLE_DIM_START_DELAY_MILLIS.toLong())
            idle.animateTo(
                idleOpacity.coerceIn(0f, 1f),
                animationSpec = tween(durationMillis = IDLE_DIM_DURATION_MILLIS),
            )
        }
    }

    // Hit zone fills the whole (hit-zone-sized) window and receives touches. Alignment pins the
    // visible content to the docked edge.
    val edgeAlignment = when (dockSide) {
        DockSide.RIGHT -> Alignment.CenterEnd
        DockSide.LEFT -> Alignment.CenterStart
    }

    val currentOnTap = rememberUpdatedState(onTap)
    val currentOnVerticalDrag = rememberUpdatedState(onVerticalDrag)
    val currentOnEdgeSwitchDrag = rememberUpdatedState(onEdgeSwitchDrag)
    val currentOnOpenDrawerDrag = rememberUpdatedState(onOpenDrawerDrag)
    val currentOnOpenDrawerDragEnd = rememberUpdatedState(onOpenDrawerDragEnd)
    val currentOnDragEnd = rememberUpdatedState(onDragEnd)
    val currentDockSide = rememberUpdatedState(dockSide)

    // Outer box only exists to layer the temp-alert glow *behind* the interactive content below,
    // and deliberately carries no alpha of its own — the glow's brightness is driven solely by
    // [pulse], independent of [fade]/[idle], so it stays visible even while the line/digits
    // themselves are dimmed by the idle-opacity setting (task 8). See the class doc comment's
    // "Temp alert pulse" section.
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = edgeAlignment,
    ) {
        if (pulse.value > 0f) {
            PulseGlow(alpha = pulse.value)
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .alpha(fade.value * idle.value)
                .pointerInput(Unit) {
                    sliverGestureDetector(
                        dockSide = { currentDockSide.value },
                        onTap = { currentOnTap.value() },
                        onDragStart = { isDragging = true },
                        onVerticalDrag = { d -> currentOnVerticalDrag.value(d) },
                        onEdgeSwitchDrag = { d -> currentOnEdgeSwitchDrag.value(d) },
                        onOpenDrawerDrag = { d -> currentOnOpenDrawerDrag.value(d) },
                        onOpenDrawerDragEnd = { v ->
                            isDragging = false
                            currentOnOpenDrawerDragEnd.value(v)
                        },
                        onDragEnd = {
                            isDragging = false
                            currentOnDragEnd.value()
                        },
                    )
                },
            contentAlignment = edgeAlignment,
        ) {
            when (style) {
                SliverStyle.THIN_LINE -> ThinLine()
                SliverStyle.INFO_STYLE -> InfoStyle(
                    cpuTempCelsius = cpuTempCelsius,
                    gpuTempCelsius = gpuTempCelsius,
                    temperatureUnit = temperatureUnit,
                    fpsEstimate = fpsEstimate,
                )
            }
        }
    }
}

/**
 * Manual gesture disambiguation for the hit zone, per the class doc comment on [SliverCollapsed].
 * Implemented as a single [androidx.compose.ui.input.pointer.awaitPointerEventScope] loop (rather
 * than composing `detectTapGestures`/`detectDragGestures`/`detectDragGesturesAfterLongPress`
 * together) because those detectors each independently call `consume()` on the same pointer and
 * race each other when combined on one `pointerInput`; a single hand-rolled loop is the
 * straightforward way to implement "quick vertical movement wins outright, otherwise wait for the
 * long-press timer, otherwise it's a tap" without fighting Compose's built-in detectors.
 *
 * Algorithm, from pointer-down:
 *  1. Race a touch-slop-exceeding move against the long-press timeout
 *     (`viewConfiguration.longPressTimeoutMillis`).
 *  2. If a move past slop happens first with the drag predominantly **horizontal** *and* pointed
 *     away from the current [dockSide] (i.e. into the screen, where a drawer has room to open),
 *     treat it as gesture 3 (task 9, open-drawer): drain cumulative into-screen px deltas into
 *     [onOpenDrawerDrag] until pointer-up, tracking release velocity for [onOpenDrawerDragEnd].
 *  3. Otherwise, if a move past slop happens first (vertical-dominant, or horizontal *toward* the
 *     dock edge with nowhere further to go), treat it as gesture 1 (reposition): drain further
 *     vertical deltas into [onVerticalDrag] until pointer-up.
 *  4. If the long-press timer fires first (no slop-exceeding move yet), treat it as gesture 2
 *     (edge-switch): drain cumulative horizontal deltas into [onEdgeSwitchDrag] until pointer-up.
 *  5. If pointer-up happens before any of (2)/(3)/(4), it's a tap: call [onTap].
 *
 * Velocity for the open-drawer fling threshold ([ShelfDragMath.shouldSnapOpen]) is computed from
 * the single most-recent move sample (`deltaPx / deltaTimeMillis * 1000`) rather than an averaged
 * multi-sample tracker — consistent with this file's existing hand-rolled, dependency-free style
 * (no `VelocityTracker` instance is available outside a `PointerInputScope`'s Compose-provided
 * gesture-detector helpers, and pulling one in just for this one measurement was judged more
 * machinery than this task needs). A single-sample instantaneous velocity is a standard-enough
 * approximation for "was the release a fling" that this is a reasonable, documented trade-off.
 */
private suspend fun PointerInputScope.sliverGestureDetector(
    dockSide: () -> DockSide,
    onTap: () -> Unit,
    onDragStart: () -> Unit,
    onVerticalDrag: (Float) -> Unit,
    onEdgeSwitchDrag: (Float) -> Unit,
    onOpenDrawerDrag: (cumulativeDeltaPx: Float) -> Unit,
    onOpenDrawerDragEnd: (velocityPxPerSec: Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    awaitEachGesture {
        val down = awaitFirstDown()
        val longPressTimeoutMillis = viewConfiguration.longPressTimeoutMillis
        val touchSlop = viewConfiguration.touchSlop
        val downTimeMillis = System.currentTimeMillis()

        var mode = GestureMode.UNDECIDED
        var cumulativeHorizontalPx = 0f
        var cumulativeOpenDrawerPx = 0f
        var lastVelocityPxPerSec = 0f

        while (mode == GestureMode.UNDECIDED) {
            val remainingMillis = longPressTimeoutMillis - (System.currentTimeMillis() - downTimeMillis)
            val event = if (remainingMillis <= 0L) {
                null
            } else {
                withTimeoutOrNull(remainingMillis) {
                    awaitPointerEvent(PointerEventPass.Main)
                }
            }

            if (event == null) {
                // Long-press timer won the race with no slop-exceeding move: gesture 2.
                mode = GestureMode.EDGE_SWITCH
                onDragStart()
                break
            }

            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                // Released before slop or long-press: plain tap.
                onTap()
                return@awaitEachGesture
            }

            val dragAmount = change.positionChange()
            val totalDelta = change.position - down.position
            if (abs(totalDelta.x) > touchSlop || abs(totalDelta.y) > touchSlop) {
                val intoScreenPx = intoScreenDelta(totalDelta.x, dockSide())
                val horizontalDominant = abs(totalDelta.x) > abs(totalDelta.y)
                if (horizontalDominant && intoScreenPx > 0f) {
                    // Moved past slop first, predominantly horizontal, away from the docked edge:
                    // gesture 3 (task 9, open-drawer drag).
                    mode = GestureMode.OPEN_DRAWER
                    onDragStart()
                    val deltaIntoScreen = intoScreenDelta(dragAmount.x, dockSide())
                    if (deltaIntoScreen != 0f) {
                        cumulativeOpenDrawerPx = (cumulativeOpenDrawerPx + deltaIntoScreen).coerceAtLeast(0f)
                        onOpenDrawerDrag(cumulativeOpenDrawerPx)
                    }
                    lastVelocityPxPerSec = instantVelocityPxPerSec(deltaIntoScreen, change)
                } else {
                    // Vertical-dominant, or horizontal toward the dock edge (nowhere further to
                    // go): gesture 1 (reposition), regardless of which axis dominated.
                    mode = GestureMode.VERTICAL_DRAG
                    onDragStart()
                    if (dragAmount.y != 0f) onVerticalDrag(dragAmount.y)
                }
                change.consume()
                break
            }
        }

        when (mode) {
            GestureMode.VERTICAL_DRAG -> {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val dy = change.positionChange().y
                    if (dy != 0f) onVerticalDrag(dy)
                    change.consume()
                }
                onDragEnd()
            }

            GestureMode.EDGE_SWITCH -> {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val dx = change.positionChange().x
                    if (dx != 0f) {
                        cumulativeHorizontalPx += dx
                        onEdgeSwitchDrag(cumulativeHorizontalPx)
                    }
                    change.consume()
                }
                onDragEnd()
            }

            GestureMode.OPEN_DRAWER -> {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val dx = change.positionChange().x
                    val deltaIntoScreen = intoScreenDelta(dx, dockSide())
                    if (deltaIntoScreen != 0f) {
                        cumulativeOpenDrawerPx = (cumulativeOpenDrawerPx + deltaIntoScreen).coerceAtLeast(0f)
                        onOpenDrawerDrag(cumulativeOpenDrawerPx)
                        lastVelocityPxPerSec = instantVelocityPxPerSec(deltaIntoScreen, change)
                    }
                    change.consume()
                }
                onOpenDrawerDragEnd(lastVelocityPxPerSec)
            }

            GestureMode.UNDECIDED -> Unit // pointer released mid-loop before a mode was chosen
        }
    }
}

/**
 * Converts a raw horizontal px delta ([rawDeltaX], positive = finger moved right) into a
 * "distance moved into the screen, away from the docked edge" delta, given [dockSide]. For a
 * right-docked sliver, moving left (negative rawDeltaX) is "into the screen", so the sign flips;
 * for a left-docked sliver, moving right (positive rawDeltaX) already is.
 */
private fun intoScreenDelta(rawDeltaX: Float, dockSide: DockSide): Float = when (dockSide) {
    DockSide.RIGHT -> -rawDeltaX
    DockSide.LEFT -> rawDeltaX
}

/**
 * Instantaneous velocity in px/s for a single pointer-move sample, from the most recent
 * historical data point on [change] if available (falls back to the change's own
 * previous-to-current timestamp delta). See the class doc comment on [sliverGestureDetector] for
 * why a single-sample estimate (not a full [androidx.compose.ui.input.pointer.util.VelocityTracker])
 * is used here.
 */
private fun instantVelocityPxPerSec(
    deltaIntoScreenPx: Float,
    change: androidx.compose.ui.input.pointer.PointerInputChange,
): Float {
    val deltaTimeMillis = (change.uptimeMillis - change.previousUptimeMillis).coerceAtLeast(1L)
    return deltaIntoScreenPx / deltaTimeMillis * 1000f
}

private enum class GestureMode { UNDECIDED, VERTICAL_DRAG, EDGE_SWITCH, OPEN_DRAWER }

/**
 * Width of the temp-alert glow bar (task 14) — wider than either visible style's own content
 * ([SliverWindowLayout.THIN_LINE_WIDTH_DP] / [SliverWindowLayout.INFO_STYLE_WIDTH_DP]) so it reads
 * as a distinct glow surrounding the line/digits, but still within
 * [SliverWindowLayout.HIT_ZONE_WIDTH_DP] so it's never clipped by the overlay window's own bounds.
 */
private const val PULSE_GLOW_WIDTH_DP = 16

/**
 * The temp-alert pulse glow (task 14): a rose vertical-gradient bar behind the visible line/digits,
 * matching [ThinLine]'s own gradient-seam construction technique but in [Rose] instead of
 * [Spectral], and rendered by the caller only while [alpha] > 0 (see [SliverCollapsed]'s outer
 * `Box`). [alpha] is driven by the breathing [Animatable] in [SliverCollapsed], not by this
 * composable itself, so this stays a plain "value in, pixels out" renderer.
 */
@Composable
private fun PulseGlow(alpha: Float) {
    Canvas(
        modifier = Modifier
            .width(PULSE_GLOW_WIDTH_DP.dp)
            .height(SliverWindowLayout.LINE_HEIGHT_DP.dp)
            .alpha(alpha),
    ) {
        val glow = Brush.verticalGradient(
            0.0f to Color.Transparent,
            0.5f to Rose,
            1.0f to Color.Transparent,
            startY = 0f,
            endY = size.height,
        )
        drawRect(
            brush = glow,
            topLeft = Offset.Zero,
            size = size,
        )
    }
}

/**
 * The default thin lit line: a ~3 dp x ~75 dp bar carrying the violet glow seam. Drawn with a
 * [Canvas] so the seam is a vertical gradient (transparent -> violet -> soft -> violet ->
 * transparent), the same shape as sliver-closed-mockup.html's `.sliver::before` seam. It uses
 * [SliverLine] and [SliverLineSoft], a bluer violet than the rest of the app's [Spectral].
 */
@Composable
private fun ThinLine() {
    Canvas(
        modifier = Modifier
            .width(SliverWindowLayout.THIN_LINE_WIDTH_DP.dp)
            .height(SliverWindowLayout.LINE_HEIGHT_DP.dp),
    ) {
        val seam = Brush.verticalGradient(
            0.0f to Color.Transparent,
            0.30f to SliverLine,
            0.50f to SliverLineSoft,
            0.70f to SliverLine,
            1.0f to Color.Transparent,
            startY = 0f,
            endY = size.height,
        )
        drawRect(
            brush = seam,
            topLeft = Offset.Zero,
            size = size,
        )
    }
}

/**
 * The optional info style: a ~24 dp-wide element showing three stacked, label-less digits — CPU
 * temp, GPU temp, then FPS — using the mono type scale (task 6/19). [cpuTempCelsius]/
 * [gpuTempCelsius]/[fpsEstimate] are plain values in, text out — same "data in, UI out" split as
 * the rest of this file (see [SliverCollapsed]'s class doc comment); the caller
 * ([com.sliver.gamepanel.service.OverlayService]) is responsible for live-collecting the actual
 * `TelemetrySampler.snapshots`/`FpsEstimator.fpsEstimate` state.
 *
 * The two temps use [formatTemperature] with `decimals = 0` and `unitLetter = false` so they render
 * a **bare** `°` with no `C`/`F` letter (e.g. `71°`/`61°`) — an intentional, space-constrained
 * deviation from every other display site (which show the unit letter), forced by this ~24 dp
 * width. They still respect the active [temperatureUnit] (the value is converted before rounding),
 * so a Fahrenheit user sees Fahrenheit digits. FPS reuses [formatTelemetryValue] (from
 * `ShelfTelemetryRail.kt`, task 13) at zero decimals — its own nullable-aware "n/a" fallback isn't
 * reached here since FPS is a non-null `Float`, but the shared helper keeps the terse
 * single/double-digit width this style was designed around consistent with the rail/Stats tab.
 */
@Composable
private fun InfoStyle(
    cpuTempCelsius: Float?,
    gpuTempCelsius: Float?,
    temperatureUnit: TemperatureUnit,
    fpsEstimate: Float,
) {
    Column(
        modifier = Modifier
            .width(SliverWindowLayout.INFO_STYLE_WIDTH_DP.dp)
            .height(SliverWindowLayout.LINE_HEIGHT_DP.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = formatTemperature(cpuTempCelsius, temperatureUnit, decimals = 0, unitLetter = false),
            style = MonoCaption,
            color = SpectralSoft,
            textAlign = TextAlign.Center,
        )
        Text(
            text = formatTemperature(gpuTempCelsius, temperatureUnit, decimals = 0, unitLetter = false),
            style = MonoCaption,
            color = SpectralSoft,
            textAlign = TextAlign.Center,
        )
        Text(
            text = formatTelemetryValue(fpsEstimate, decimals = 0),
            style = MonoLabel,
            color = Spectral,
            textAlign = TextAlign.Center,
        )
    }
}
