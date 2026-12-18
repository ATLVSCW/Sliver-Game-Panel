package com.sliver.gamepanel.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Plain-JVM tests for [StickTestLog]. */
class StickTestLogTest {

    @Before
    fun setUp() = StickTestLog.clear()

    @Test
    fun `first reading is written with its lag`() {
        StickTestLog.stick(now = 1_000L, eventTime = 996L, x = 0.5f, y = 0f, batched = 0, deadZone = 0.12f)

        val text = StickTestLog.copyAndClear(2_000L, "header")

        assertTrue(text, text.contains("0001.000 stick 50% x=0.50 y=0.00 gap=0 lag=4"))
    }

    @Test
    fun `small changes are counted, then reported on the next written line`() {
        StickTestLog.stick(1_000L, 1_000L, 0.50f, 0f, 0, 0.12f)
        StickTestLog.stick(1_010L, 1_008L, 0.52f, 0f, 0, 0.12f) // left out
        StickTestLog.stick(1_030L, 1_021L, 0.54f, 0f, 0, 0.12f) // left out
        StickTestLog.stick(1_040L, 1_039L, 0.70f, 0f, 0, 0.12f) // moved enough: written

        assertEquals(2, StickTestLog.size())
        val text = StickTestLog.copyAndClear(2_000L, "header")
        assertTrue(text, text.contains("(left out 2, longest gap 20, longest lag 9)"))
    }

    @Test
    fun `a reading after a quiet gap is always written`() {
        StickTestLog.stick(1_000L, 1_000L, 0.50f, 0f, 0, 0.12f)
        StickTestLog.stick(1_600L, 1_599L, 0.51f, 0f, 0, 0.12f)

        val text = StickTestLog.copyAndClear(2_000L, "header")
        assertTrue(text, text.contains("gap=600 lag=1"))
    }

    @Test
    fun `going back inside the dead zone is always written as center`() {
        StickTestLog.stick(1_000L, 1_000L, 0.15f, 0f, 0, 0.12f)
        StickTestLog.stick(1_010L, 1_010L, 0.10f, 0f, 0, 0.12f)

        val text = StickTestLog.copyAndClear(2_000L, "header")
        assertTrue(text, text.contains("stick center 10%"))
    }

    @Test
    fun `copying clears the record and an empty record says so`() {
        StickTestLog.note(1_000L, "left click down")
        val first = StickTestLog.copyAndClear(2_000L, "header")
        val second = StickTestLog.copyAndClear(3_000L, "header")

        assertTrue(first.contains("left click down"))
        assertTrue(first.startsWith("header\n"))
        assertEquals(0, StickTestLog.size())
        assertTrue(second.contains("nothing recorded"))
    }

    @Test
    fun `only the newest lines are kept`() {
        repeat(StickTestLog.MAX_LINES + 50) { StickTestLog.note(it.toLong(), "note $it") }

        assertEquals(StickTestLog.MAX_LINES, StickTestLog.size())
        val text = StickTestLog.copyAndClear(0L, "header")
        assertTrue(!text.contains("note 49\n"))
        assertTrue(text.contains("note 50\n"))
    }
}
