package com.peteybytes.sliver.service

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Plain-JVM tests for the extracted foreground-transition decision logic (see
 * `ForegroundTransitionResolver`'s doc comment for why this was pulled out of
 * `SliverAccessibilityService` — the base `AccessibilityService`/`AccessibilityEvent` classes are
 * real-device/emulator-only and can't be exercised here, but the actual "should we start/stop the
 * overlay" decision is pure and is fully covered here instead).
 */
class ForegroundTransitionResolverTest {

    private val ownPackage = "com.peteybytes.sliver"
    private val watched = setOf("com.retroarch", "org.dolphinemu.dolphinemu")

    private fun newResolver() = ForegroundTransitionResolver(ownPackageName = ownPackage)

    @Test
    fun `transition into a watched package triggers EnteredWatched`() {
        val resolver = newResolver()

        val result = resolver.onWindowStateChanged(
            packageName = "com.retroarch",
            isTransientWindow = false,
            watchedPackages = watched,
        )

        assertEquals(ForegroundTransition.EnteredWatched("com.retroarch"), result)
    }

    @Test
    fun `transition from a watched package to Home triggers LeftWatched`() {
        val resolver = newResolver()
        resolver.onWindowStateChanged("com.retroarch", isTransientWindow = false, watchedPackages = watched)

        val result = resolver.onWindowStateChanged(
            packageName = "com.android.launcher3",
            isTransientWindow = false,
            watchedPackages = watched,
        )

        assertEquals(ForegroundTransition.LeftWatched, result)
    }

    @Test
    fun `transition from a watched package to another unwatched app also triggers LeftWatched`() {
        val resolver = newResolver()
        resolver.onWindowStateChanged("org.dolphinemu.dolphinemu", isTransientWindow = false, watchedPackages = watched)

        val result = resolver.onWindowStateChanged(
            packageName = "com.android.settings",
            isTransientWindow = false,
            watchedPackages = watched,
        )

        assertEquals(ForegroundTransition.LeftWatched, result)
    }

    @Test
    fun `transient IME event does not cause a spurious transition`() {
        val resolver = newResolver()
        resolver.onWindowStateChanged("com.retroarch", isTransientWindow = false, watchedPackages = watched)

        val result = resolver.onWindowStateChanged(
            packageName = "com.google.android.inputmethod.latin",
            isTransientWindow = true,
            watchedPackages = watched,
        )

        assertEquals(ForegroundTransition.Ignored, result)
    }

    @Test
    fun `transient system dialog event does not cause a spurious transition`() {
        val resolver = newResolver()
        resolver.onWindowStateChanged("com.retroarch", isTransientWindow = false, watchedPackages = watched)

        val result = resolver.onWindowStateChanged(
            packageName = "android",
            isTransientWindow = true,
            watchedPackages = watched,
        )

        assertEquals(ForegroundTransition.Ignored, result)
    }

    @Test
    fun `own package event is always ignored even when not flagged transient`() {
        val resolver = newResolver()
        resolver.onWindowStateChanged("com.retroarch", isTransientWindow = false, watchedPackages = watched)

        val result = resolver.onWindowStateChanged(
            packageName = ownPackage,
            isTransientWindow = false,
            watchedPackages = watched,
        )

        assertEquals(ForegroundTransition.Ignored, result)
    }

    @Test
    fun `repeated events for the same already-current watched package do not re-trigger start`() {
        val resolver = newResolver()
        val first = resolver.onWindowStateChanged("com.retroarch", isTransientWindow = false, watchedPackages = watched)
        val second = resolver.onWindowStateChanged("com.retroarch", isTransientWindow = false, watchedPackages = watched)
        val third = resolver.onWindowStateChanged("com.retroarch", isTransientWindow = false, watchedPackages = watched)

        assertEquals(ForegroundTransition.EnteredWatched("com.retroarch"), first)
        assertEquals(ForegroundTransition.Ignored, second)
        assertEquals(ForegroundTransition.Ignored, third)
    }

    @Test
    fun `repeated events for the same already-current unwatched package do not re-trigger stop`() {
        val resolver = newResolver()
        resolver.onWindowStateChanged("com.retroarch", isTransientWindow = false, watchedPackages = watched)
        val leftFirst = resolver.onWindowStateChanged("com.android.launcher3", isTransientWindow = false, watchedPackages = watched)
        val leftSecond = resolver.onWindowStateChanged("com.android.launcher3", isTransientWindow = false, watchedPackages = watched)

        assertEquals(ForegroundTransition.LeftWatched, leftFirst)
        assertEquals(ForegroundTransition.Ignored, leftSecond)
    }

    @Test
    fun `null package name is ignored`() {
        val resolver = newResolver()

        val result = resolver.onWindowStateChanged(
            packageName = null,
            isTransientWindow = false,
            watchedPackages = watched,
        )

        assertEquals(ForegroundTransition.Ignored, result)
    }

    @Test
    fun `switching directly between two different watched apps triggers a new EnteredWatched`() {
        val resolver = newResolver()
        resolver.onWindowStateChanged("com.retroarch", isTransientWindow = false, watchedPackages = watched)

        val result = resolver.onWindowStateChanged(
            packageName = "org.dolphinemu.dolphinemu",
            isTransientWindow = false,
            watchedPackages = watched,
        )

        assertEquals(ForegroundTransition.EnteredWatched("org.dolphinemu.dolphinemu"), result)
    }

    @Test
    fun `transition between two unwatched apps with no prior watched app is ignored`() {
        val resolver = newResolver()
        resolver.onWindowStateChanged("com.android.launcher3", isTransientWindow = false, watchedPackages = watched)

        val result = resolver.onWindowStateChanged(
            packageName = "com.android.settings",
            isTransientWindow = false,
            watchedPackages = watched,
        )

        assertEquals(ForegroundTransition.Ignored, result)
    }
}
