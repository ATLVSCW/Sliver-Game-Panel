package com.peteybytes.sliver.telemetry

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Plain-JVM tests for [TelemetrySampler]'s extracted pure logic (task 11): [ramPercentOf].
 * Deliberately exercised against plain longs, not a real `ActivityManager` — see
 * [TelemetrySampler]'s class doc comment on why file I/O and parsing/math are split apart.
 */
class TelemetrySamplerTest {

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
