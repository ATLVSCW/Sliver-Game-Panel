package com.peteybytes.sliver.telemetry

import android.view.Choreographer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * `Choreographer`-frame-callback-based display-*smoothness estimate* (task 12, AC8).
 *
 * ## Why this is an "estimate", not a real FPS reading — and why it must stay labeled that way
 *
 * There is no unprivileged API on Android to read an emulator app's *actual* internal render
 * framerate (that number lives entirely inside the other app's own process/GPU pipeline). What
 * this class measures instead is how often *this app's own overlay window* receives a
 * `Choreographer` vsync frame callback — i.e. how smoothly the display pipeline itself is ticking
 * while the overlay is alive, not whether the emulated game underneath is actually rendering a new
 * frame on every one of those vsyncs. CONTEXT.md is explicit that this must always be surfaced
 * honestly as "an estimate", never implied to be the watched app's true framerate — see AC8
 * ("no attempt is made to read the emulator's true framerate") and `ShelfStatsTab.kt`'s
 * `FpsHeroRow`, which already labels this metric "FRAME RATE" / "display-smoothness estimate" as
 * static placeholder copy from task 10 (unchanged by this task — see task note).
 *
 * ## Shape: mirrors [TelemetrySampler]'s `start`/`stop`/`StateFlow` convention, adapted for a
 * push-based frame source rather than a poll loop
 *
 * [TelemetrySampler] drives its own timing via `delay()` in a loop it controls. `Choreographer`
 * instead calls back *this class* once per vsync, on whatever thread's `Looper` the callback was
 * registered from (must be a thread with a `Looper` — the overlay's main thread, same as every
 * other `WindowManager`/Compose call in this codebase). So there is no `delay()`-driven cadence to
 * write; instead, [start] registers one long-lived [Choreographer.FrameCallback] that re-posts
 * itself every frame (the standard `Choreographer` idiom for "keep getting called every vsync
 * until told to stop"), accumulates raw frame timestamps into a rolling window, and — every
 * ~[EMIT_INTERVAL_MILLIS] of *frame time elapsed* (not wall-clock `delay`, since this callback only
 * runs when frames are actually happening) — collapses that window into one averaged estimate and
 * publishes it to [fpsEstimate], matching [TelemetrySampler]'s documented "1-2 s" plan cadence
 * (1.5 s here too, for the same reason: frequent enough to feel live, infrequent enough not to spam
 * `StateFlow` emissions on every single vsync).
 *
 * ## Lifecycle: same "only while sliver/shelf visible" window as [TelemetrySampler]
 *
 * Per the plan, sampling should run "only while the sliver/shelf is visible". [OverlayService]'s
 * own existence already *is* that window (see its class doc comment: "Show == service created;
 * hide == service destroyed"), so this class is started in `onCreate` and stopped in `onDestroy`,
 * identically to [TelemetrySampler] — see [OverlayService] for the wiring. [stop] removes the
 * pending frame callback so nothing keeps re-posting once the overlay windows are gone (a
 * `Choreographer.FrameCallback` that keeps re-registering itself forever would otherwise leak
 * frame-driven work past the overlay's lifetime).
 *
 * ## Pure core vs. framework glue
 *
 * The actual arithmetic — turning a list of raw frame timestamps into per-frame intervals, then
 * those intervals into one averaged, plausibility-clamped fps figure — lives in the top-level pure
 * functions [frameIntervalsNanos] and [averageFpsFromIntervalsNanos] below, entirely free of
 * `Choreographer`/Android framework types, so it's unit-testable on the plain JVM (see
 * `FpsEstimatorTest`). This class itself is thin glue: collect timestamps, decide when a window is
 * due, call the pure functions, publish the result.
 */
class FpsEstimator {

    /**
     * Latest display-smoothness estimate in frames-per-second, or `0f` before the first window has
     * elapsed (mirrors [TelemetrySampler]'s "no reading yet" convention of a safe zero/empty
     * default rather than null, since every consumer of this value needs a plain number for
     * `MetricBand`-style comparisons — see [TelemetrySampler]'s `batteryTempCelsius` doc comment
     * for the same reasoning applied there). Never reset back to `0f` on [stop] — the last known
     * estimate is left in place, matching [TelemetrySampler.snapshots] not resetting on `stop()`
     * either.
     */
    private val _fpsEstimate = MutableStateFlow(0f)
    val fpsEstimate: StateFlow<Float> = _fpsEstimate.asStateFlow()

    private var isRunning = false

    /** Raw `Choreographer` frame timestamps (nanoseconds) accumulated since [windowStartNanos]. */
    private val windowTimestampsNanos = mutableListOf<Long>()

    /** `frameTimeNanos` of the first frame in the current accumulation window; `0L` = not yet seeded. */
    private var windowStartNanos: Long = 0L

    /**
     * Re-posts itself every vsync (the standard `Choreographer` idiom for continuous frame
     * callbacks — there is no "repeating callback" registration mode, each callback is one-shot and
     * must re-register). Collects [frameTimeNanos] into the current window; once
     * [EMIT_INTERVAL_MILLIS] of frame time has elapsed, collapses the window via
     * [frameIntervalsNanos] + [averageFpsFromIntervalsNanos] and publishes to [_fpsEstimate], then
     * starts a fresh window seeded with this same timestamp (so the interval spanning the window
     * boundary itself is not silently dropped).
     */
    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!isRunning) return

            if (windowStartNanos == 0L) windowStartNanos = frameTimeNanos
            windowTimestampsNanos.add(frameTimeNanos)

            val elapsedMillisInWindow = (frameTimeNanos - windowStartNanos) / NANOS_PER_MILLI
            if (elapsedMillisInWindow >= EMIT_INTERVAL_MILLIS) {
                averageFpsFromIntervalsNanos(frameIntervalsNanos(windowTimestampsNanos))
                    ?.let { _fpsEstimate.value = it }
                windowTimestampsNanos.clear()
                windowTimestampsNanos.add(frameTimeNanos)
                windowStartNanos = frameTimeNanos
            }

            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    /**
     * Starts frame sampling if not already running. `Choreographer.getInstance()` must be called
     * from a thread with a `Looper`; the registration is launched via `Dispatchers.Main.immediate`
     * regardless of what dispatcher [scope] itself uses, so this is safe to call from any
     * `CoroutineScope` (matching [TelemetrySampler.start]'s `(scope, ...)` shape without requiring
     * the caller to already be on the main thread) — all subsequent [frameCallback] invocations are
     * then driven directly by `Choreographer` on that same main-thread `Looper`, not by [scope].
     * Safe to call repeatedly — a no-op if already started.
     */
    fun start(scope: CoroutineScope) {
        if (isRunning) return
        isRunning = true
        windowTimestampsNanos.clear()
        windowStartNanos = 0L
        scope.launch(Dispatchers.Main.immediate) {
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }
    }

    /**
     * Stops frame sampling: marks [isRunning] false (so an already-scheduled [frameCallback]
     * invocation that races this call becomes a no-op instead of re-posting itself) and removes the
     * pending callback from `Choreographer` so nothing keeps firing after the overlay is torn down.
     * Idempotent. Must be called from the same thread [start] registered on (the main thread, per
     * [OverlayService]'s Service-lifecycle callbacks all running there) so `Choreographer
     * .getInstance()` resolves to the same thread-local instance the callback was posted to.
     */
    fun stop() {
        if (!isRunning) return
        isRunning = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
    }

    private companion object {
        const val NANOS_PER_MILLI = 1_000_000L

        /**
         * Window size before collapsing accumulated frame intervals into one published estimate.
         * 1.5 s, the same documented midpoint of the plan's "1-2 s" cadence language that
         * [TelemetrySampler] uses for its own poll interval — chosen here for consistency (the
         * rail/Stats tab, once task 13 wires both sources in, should feel like they update on a
         * comparable cadence) even though the underlying mechanism (frame-driven, not `delay`-driven)
         * is different.
         */
        const val EMIT_INTERVAL_MILLIS = 1500L
    }
}

/**
 * Pure conversion of a list of raw `Choreographer` frame timestamps (nanoseconds, as delivered by
 * consecutive `doFrame(frameTimeNanos)` calls) into the intervals *between* consecutive frames —
 * kept separate from [FpsEstimator] so it's unit-testable without a real `Choreographer`.
 *
 * Returns an empty list for 0 or 1 timestamps (no interval exists yet). Does **not** filter or
 * clamp — a non-monotonic input (a timestamp earlier than its predecessor, which should not happen
 * with real `Choreographer` timestamps but is defensively handled rather than assumed impossible)
 * produces a negative interval as-is; [averageFpsFromIntervalsNanos] is responsible for discarding
 * non-positive intervals, keeping this function a simple, honest "consecutive deltas" transform.
 */
fun frameIntervalsNanos(frameTimestampsNanos: List<Long>): List<Long> {
    if (frameTimestampsNanos.size < 2) return emptyList()
    return frameTimestampsNanos.zipWithNext { earlier, later -> later - earlier }
}

/**
 * Pure averaging of a list of frame intervals (nanoseconds) into one plausibility-clamped
 * frames-per-second estimate — the actual "windowing/averaging logic" this task's brief asks to be
 * pure and unit-tested, kept apart from [FpsEstimator]'s `Choreographer` glue.
 *
 * ## Method: average the *periods*, then invert — not average of per-interval instantaneous fps
 *
 * Averaging frame *durations* first and inverting once at the end (rather than converting every
 * individual interval to an instantaneous fps value and averaging those) is the standard, more
 * correct approach for a rate computed from a sum of time-weighted events: it naturally weights
 * each frame's contribution by how long it actually took, so a single dropped/doubled-length frame
 * pulls the estimate down by the same amount of "extra time" it actually cost, rather than being
 * averaged in as one equally-weighted fps sample alongside many faster ones (which would understate
 * how much a drop actually affects perceived smoothness over the window).
 *
 * ## Guards
 *
 * - Intervals `<= 0` (zero — duplicate/impossible-precision timestamps — or negative — a
 *   non-monotonic input, see [frameIntervalsNanos]'s doc comment) are discarded before averaging;
 *   they don't correspond to real elapsed frame time and would otherwise corrupt the mean or divide
 *   by zero.
 * - Returns `null` (not a crash, not a misleading `0f`/`Infinity`) if [intervalsNanos] is empty, or
 *   if every entry was discarded by the guard above — "no plausible interval data this window",
 *   not an error.
 * - The result is clamped to `[0f, MAX_PLAUSIBLE_FPS]`. `MAX_PLAUSIBLE_FPS = 240f` is a documented
 *   judgment call (same "pick a defensible ceiling, document it" pattern as
 *   [ThermalZones.millidegreesOrDegreesToCelsius]'s `1000f` threshold): generous enough to never
 *   clip a legitimate reading on any known consumer display refresh rate (60/90/120/144 Hz), while
 *   still rejecting an obviously-bogus, wildly-inflated figure that a spurious near-zero interval
 *   (e.g. two frame callbacks reporting almost-identical timestamps due to a `Choreographer`
 *   quirk or a clock anomaly) would otherwise produce when inverted.
 */
fun averageFpsFromIntervalsNanos(intervalsNanos: List<Long>): Float? {
    val positiveIntervals = intervalsNanos.filter { it > 0L }
    if (positiveIntervals.isEmpty()) return null

    val meanIntervalNanos = positiveIntervals.sumOf { it }.toDouble() / positiveIntervals.size
    if (meanIntervalNanos <= 0.0) return null

    val fps = (NANOS_PER_SECOND / meanIntervalNanos).toFloat()
    return fps.coerceIn(0f, MAX_PLAUSIBLE_FPS)
}

private const val NANOS_PER_SECOND = 1_000_000_000.0
private const val MAX_PLAUSIBLE_FPS = 240f
