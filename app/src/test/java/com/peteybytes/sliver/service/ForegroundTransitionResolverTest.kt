package com.peteybytes.sliver.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JVM tests for the extracted foreground-transition decision logic (see
 * `ForegroundTransitionResolver`'s doc comment for why this was pulled out of
 * `SliverAccessibilityService` — the base `AccessibilityService`/`AccessibilityEvent` classes are
 * real-device/emulator-only and can't be exercised here, but the actual "should we start/stop the
 * overlay" decision is pure and is fully covered here instead).
 *
 * Task 19 (`specs/sliver/review.md` Finding 1) added a grace window on leaving a watched package:
 * [ForegroundTransitionResolver.onWindowStateChanged] no longer returns
 * [ForegroundTransition.LeftWatched] directly — it returns [ForegroundTransition.PendingLeftWatched]
 * and the confirm/self-heal decision is made later by
 * [ForegroundTransitionResolver.resolveGraceExpiry]. No real waiting is needed to test this: the
 * resolver never touches a clock itself, it only hands the caller a millisecond duration as data —
 * so these tests just call `resolveGraceExpiry` directly with whatever inputs a real grace-window
 * expiry would have produced.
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
    fun `transition from a watched package to Home is deferred as a pending leave, then confirmed`() {
        val resolver = newResolver()
        resolver.onWindowStateChanged("com.retroarch", isTransientWindow = false, watchedPackages = watched)

        val pending = resolver.onWindowStateChanged(
            packageName = "com.android.launcher3",
            isTransientWindow = false,
            watchedPackages = watched,
        )
        assertTrue(pending is ForegroundTransition.PendingLeftWatched)
        val token = (pending as ForegroundTransition.PendingLeftWatched).token

        // Grace expiry resamples the true foreground and it's still Home (not watched): confirmed.
        val expiry = resolver.resolveGraceExpiry(
            token = token,
            currentForegroundPackage = "com.android.launcher3",
            watchedPackages = watched,
        )
        assertEquals(ForegroundTransition.LeftWatched, expiry)
    }

    @Test
    fun `transition from a watched package to another unwatched app is deferred, then confirmed`() {
        val resolver = newResolver()
        resolver.onWindowStateChanged("org.dolphinemu.dolphinemu", isTransientWindow = false, watchedPackages = watched)

        val pending = resolver.onWindowStateChanged(
            packageName = "com.android.settings",
            isTransientWindow = false,
            watchedPackages = watched,
        )
        assertTrue(pending is ForegroundTransition.PendingLeftWatched)
        val token = (pending as ForegroundTransition.PendingLeftWatched).token

        val expiry = resolver.resolveGraceExpiry(
            token = token,
            currentForegroundPackage = "com.android.settings",
            watchedPackages = watched,
        )
        assertEquals(ForegroundTransition.LeftWatched, expiry)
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
    fun `repeated events for the same already-current unwatched package do not spawn a second pending leave`() {
        val resolver = newResolver()
        resolver.onWindowStateChanged("com.retroarch", isTransientWindow = false, watchedPackages = watched)
        val leftFirst = resolver.onWindowStateChanged("com.android.launcher3", isTransientWindow = false, watchedPackages = watched)
        val leftSecond = resolver.onWindowStateChanged("com.android.launcher3", isTransientWindow = false, watchedPackages = watched)

        assertTrue(leftFirst is ForegroundTransition.PendingLeftWatched)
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

    // ---- Task 19: leave grace window ----

    @Test
    fun `edge-swipe repro - a momentary real systemui hop self-heals when the watched app returns before grace expiry`() {
        val resolver = newResolver()
        resolver.onWindowStateChanged("com.retroarch", isTransientWindow = false, watchedPackages = watched)

        // Edge-swipe races systemui into the foreground momentarily; not flagged transient by
        // isTransientWindow (real window, just short-lived).
        val pending = resolver.onWindowStateChanged(
            packageName = "com.android.systemui",
            isTransientWindow = false,
            watchedPackages = watched,
        )
        assertTrue("expected a deferred pending leave, not an immediate LeftWatched", pending is ForegroundTransition.PendingLeftWatched)
        val staleToken = (pending as ForegroundTransition.PendingLeftWatched).token

        // The gesture completes and the watched app is genuinely still/again foreground before the
        // grace window elapses: a real corroborating event arrives.
        val reentry = resolver.onWindowStateChanged(
            packageName = "com.retroarch",
            isTransientWindow = false,
            watchedPackages = watched,
        )
        assertEquals(ForegroundTransition.EnteredWatched("com.retroarch"), reentry)

        // The (now-stale) scheduled grace check for the systemui hop must be a no-op — it must NOT
        // tear the overlay down out from under the just-restored watched app.
        val staleExpiry = resolver.resolveGraceExpiry(
            token = staleToken,
            currentForegroundPackage = "com.retroarch",
            watchedPackages = watched,
        )
        assertEquals(ForegroundTransition.Ignored, staleExpiry)
    }

    @Test
    fun `back-nav repro - a phantom trailing settings event self-heals via resample even with no corroborating event`() {
        val resolver = newResolver()
        // Chrome is already genuinely foreground (the earlier Settings -> Chrome transition already
        // fired its own EnteredWatched, immediate and undebounced).
        resolver.onWindowStateChanged("com.android.chrome", isTransientWindow = false, watchedPackages = setOf("com.android.chrome"))

        // A stale/duplicate TYPE_WINDOW_STATE_CHANGED trailing the back-nav animation reports
        // com.android.settings again, even though Chrome never actually left the foreground.
        val pending = resolver.onWindowStateChanged(
            packageName = "com.android.settings",
            isTransientWindow = false,
            watchedPackages = setOf("com.android.chrome"),
        )
        assertTrue(pending is ForegroundTransition.PendingLeftWatched)
        val token = (pending as ForegroundTransition.PendingLeftWatched).token

        // Crucially, NO further accessibility event ever arrives (Chrome never left, so the OS never
        // fires another WINDOW_STATE_CHANGED). The grace-expiry recheck actively resamples the true
        // current foreground (e.g. via rootInActiveWindow) instead of waiting for an event, and finds
        // Chrome is what's actually there.
        val expiry = resolver.resolveGraceExpiry(
            token = token,
            currentForegroundPackage = "com.android.chrome",
            watchedPackages = setOf("com.android.chrome"),
        )
        assertEquals(ForegroundTransition.Ignored, expiry)
    }

    @Test
    fun `a third package interposing before grace expiry re-arms a fresh pending leave rather than dropping it`() {
        val resolver = newResolver()
        resolver.onWindowStateChanged("com.retroarch", isTransientWindow = false, watchedPackages = watched)

        val firstPending = resolver.onWindowStateChanged("com.android.settings", isTransientWindow = false, watchedPackages = watched)
        assertTrue(firstPending is ForegroundTransition.PendingLeftWatched)
        val firstToken = (firstPending as ForegroundTransition.PendingLeftWatched).token

        // Before that grace window elapses, the user moves on again to a third, still-unwatched app.
        val secondPending = resolver.onWindowStateChanged("com.android.launcher3", isTransientWindow = false, watchedPackages = watched)
        assertTrue(secondPending is ForegroundTransition.PendingLeftWatched)
        val secondToken = (secondPending as ForegroundTransition.PendingLeftWatched).token
        assertTrue("expected a fresh token, not a reused/stale one", secondToken != firstToken)

        // The now-superseded first token's (late) recheck must be a no-op.
        val staleExpiry = resolver.resolveGraceExpiry(firstToken, "com.android.launcher3", watched)
        assertEquals(ForegroundTransition.Ignored, staleExpiry)

        // But the genuine leave must still eventually be confirmed via the fresh token — it must not
        // have been silently dropped just because a package hopped in between.
        val confirmedExpiry = resolver.resolveGraceExpiry(secondToken, "com.android.launcher3", watched)
        assertEquals(ForegroundTransition.LeftWatched, confirmedExpiry)
    }

    @Test
    fun `grace expiry with an unresolvable current foreground package fails open to a confirmed leave`() {
        val resolver = newResolver()
        resolver.onWindowStateChanged("com.retroarch", isTransientWindow = false, watchedPackages = watched)
        val pending = resolver.onWindowStateChanged("com.android.settings", isTransientWindow = false, watchedPackages = watched)
        val token = (pending as ForegroundTransition.PendingLeftWatched).token

        // e.g. rootInActiveWindow returned null (degraded OEM build, or the window already closed).
        val expiry = resolver.resolveGraceExpiry(token, null, watched)

        assertEquals(ForegroundTransition.LeftWatched, expiry)
    }

    @Test
    fun `grace expiry for a token that was never issued is a safe no-op`() {
        val resolver = newResolver()
        resolver.onWindowStateChanged("com.retroarch", isTransientWindow = false, watchedPackages = watched)

        val expiry = resolver.resolveGraceExpiry(token = 12345, currentForegroundPackage = "com.android.launcher3", watchedPackages = watched)

        assertEquals(ForegroundTransition.Ignored, expiry)
    }

    @Test
    fun `grace expiry token zero is always a no-op (sentinel for no pending leave)`() {
        val resolver = newResolver()
        resolver.onWindowStateChanged("com.retroarch", isTransientWindow = false, watchedPackages = watched)

        val expiry = resolver.resolveGraceExpiry(token = 0, currentForegroundPackage = "com.android.launcher3", watchedPackages = watched)

        assertEquals(ForegroundTransition.Ignored, expiry)
    }

    @Test
    fun `self-healing via grace expiry to a different watched app than the one originally left counts as watched`() {
        val resolver = newResolver()
        resolver.onWindowStateChanged("com.retroarch", isTransientWindow = false, watchedPackages = watched)
        val pending = resolver.onWindowStateChanged("com.android.settings", isTransientWindow = false, watchedPackages = watched)
        val token = (pending as ForegroundTransition.PendingLeftWatched).token

        // By the time we resample, a *different* watched app is what's actually foreground.
        val expiry = resolver.resolveGraceExpiry(token, "org.dolphinemu.dolphinemu", watched)

        assertEquals(ForegroundTransition.Ignored, expiry)

        // And the resolver's state is reconciled to it: a repeat event for that package is a no-op,
        // not a fresh EnteredWatched.
        val repeat = resolver.onWindowStateChanged("org.dolphinemu.dolphinemu", isTransientWindow = false, watchedPackages = watched)
        assertEquals(ForegroundTransition.Ignored, repeat)
    }

    @Test
    fun `pending leave carries the configured grace duration`() {
        val resolver = newResolver()
        resolver.onWindowStateChanged("com.retroarch", isTransientWindow = false, watchedPackages = watched)

        val pending = resolver.onWindowStateChanged("com.android.settings", isTransientWindow = false, watchedPackages = watched)

        assertTrue(pending is ForegroundTransition.PendingLeftWatched)
        assertTrue("grace window should be a short, positive duration", (pending as ForegroundTransition.PendingLeftWatched).graceMillis in 1..5000)
    }
}
