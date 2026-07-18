package com.peteybytes.sliver.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Plain-JVM tests for [TelemetrySampler]'s extracted pure logic (task 11):
 * [cpuPercentFromStatLines] (`/proc/stat` delta math) and [ramPercentOf]. Deliberately exercised
 * against plain strings/longs, not a real `/proc/stat` file or a real `ActivityManager` — see
 * [TelemetrySampler]'s class doc comment on why file I/O and parsing/math are split apart.
 */
class TelemetrySamplerTest {

    // ---- cpuPercentFromStatLines ----

    @Test
    fun `computes expected percent for a moderate-load delta`() {
        // user nice system idle iowait — hand-computed:
        // prevTotal=1000, currTotal=1350, totalDelta=350
        // prevIdle=700+100=800, currIdle=800+150=950, idleDelta=150
        // busy=350-150=200 -> 200/350*100 = 57.142857...%
        val prev = "cpu  100 0 100 700 100 0 0 0 0 0"
        val curr = "cpu  200 0 200 800 150 0 0 0 0 0"
        val percent = cpuPercentFromStatLines(prev, curr)
        assertEquals(57.142857f, percent!!, 0.01f)
    }

    @Test
    fun `computes expected percent for a high-load delta`() {
        // prevTotal=10500, currTotal=10700, totalDelta=200
        // prevIdle=9000, currIdle=9050, idleDelta=50 -> busy=150 -> 150/200*100 = 75%
        val prev = "cpu  1000 0 500 9000 0 0 0 0 0 0"
        val curr = "cpu  1100 0 550 9050 0 0 0 0 0 0"
        val percent = cpuPercentFromStatLines(prev, curr)
        assertEquals(75.0f, percent!!, 0.01f)
    }

    @Test
    fun `computes expected percent for a near-idle delta`() {
        // prevTotal=1000, currTotal=1010 (only idle advanced), totalDelta=10
        // prevIdle=900, currIdle=910, idleDelta=10 -> busy=0 -> 0%
        val prev = "cpu  50 0 50 900 0 0 0 0 0 0"
        val curr = "cpu  50 0 50 910 0 0 0 0 0 0"
        val percent = cpuPercentFromStatLines(prev, curr)
        assertEquals(0.0f, percent!!, 0.01f)
    }

    @Test
    fun `zero total delta (identical snapshots) returns null instead of dividing by zero`() {
        val line = "cpu  100 0 100 700 100 0 0 0 0 0"
        assertNull(cpuPercentFromStatLines(line, line))
    }

    @Test
    fun `line not starting with cpu returns null`() {
        val prev = "cpu0 100 0 100 700 100 0 0 0 0 0"
        val curr = "cpu0 200 0 200 800 150 0 0 0 0 0"
        assertNull(cpuPercentFromStatLines(prev, curr))
    }

    @Test
    fun `malformed line with too few fields returns null`() {
        val prev = "cpu  100 200"
        val curr = "cpu  150 250"
        assertNull(cpuPercentFromStatLines(prev, curr))
    }

    @Test
    fun `iowait is folded into idle per the more accurate convention`() {
        // Only iowait advances; user/nice/system/idle unchanged. Should read as ~0% busy, not 100%.
        val prev = "cpu  100 0 100 700 0 0 0 0 0 0"
        val curr = "cpu  100 0 100 700 50 0 0 0 0 0"
        val percent = cpuPercentFromStatLines(prev, curr)
        assertEquals(0.0f, percent!!, 0.01f)
    }

    @Test
    fun `result is clamped within 0 to 100`() {
        // Pathological input where idle decreases (shouldn't happen on a real counter, but the
        // clamp should still hold rather than returning a value outside 0..100).
        val prev = "cpu  100 0 100 900 0 0 0 0 0 0"
        val curr = "cpu  300 0 100 900 0 0 0 0 0 0"
        val percent = cpuPercentFromStatLines(prev, curr)
        assertEquals(100.0f, percent!!, 0.01f)
    }

    // ---- ramPercentOf ----

    @Test
    fun `ramPercentOf computes a simple half-used ratio`() {
        assertEquals(50.0f, ramPercentOf(usedBytes = 500L, totalBytes = 1000L), 0.01f)
    }

    @Test
    fun `ramPercentOf handles a realistic byte count matching the placeholder scale`() {
        // ~5.3GB used of ~12GB total (matches the shelf placeholder's scale, task 10) -> ~44%
        val used = (5.3 * 1024 * 1024 * 1024).toLong()
        val total = (12.0 * 1024 * 1024 * 1024).toLong()
        assertEquals(44.16f, ramPercentOf(used, total), 0.5f)
    }

    @Test
    fun `ramPercentOf returns zero for a non-positive total rather than dividing by zero`() {
        assertEquals(0.0f, ramPercentOf(usedBytes = 100L, totalBytes = 0L), 0.001f)
    }
}
