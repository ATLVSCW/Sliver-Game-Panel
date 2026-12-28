package com.sliver.gamepanel.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ControllerTestLogTest {

    @Before
    fun setUp() {
        ControllerTestLog.enabled = true
        ControllerTestLog.clear()
        ControllerTestLog.bindings = "1. TAP buttons=A(96)\n"
    }

    @Test
    fun `copy lists the header, the buttons and the lines, then clears`() {
        ControllerTestLog.note(12_345L, "play key down A(96)")
        val text = ControllerTestLog.copyAndClear(13_000L, "header")
        assertTrue(text.startsWith("header\nbuttons set in the active profile:\n1. TAP buttons=A(96)\n"))
        assertTrue(text.contains("0012.345 play key down A(96)\n"))
        assertEquals(0, ControllerTestLog.size())
    }

    @Test
    fun `an empty record says so`() {
        val text = ControllerTestLog.copyAndClear(0L, "header")
        assertTrue(text.contains("(nothing recorded"))
    }

    @Test
    fun `only the newest lines are kept`() {
        repeat(ControllerTestLog.MAX_LINES + 5) { ControllerTestLog.note(it.toLong(), "line $it") }
        assertEquals(ControllerTestLog.MAX_LINES, ControllerTestLog.size())
        val text = ControllerTestLog.copyAndClear(0L, "header")
        assertTrue(!text.contains(" line 4\n"))
        assertTrue(text.contains(" line 5\n"))
    }

    @Test
    fun `nothing is recorded when it is off`() {
        ControllerTestLog.enabled = false
        ControllerTestLog.note(1L, "line")
        assertEquals(0, ControllerTestLog.size())
    }

    @Test
    fun `only test build names count as test builds`() {
        assertTrue(ControllerTestLog.isTestBuild("build-12"))
        assertTrue(!ControllerTestLog.isTestBuild("official-4"))
        assertTrue(!ControllerTestLog.isTestBuild(null))
    }
}
