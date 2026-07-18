package com.peteybytes.sliver.ui.config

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
}
