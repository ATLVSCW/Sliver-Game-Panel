package com.peteybytes.sliver.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Plain-JVM tests for [frameIntervalsNanos] / [averageFpsFromIntervalsNanos] — the pure
 * frame-interval math extracted out of [FpsEstimator]'s `Choreographer` glue (task 12). No
 * `Choreographer`/Android framework type is exercised here; those can't run outside an
 * instrumented/device environment (see the task note in `specs/sliver/tasks.md`), so this suite
 * covers exactly what's testable: timestamp-to-interval conversion and interval-to-fps averaging.
 */
class FpsEstimatorTest {

    // ---- frameIntervalsNanos ----

    @Test
    fun `frameIntervalsNanos returns empty list for fewer than two timestamps`() {
        assertEquals(emptyList<Long>(), frameIntervalsNanos(emptyList()))
        assertEquals(emptyList<Long>(), frameIntervalsNanos(listOf(1_000L)))
    }

    @Test
    fun `frameIntervalsNanos computes consecutive deltas for monotonic timestamps`() {
        // Three frames 16ms apart (in nanoseconds, using round numbers for a clean hand-check).
        val timestamps = listOf(0L, 16_000_000L, 32_000_000L)
        assertEquals(listOf(16_000_000L, 16_000_000L), frameIntervalsNanos(timestamps))
    }

    @Test
    fun `frameIntervalsNanos preserves a negative interval for non-monotonic input`() {
        // Not expected from a real Choreographer, but defensively not filtered at this layer —
        // averageFpsFromIntervalsNanos is responsible for discarding non-positive intervals.
        val timestamps = listOf(2_000L, 1_000L)
        assertEquals(listOf(-1_000L), frameIntervalsNanos(timestamps))
    }

    @Test
    fun `frameIntervalsNanos handles a longer realistic sequence`() {
        val timestamps = listOf(0L, 10L, 25L, 25L, 40L)
        assertEquals(listOf(10L, 15L, 0L, 15L), frameIntervalsNanos(timestamps))
    }

    // ---- averageFpsFromIntervalsNanos: steady-state ----

    @Test
    fun `averageFpsFromIntervalsNanos reports plausible near-60fps for steady 16point67ms intervals`() {
        // 1e9 / 60 = 16,666,666.67ns per frame; using the rounded 16_666_667ns integer interval.
        val steadyIntervals = List(9) { 16_666_667L }
        val fps = averageFpsFromIntervalsNanos(steadyIntervals)
        assertEquals(60.0f, fps!!, 0.01f)
    }

    @Test
    fun `averageFpsFromIntervalsNanos reports plausible near-120fps for steady 8point33ms intervals`() {
        // 1e9 / 120 = 8,333,333.33ns per frame.
        val steadyIntervals = List(12) { 8_333_333L }
        val fps = averageFpsFromIntervalsNanos(steadyIntervals)
        assertEquals(120.0f, fps!!, 0.01f)
    }

    // ---- averageFpsFromIntervalsNanos: dropped frames lower the estimate ----

    @Test
    fun `averageFpsFromIntervalsNanos reports a lower fps when frames are dropped`() {
        // 4 normal 60fps-cadence intervals (16,666,667ns) + 1 doubled-length dropped-frame interval
        // (33,333,334ns). Hand computation:
        //   sum = 4*16,666,667 + 33,333,334 = 66,666,668 + 33,333,334 = 100,000,002
        //   mean = 100,000,002 / 5 = 20,000,000.4ns
        //   fps  = 1e9 / 20,000,000.4 = 49.999999... ~ 50.0
        val intervalsWithOneDrop = List(4) { 16_666_667L } + listOf(33_333_334L)
        val fps = averageFpsFromIntervalsNanos(intervalsWithOneDrop)
        assertEquals(50.0f, fps!!, 0.01f)
        // Confirms the dropped-frame case reads lower than an all-steady-60fps window.
        val steadyFps = averageFpsFromIntervalsNanos(List(5) { 16_666_667L })!!
        assert(fps < steadyFps) { "expected dropped-frame fps ($fps) < steady fps ($steadyFps)" }
    }

    @Test
    fun `averageFpsFromIntervalsNanos reports a much lower fps for repeated severe drops`() {
        // Every interval is 3x a normal 60fps frame (effectively ~20fps sustained).
        val severelyDropped = List(6) { 50_000_000L } // 1e9 / 50_000_000 = 20.0fps
        val fps = averageFpsFromIntervalsNanos(severelyDropped)
        assertEquals(20.0f, fps!!, 0.01f)
    }

    // ---- averageFpsFromIntervalsNanos: guards for degenerate input ----

    @Test
    fun `averageFpsFromIntervalsNanos returns null for an empty interval list`() {
        assertNull(averageFpsFromIntervalsNanos(emptyList()))
    }

    @Test
    fun `averageFpsFromIntervalsNanos returns null when every interval is zero or negative`() {
        assertNull(averageFpsFromIntervalsNanos(listOf(0L, 0L, -5L, -100L)))
    }

    @Test
    fun `averageFpsFromIntervalsNanos discards zero and negative intervals but keeps positive ones`() {
        // A single valid 60fps-cadence interval mixed with garbage zero/negative entries — the
        // garbage should be filtered out, not corrupt the mean or crash on a divide-by-zero.
        val mixed = listOf(0L, -1_000L, 16_666_667L)
        val fps = averageFpsFromIntervalsNanos(mixed)
        assertEquals(60.0f, fps!!, 0.01f)
    }

    // ---- averageFpsFromIntervalsNanos: plausibility clamp ----

    @Test
    fun `averageFpsFromIntervalsNanos clamps an implausibly tiny interval to the fps ceiling`() {
        // A 1ns interval would invert to 1e9 fps, physically impossible for any real display —
        // must be clamped to the documented MAX_PLAUSIBLE_FPS ceiling (240f), not returned raw.
        val fps = averageFpsFromIntervalsNanos(listOf(1L))
        assertEquals(240.0f, fps!!, 0.001f)
    }

    @Test
    fun `averageFpsFromIntervalsNanos never returns a value below zero`() {
        // All valid (positive) intervals always invert to a non-negative fps; this is a defensive
        // assertion that the coerceIn lower bound is genuinely 0f, not accidentally omitted.
        val fps = averageFpsFromIntervalsNanos(listOf(16_666_667L))!!
        assert(fps >= 0f) { "fps ($fps) must never be negative" }
    }
}
