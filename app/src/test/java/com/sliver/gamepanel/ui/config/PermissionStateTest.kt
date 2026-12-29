package com.sliver.gamepanel.ui.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [parseEnabledAccessibilityServices], the pure-Kotlin parser for Android's
 * colon-separated `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES` string. This format is easy to
 * get subtly wrong (colon-separated list, nullable/empty when nothing is enabled, incidental
 * whitespace), so it's covered directly here rather than only indirectly via the (untestable
 * without Robolectric/instrumentation) [isSliverAccessibilityServiceEnabled] wrapper.
 */
class PermissionStateTest {

    private val sliver = ACCESSIBILITY_SERVICE_COMPONENT

    @Test
    fun `null setting means not enabled`() {
        assertFalse(parseEnabledAccessibilityServices(null, sliver))
    }

    @Test
    fun `empty setting means not enabled`() {
        assertFalse(parseEnabledAccessibilityServices("", sliver))
    }

    @Test
    fun `exact single-entry match is enabled`() {
        assertTrue(parseEnabledAccessibilityServices(sliver, sliver))
    }

    @Test
    fun `component present among multiple colon-separated entries is enabled`() {
        val setting = "com.google.android.marvin.talkback/.TalkBackService:$sliver:com.other.app/.SomeService"
        assertTrue(parseEnabledAccessibilityServices(setting, sliver))
    }

    @Test
    fun `component present at start of list is enabled`() {
        val setting = "$sliver:com.other.app/.SomeService"
        assertTrue(parseEnabledAccessibilityServices(setting, sliver))
    }

    @Test
    fun `component present at end of list is enabled`() {
        val setting = "com.other.app/.SomeService:$sliver"
        assertTrue(parseEnabledAccessibilityServices(setting, sliver))
    }

    @Test
    fun `component absent from list is not enabled`() {
        val setting = "com.google.android.marvin.talkback/.TalkBackService:com.other.app/.SomeService"
        assertFalse(parseEnabledAccessibilityServices(setting, sliver))
    }

    @Test
    fun `unrelated single entry is not enabled`() {
        assertFalse(parseEnabledAccessibilityServices("com.other.app/.SomeService", sliver))
    }

    @Test
    fun `incidental whitespace around an entry is tolerated`() {
        val setting = "com.other.app/.SomeService: $sliver "
        assertTrue(parseEnabledAccessibilityServices(setting, sliver))
    }

    @Test
    fun `match is case-insensitive`() {
        val setting = sliver.uppercase()
        assertTrue(parseEnabledAccessibilityServices(setting, sliver))
    }

    @Test
    fun `partial substring match is not sufficient`() {
        // Guards against a naive `contains` check: a component name that is merely a substring
        // of an entry (or vice versa) must not be treated as a match.
        val setting = "$sliver.Extra:some.other/.Thing"
        assertFalse(parseEnabledAccessibilityServices(setting, sliver))
    }

    // ---- withAccessibilityServiceAdded: add only, never touch another app's entry ----

    private val shortForm = "com.sliver.gamepanel/.service.SliverAccessibilityService"

    @Test
    fun `adding to a null setting gives just this service`() {
        assertEquals(sliver, withAccessibilityServiceAdded(null, sliver))
    }

    @Test
    fun `adding to an empty setting gives just this service`() {
        assertEquals(sliver, withAccessibilityServiceAdded("", sliver))
    }

    @Test
    fun `adding keeps every other entry exactly as written and in order`() {
        val others = "com.google.android.marvin.talkback/.TalkBackService:com.other.app/com.other.app.SomeService"
        assertEquals("$others:$sliver", withAccessibilityServiceAdded(others, sliver))
    }

    @Test
    fun `already present leaves the setting unchanged`() {
        val setting = "com.other.app/.SomeService:$sliver:com.third.app/.Another"
        assertEquals(setting, withAccessibilityServiceAdded(setting, sliver))
    }

    @Test
    fun `already present in the short form leaves the setting unchanged`() {
        val setting = "com.other.app/.SomeService:$shortForm"
        assertEquals(setting, withAccessibilityServiceAdded(setting, sliver))
    }

    @Test
    fun `a trailing colon does not leave an empty entry`() {
        assertEquals("com.other.app/.SomeService:$sliver", withAccessibilityServiceAdded("com.other.app/.SomeService:", sliver))
    }

    @Test
    fun `a similar name from another app is not mistaken for this service`() {
        val setting = "com.sliver.gamepanel.other/com.sliver.gamepanel.service.SliverAccessibilityService"
        assertEquals("$setting:$sliver", withAccessibilityServiceAdded(setting, sliver))
    }
}
