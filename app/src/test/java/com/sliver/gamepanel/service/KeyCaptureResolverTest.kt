package com.sliver.gamepanel.service

import android.view.KeyEvent
import com.sliver.gamepanel.data.model.Target
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JVM tests for the pure controller key-capture decision logic (ADR-0003 / task P4). The
 * Android-specific glue in `SliverAccessibilityService.onKeyEvent` (the framework `KeyEvent` reads,
 * the `return`-to-consume behavior) can't run here, but the whole consume/pass-through + combo
 * decision is pure and is covered in full below.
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
    private val BACK = KeyEvent.KEYCODE_BACK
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

    // --- Non-bindable keys are never consumed, even if somehow "bound" -----------------------------

    @Test
    fun `back key is never consumed even if a target lists it`() {
        val resolver = KeyCaptureResolver()
        val malformed = target(BACK)

        val decision = resolver.down(BACK, targets = listOf(malformed))

        assertFalse(decision.consume)
        assertNull(decision.firedTarget)
    }

    @Test
    fun `bound unlisted controller button is consumed and fires its target`() {
        val resolver = KeyCaptureResolver()
        val unlisted = 300 // not a standard keycode, like an extra button in a controller's middle
        val bound = target(unlisted)

        val down = resolver.down(unlisted, targets = listOf(bound))
        val up = resolver.up(unlisted, targets = listOf(bound))

        assertTrue(down.consume)
        assertEquals(bound, down.firedTarget)
        assertTrue(up.consume)
        assertEquals(listOf(bound), up.releasedTargets)
    }

    @Test
    fun `unbound unlisted key passes through`() {
        val resolver = KeyCaptureResolver()

        val decision = resolver.down(300, targets = listOf(target(A)))

        assertFalse(decision.consume)
        assertNull(decision.firedTarget)
    }

    @Test
    fun `unbound keyboard key passes through`() {
        val resolver = KeyCaptureResolver()
        val bound = target(A)

        val decision = resolver.down(KEYBOARD_Q, targets = listOf(bound))

        assertFalse(decision.consume)
        assertNull(decision.firedTarget)
    }

    @Test
    fun `bound keyboard key is consumed and fires its target`() {
        val resolver = KeyCaptureResolver()
        val bound = target(KEYBOARD_Q)

        val down = resolver.down(KEYBOARD_Q, targets = listOf(bound))
        val up = resolver.up(KEYBOARD_Q, targets = listOf(bound))

        assertTrue(down.consume)
        assertEquals(bound, down.firedTarget)
        assertTrue(up.consume)
        assertEquals(listOf(bound), up.releasedTargets)
    }

    @Test
    fun `combo of a controller button and a keyboard key completes`() {
        val resolver = KeyCaptureResolver()
        val combo = target(L1, KEYBOARD_Q)

        val l1 = resolver.down(L1, targets = listOf(combo))
        val q = resolver.down(KEYBOARD_Q, targets = listOf(combo))

        assertNull(l1.firedTarget)
        assertEquals(combo, q.firedTarget)
    }

    @Test
    fun `bound keyboard key passes through while a text box is open`() {
        val resolver = KeyCaptureResolver()
        val bound = target(KEYBOARD_Q)

        val decision = resolver.down(KEYBOARD_Q, editorOpen = true, targets = listOf(bound))

        assertFalse(decision.consume)
        assertNull(decision.firedTarget)
    }

    @Test
    fun `a combo pairing a gamepad button with a non-bindable key can never complete`() {
        val resolver = KeyCaptureResolver()
        val malformedCombo = target(L1, BACK)

        val l1 = resolver.down(L1, targets = listOf(malformedCombo))
        val back = resolver.down(BACK, targets = listOf(malformedCombo))

        assertTrue(l1.consume) // L1 is a bound gamepad component, consumed
        assertNull(l1.firedTarget)
        assertFalse(back.consume) // Back is never tracked/consumed, so the chord never completes
        assertNull(back.firedTarget)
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

    // --- Press-and-hold: the release edge ---------------------------------------------------------
    //
    // The invariant these cover: every fired target is reported released exactly once. A miss strands
    // a synthetic pointer down on the screen, so the release paths matter as much as the fire paths.

    @Test
    fun `releasing a single-key binding reports it released`() {
        val resolver = KeyCaptureResolver()
        val single = target(A)
        assertEquals(single, resolver.down(A, targets = listOf(single)).firedTarget)

        val decision = resolver.up(A, targets = listOf(single))

        assertTrue(decision.consume)
        assertEquals(listOf(single), decision.releasedTargets)
    }

    @Test
    fun `press reports no release and release reports no fire`() {
        val resolver = KeyCaptureResolver()
        val single = target(A)

        val press = resolver.down(A, targets = listOf(single))
        val release = resolver.up(A, targets = listOf(single))

        assertEquals(emptyList<Target>(), press.releasedTargets)
        assertNull(release.firedTarget)
    }

    @Test
    fun `auto-repeat downs while held fire once and release once`() {
        val resolver = KeyCaptureResolver()
        val single = target(A)

        val first = resolver.down(A, targets = listOf(single))
        val repeat = resolver.down(A, targets = listOf(single))
        val release = resolver.up(A, targets = listOf(single))

        assertEquals(single, first.firedTarget)
        assertNull(repeat.firedTarget) // a held button must not open a second pointer
        assertEquals(listOf(single), release.releasedTargets)
    }

    @Test
    fun `a combo is released when any one component lifts`() {
        val resolver = KeyCaptureResolver()
        val combo = target(L1, R1)
        resolver.down(L1, targets = listOf(combo))
        assertEquals(combo, resolver.down(R1, targets = listOf(combo)).firedTarget)

        val release = resolver.up(L1, targets = listOf(combo))

        assertEquals(listOf(combo), release.releasedTargets)
        // The remaining component going up must not report a second release for the same hold.
        assertEquals(emptyList<Target>(), resolver.up(R1, targets = listOf(combo)).releasedTargets)
    }

    @Test
    fun `an unfired combo component reports no release when it lifts`() {
        val resolver = KeyCaptureResolver()
        val combo = target(L1, R1)
        resolver.down(L1, targets = listOf(combo)) // half a chord: consumed, never fired

        val release = resolver.up(L1, targets = listOf(combo))

        assertTrue(release.consume)
        assertEquals(emptyList<Target>(), release.releasedTargets)
    }

    @Test
    fun `overlapping bindings each fire once and both release together`() {
        val resolver = KeyCaptureResolver()
        val single = target(L1)
        val combo = target(L1, R1)
        val targets = listOf(single, combo) // first-match-wins => {L1} fires first
        assertEquals(single, resolver.down(L1, targets = targets).firedTarget)

        // R1 completes {L1,R1}; {L1} is already held so the match skips past it to the combo.
        assertEquals(combo, resolver.down(R1, targets = targets).firedTarget)

        // L1 going up breaks both chords, so both held targets release — never more, never fewer, than
        // what actually fired.
        assertEquals(listOf(single, combo), resolver.up(L1, targets = targets).releasedTargets)
        assertEquals(emptyList<Target>(), resolver.up(R1, targets = targets).releasedTargets)
    }

    @Test
    fun `mapping turned off mid-hold releases the held target`() {
        val resolver = KeyCaptureResolver()
        val single = target(A)
        resolver.down(A, targets = listOf(single))

        val decision = resolver.down(A, mappingEnabled = false, targets = listOf(single))

        assertFalse(decision.consume) // suspended: passes through
        assertEquals(listOf(single), decision.releasedTargets) // but does not strand the pointer
    }

    @Test
    fun `opening the placement editor mid-hold releases the held target`() {
        val resolver = KeyCaptureResolver()
        val single = target(A)
        resolver.down(A, targets = listOf(single))

        val decision = resolver.down(A, editorOpen = true, targets = listOf(single))

        assertEquals(listOf(single), decision.releasedTargets)
    }

    @Test
    fun `suspending twice mid-hold reports the release only once`() {
        val resolver = KeyCaptureResolver()
        val single = target(A)
        resolver.down(A, targets = listOf(single))

        val first = resolver.down(A, mappingEnabled = false, targets = listOf(single))
        val second = resolver.down(A, mappingEnabled = false, targets = listOf(single))

        assertEquals(listOf(single), first.releasedTargets)
        assertEquals(emptyList<Target>(), second.releasedTargets)
    }

    @Test
    fun `reset returns held targets so the caller can lift them`() {
        val resolver = KeyCaptureResolver()
        val single = target(A)
        resolver.down(A, targets = listOf(single))

        assertEquals(listOf(single), resolver.reset())
        assertEquals(emptyList<Target>(), resolver.reset()) // idempotent
    }

    @Test
    fun `releasing a key unbound since the press still reports the release`() {
        val resolver = KeyCaptureResolver()
        val single = target(A)
        resolver.down(A, targets = listOf(single))

        // Profile edited/switched mid-hold: A is no longer bound. The UP must still lift the pointer,
        // and must still be consumed so the app never sees an UP for a DOWN it never received.
        val release = resolver.up(A, targets = emptyList())

        assertTrue(release.consume)
        assertEquals(listOf(single), release.releasedTargets)
    }

    @Test
    fun `two targets can be held and released independently`() {
        val resolver = KeyCaptureResolver()
        val first = target(A)
        val second = target(DPAD_UP)
        val targets = listOf(first, second)

        assertEquals(first, resolver.down(A, targets = targets).firedTarget)
        assertEquals(second, resolver.down(DPAD_UP, targets = targets).firedTarget)

        assertEquals(listOf(first), resolver.up(A, targets = targets).releasedTargets)
        assertEquals(listOf(second), resolver.up(DPAD_UP, targets = targets).releasedTargets)
    }

    @Test
    fun `suspending with two targets held releases both`() {
        val resolver = KeyCaptureResolver()
        val first = target(A)
        val second = target(DPAD_UP)
        val targets = listOf(first, second)
        resolver.down(A, targets = targets)
        resolver.down(DPAD_UP, targets = targets)

        val decision = resolver.down(A, mappingEnabled = false, targets = targets)

        assertEquals(listOf(first, second), decision.releasedTargets) // press order
    }
}
