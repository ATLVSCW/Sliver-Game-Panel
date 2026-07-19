package com.peteybytes.sliver.service

import android.view.KeyEvent
import com.peteybytes.sliver.data.model.Target
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JVM tests for the pure controller key-capture decision logic (ADR-0003 / task P4). Exactly
 * like `ForegroundTransitionResolverTest`, the Android-specific glue in
 * `SliverAccessibilityService.onKeyEvent` (the framework `KeyEvent` reads, the `return`-to-consume
 * behavior) can't run here, but the whole consume/pass-through + combo decision is pure and is
 * covered in full below.
 *
 * Only `KeyEvent`'s `KEYCODE_*`/`ACTION_*` **constants** are referenced — they are compile-time
 * `static final int` values inlined by the compiler, so no `KeyEvent` class is loaded at runtime
 * (which is what keeps these tests on the plain-JVM classpath, no Robolectric).
 */
class KeyCaptureResolverTest {

    private val A = KeyEvent.KEYCODE_BUTTON_A
    private val L1 = KeyEvent.KEYCODE_BUTTON_L1
    private val R1 = KeyEvent.KEYCODE_BUTTON_R1
    private val DPAD_UP = KeyEvent.KEYCODE_DPAD_UP
    private val VOLUME_UP = KeyEvent.KEYCODE_VOLUME_UP
    private val KEYBOARD_Q = KeyEvent.KEYCODE_Q

    private fun target(vararg keycodes: Int) = Target(keycodes = keycodes.toSet())

    private fun KeyCaptureResolver.down(
        keyCode: Int,
        mappingEnabled: Boolean = true,
        editorOpen: Boolean = false,
        targets: List<Target> = emptyList(),
    ) = onKeyEvent(keyCode, KeyEvent.ACTION_DOWN, mappingEnabled, editorOpen, targets)

    private fun KeyCaptureResolver.up(
        keyCode: Int,
        mappingEnabled: Boolean = true,
        editorOpen: Boolean = false,
        targets: List<Target> = emptyList(),
    ) = onKeyEvent(keyCode, KeyEvent.ACTION_UP, mappingEnabled, editorOpen, targets)

    // --- Mapping OFF: everything passes through (AC14) --------------------------------------------

    @Test
    fun `mapping off passes a bound key through`() {
        val resolver = KeyCaptureResolver()
        val single = target(A)

        val decision = resolver.down(A, mappingEnabled = false, targets = listOf(single))

        assertFalse(decision.consume)
        assertNull(decision.firedTarget)
    }

    @Test
    fun `mapping off passes both down and up of a bound key through`() {
        val resolver = KeyCaptureResolver()
        val single = target(A)

        assertFalse(resolver.down(A, mappingEnabled = false, targets = listOf(single)).consume)
        assertFalse(resolver.up(A, mappingEnabled = false, targets = listOf(single)).consume)
    }

    // --- Mapping ON: unbound keys pass, bound keys consume ----------------------------------------

    @Test
    fun `mapping on passes an unbound gamepad button through`() {
        val resolver = KeyCaptureResolver()
        val bound = target(L1)

        val decision = resolver.down(A, targets = listOf(bound))

        assertFalse(decision.consume)
        assertNull(decision.firedTarget)
    }

    @Test
    fun `mapping on consumes a bound single key and fires its target on down`() {
        val resolver = KeyCaptureResolver()
        val single = target(A)

        val decision = resolver.down(A, targets = listOf(single))

        assertTrue(decision.consume)
        assertEquals(single, decision.firedTarget)
    }

    @Test
    fun `bound single key up is consumed but fires nothing`() {
        val resolver = KeyCaptureResolver()
        val single = target(A)
        resolver.down(A, targets = listOf(single))

        val decision = resolver.up(A, targets = listOf(single))

        assertTrue(decision.consume)
        assertNull(decision.firedTarget)
    }

    @Test
    fun `bound D-pad key is consumed`() {
        val resolver = KeyCaptureResolver()
        val dpad = target(DPAD_UP)

        val decision = resolver.down(DPAD_UP, targets = listOf(dpad))

        assertTrue(decision.consume)
        assertEquals(dpad, decision.firedTarget)
    }

    // --- Combos: partial press consumes but does not fire; full chord fires -----------------------

    @Test
    fun `lone component of a bound combo is consumed but fires nothing`() {
        val resolver = KeyCaptureResolver()
        val combo = target(L1, R1)

        val decision = resolver.down(L1, targets = listOf(combo))

        assertTrue(decision.consume) // never leak half a combo to the emulator
        assertNull(decision.firedTarget) // ...but no tap until the chord completes
    }

    @Test
    fun `bound combo fires only once every component is down`() {
        val resolver = KeyCaptureResolver()
        val combo = target(L1, R1)

        val first = resolver.down(L1, targets = listOf(combo))
        val second = resolver.down(R1, targets = listOf(combo))

        assertTrue(first.consume)
        assertNull(first.firedTarget)
        assertTrue(second.consume)
        assertEquals(combo, second.firedTarget)
    }

    @Test
    fun `combo release in either order keeps consuming both components`() {
        val resolver = KeyCaptureResolver()
        val combo = target(L1, R1)
        resolver.down(L1, targets = listOf(combo))
        resolver.down(R1, targets = listOf(combo))

        // Release R1 first, then L1 — both are still bound components, so both are consumed.
        val upR1 = resolver.up(R1, targets = listOf(combo))
        val upL1 = resolver.up(L1, targets = listOf(combo))

        assertTrue(upR1.consume)
        assertNull(upR1.firedTarget)
        assertTrue(upL1.consume)
        assertNull(upL1.firedTarget)
    }

    @Test
    fun `re-pressing a combo after full release fires again`() {
        val resolver = KeyCaptureResolver()
        val combo = target(L1, R1)
        resolver.down(L1, targets = listOf(combo))
        assertEquals(combo, resolver.down(R1, targets = listOf(combo)).firedTarget)
        resolver.up(R1, targets = listOf(combo))
        resolver.up(L1, targets = listOf(combo))

        resolver.down(L1, targets = listOf(combo))
        val secondFire = resolver.down(R1, targets = listOf(combo))

        assertEquals(combo, secondFire.firedTarget)
    }

    @Test
    fun `auto-repeat down of a held key does not re-fire the tap`() {
        val resolver = KeyCaptureResolver()
        val single = target(A)

        val firstDown = resolver.down(A, targets = listOf(single))
        val repeatDown = resolver.down(A, targets = listOf(single)) // same key already held

        assertEquals(single, firstDown.firedTarget)
        assertTrue(repeatDown.consume) // still consumed
        assertNull(repeatDown.firedTarget) // ...but no second tap
    }

    // --- Non-gamepad keys are never consumed, even if somehow "bound" -----------------------------

    @Test
    fun `volume key is never consumed even if a target lists it`() {
        val resolver = KeyCaptureResolver()
        val malformed = target(VOLUME_UP)

        val decision = resolver.down(VOLUME_UP, targets = listOf(malformed))

        assertFalse(decision.consume)
        assertNull(decision.firedTarget)
    }

    @Test
    fun `keyboard key is never consumed`() {
        val resolver = KeyCaptureResolver()
        val bound = target(A)

        val decision = resolver.down(KEYBOARD_Q, targets = listOf(bound))

        assertFalse(decision.consume)
    }

    @Test
    fun `a combo pairing a gamepad button with a non-gamepad key can never complete`() {
        val resolver = KeyCaptureResolver()
        val malformedCombo = target(L1, VOLUME_UP)

        val l1 = resolver.down(L1, targets = listOf(malformedCombo))
        val vol = resolver.down(VOLUME_UP, targets = listOf(malformedCombo))

        assertTrue(l1.consume) // L1 is a bound gamepad component, consumed
        assertNull(l1.firedTarget)
        assertFalse(vol.consume) // volume never tracked/consumed, so the chord never completes
        assertNull(vol.firedTarget)
    }

    // --- Editor-open fully suspends the filter ----------------------------------------------------

    @Test
    fun `editor open passes a bound key through`() {
        val resolver = KeyCaptureResolver()
        val single = target(A)

        val decision = resolver.down(A, editorOpen = true, targets = listOf(single))

        assertFalse(decision.consume)
        assertNull(decision.firedTarget)
    }

    @Test
    fun `opening the editor mid-combo clears held state so no stale chord survives`() {
        val resolver = KeyCaptureResolver()
        val combo = target(L1, R1)

        // Press L1 during play (consumed, tracked).
        assertTrue(resolver.down(L1, targets = listOf(combo)).consume)
        // Editor opens; R1 arrives while suspended (passes through, and clears the held set).
        assertFalse(resolver.down(R1, editorOpen = true, targets = listOf(combo)).consume)
        // Editor closes; pressing R1 alone must NOT complete the combo (L1 was cleared).
        val r1AfterClose = resolver.down(R1, targets = listOf(combo))

        assertTrue(r1AfterClose.consume) // R1 is a bound component
        assertNull(r1AfterClose.firedTarget) // ...but the stale L1 is gone, so no fire
    }

    // --- Overlapping bindings & malformed targets -------------------------------------------------

    @Test
    fun `overlapping standalone and combo bindings fire first-match on the shared key`() {
        val resolver = KeyCaptureResolver()
        val standaloneL1 = target(L1)
        val comboL1R1 = target(L1, R1)

        val decision = resolver.down(L1, targets = listOf(standaloneL1, comboL1R1))

        assertTrue(decision.consume)
        assertEquals(standaloneL1, decision.firedTarget) // first fully-satisfied target wins
    }

    @Test
    fun `an empty-keycode target never fires and never consumes anything`() {
        val resolver = KeyCaptureResolver()
        val empty = target()

        val decision = resolver.down(A, targets = listOf(empty))

        assertFalse(decision.consume) // A is not a component of any target
        assertNull(decision.firedTarget)
    }

    @Test
    fun `no targets means every controller key passes through`() {
        val resolver = KeyCaptureResolver()

        assertFalse(resolver.down(A, targets = emptyList()).consume)
        assertFalse(resolver.down(L1, targets = emptyList()).consume)
        assertFalse(resolver.down(DPAD_UP, targets = emptyList()).consume)
    }

    @Test
    fun `reset clears held state so a subsequent partial combo does not complete`() {
        val resolver = KeyCaptureResolver()
        val combo = target(L1, R1)
        resolver.down(L1, targets = listOf(combo))

        resolver.reset()

        val r1 = resolver.down(R1, targets = listOf(combo))
        assertTrue(r1.consume)
        assertNull(r1.firedTarget) // L1 was reset away, chord incomplete
    }
}
