package com.peteybytes.sliver.service

import android.view.KeyEvent
import com.peteybytes.sliver.data.model.Target

/**
 * Outcome of feeding one controller key event into [KeyCaptureResolver.onKeyEvent].
 *
 * A closed value type (rather than a bare `Boolean`) so P5 has a clean seam: when a bound press is
 * consumed, [firedTarget] names *which* [Target]'s binding was completed by this event so P5 can
 * `dispatchGesture` a tap at its center — without P4 having to build any tap logic itself.
 *
 * @param consume the value the accessibility service returns from `onKeyEvent`: `true` swallows the
 *   event (the emulator never sees it), `false` passes it through untouched. This is the whole of
 *   AC14's capture behavior.
 * @param firedTarget the target whose *full* keycode set became satisfied by this exact event, or
 *   `null`. Non-null only on the `ACTION_DOWN` that *completes* a binding's chord (a single-key
 *   binding completes on its own press; a combo only when its last component goes down). It is `null`
 *   even when [consume] is `true` for the lone component of a not-yet-complete combo — that press is
 *   consumed (so the emulator never sees half a chord) but fires no tap. P5/P6 own deciding whether
 *   [firedTarget] has a placement for the current orientation before actually tapping (see the
 *   orientation note on [onKeyEvent]).
 * @param releasedTargets targets that were being **held** (previously reported via [firedTarget]) and
 *   are no longer held after this event — the signal press-and-hold needs to lift the synthetic touch
 *   again. Usually empty or a single element (the `ACTION_UP` that breaks a held chord), but the
 *   suspend cases release *every* held target at once, so this is a list rather than a nullable single.
 *   Note this is populated even when [consume] is `false`: a suspend (mapping off / editor open) passes
 *   the event through *and* releases everything it was holding, so no synthetic touch is ever orphaned.
 */
data class KeyCaptureDecision(
    val consume: Boolean,
    val firedTarget: Target? = null,
    val releasedTargets: List<Target> = emptyList(),
) {
    companion object {
        /** Pass the event through untouched, fire nothing. */
        val PASS_THROUGH = KeyCaptureDecision(consume = false, firedTarget = null)
    }
}

/**
 * Pure, Android-framework-free controller key-capture decision logic (ADR-0003), extracted out of
 * [SliverAccessibilityService] specifically so it can be exercised by plain-JVM unit tests
 * (`KeyCaptureResolverTest`). The real `onKeyEvent` override is a thin adapter that reads
 * `event.keyCode`/`event.action` off the framework [KeyEvent] and hands the primitives here.
 *
 * ## What it will and won't ever consume (the resolver's contract)
 *
 * Only **gamepad buttons and D-pad keys** are ever candidates for consumption ([isConsumableKeyCode]
 * mirrors `KeyEvent.isGamepadButton` plus the `KEYCODE_DPAD_*` set). Keyboard, volume, back, and
 * every other system key are **never** consumed regardless of state — even if a [Target.keycodes]
 * set somehow contained such a code (which P3's editor prevents: it only binds gamepad/D-pad keys).
 * A non-consumable key is passed through *and never tracked*, so it can neither be swallowed nor
 * silently complete a combo.
 *
 * The explicit keycode set is used (instead of calling `KeyEvent.isGamepadButton(int)`) precisely so
 * this guard is unit-testable on the plain JVM: `KeyEvent`'s `KEYCODE_*`/`ACTION_*` values are
 * compile-time `static final int` constants (inlined by the compiler, so no `KeyEvent` class is
 * loaded at test runtime), whereas `isGamepadButton(int)` is a method call that would hit the
 * unmocked android.jar stub and throw.
 *
 * ## Combos and consumption (the AC14 design decision)
 *
 * A [Target] with more than one keycode is a chord/combo (e.g. `{L1, R1}`). **Decision: consume any
 * key that is a component of *any* bound target — combo partners included — the moment it is pressed,
 * even if the rest of its combo is not yet down.** So a lone `L1` of an `{L1, R1}` binding is
 * consumed on its own. Reasoning, weighing both sides the task names:
 *  - *AC14's letter* — "only currently-enabled bound buttons are consumed": `L1` genuinely *is* one
 *    of the buttons of a bound target, so it is "a bound button" whether or not its partner is down.
 *  - *The practical goal* — the emulator must never receive a stray half-of-a-combo keypress, which
 *    could trigger unintended emulator behavior (e.g. `L1` alone doing something in-game). Passing
 *    the lone component through would leak exactly that.
 * Both point the same way, so the consume decision is simply "is this keycode a component of any
 * bound target". Combos still matter for *which* target fires a tap: a chord fires (returns a
 * non-null [KeyCaptureDecision.firedTarget]) only once every one of its components is simultaneously
 * down — tracked via [downKeys] across `ACTION_DOWN`/`ACTION_UP`. A single-key binding is the
 * one-element degenerate case that fires on its own press.
 *
 * ## Orientation is deliberately out of scope here
 *
 * Consumption is orientation-independent by design. P6 ("suspend a target with a remap hint rather
 * than mis-tap") *still consumes* the bound button in an orientation with no placement — it just
 * shows a hint instead of tapping, so the emulator must not receive the press either way. Filtering
 * consumption by placement would leak the press to the game. So this resolver takes no orientation
 * and never filters by placement; P5/P6 check [KeyCaptureDecision.firedTarget]'s current-orientation
 * placement before dispatching a tap.
 *
 * ## Press-and-hold (press + release edges)
 *
 * A bound press is a *held* button, not an instantaneous event, so this resolver reports **both**
 * edges: [KeyCaptureDecision.firedTarget] on the press that completes a chord and
 * [KeyCaptureDecision.releasedTargets] on the event that ends a hold. The service maps those onto a
 * synthetic touch going down and coming back up. The invariant this class owes it: **every fired
 * target is eventually reported released, exactly once** — otherwise a synthetic pointer is stranded
 * down. That is why the suspend paths below and [reset] all report their releases rather than just
 * clearing state, and why [heldTargets] is tracked explicitly rather than recomputed.
 *
 * A held target is released when *any* of its components lifts (its chord is no longer satisfied),
 * and auto-repeat DOWNs while a button stays down fire nothing (see [onKeyEvent]) — so a long press
 * is one fire and one release, no matter how many events the framework generates in between.
 *
 * ## Suspended states
 *
 * When mapping is OFF, or the placement editor is open, the filter is fully suspended: every event
 * passes through and [downKeys] is cleared (so no stale half-combo survives a suspend/resume), while
 * anything held is reported released on the way out. See [onKeyEvent] for why the editor-open case
 * matters.
 *
 * Not thread-safe by design — [SliverAccessibilityService] only ever calls this from the single
 * key-event-dispatch thread. No synchronization is added.
 */
class KeyCaptureResolver {

    /**
     * Currently-held *bound* keycodes, updated on `ACTION_DOWN`/`ACTION_UP`. Only ever contains
     * consumable (gamepad/D-pad), bound keycodes — the two guards below run before anything is added
     * — so a combo can be matched with a plain [Set.containsAll] against a target's keycodes.
     */
    private val downKeys = linkedSetOf<Int>()

    /**
     * Targets currently **held** — reported via [KeyCaptureDecision.firedTarget] on their completing
     * press and not yet released. Tracked explicitly rather than recomputed from [downKeys] so that
     * "which target is down" always matches what was actually *fired*: [firstFullySatisfiedTarget] is
     * first-match-wins across overlapping bindings, so a bare recompute could report a release for a
     * target that never fired (e.g. the `{L1, R1}` combo when only standalone `{L1}` had fired).
     *
     * Insertion-ordered so [releaseAll] lifts pointers in the order they went down. Holds [Target]
     * instances (not ids) so a release can be reported even if the active profile's target list has
     * since changed under us — the pointer that is physically down is the one that must be lifted.
     */
    private val heldTargets = linkedSetOf<Target>()

    /**
     * Decide whether to consume one controller key event, and (on the completing press) which target
     * fired.
     *
     * @param keyCode the framework `KeyEvent.getKeyCode()`.
     * @param action the framework `KeyEvent.getAction()` (`ACTION_DOWN` / `ACTION_UP`).
     * @param mappingEnabled the global mapping on/off toggle (AC14: OFF => consume nothing).
     * @param editorOpen true while P3's placement editor session is open — the always-on gameplay
     *   filter is fully suspended so it can't fight the editor's own focusable-window key capture for
     *   the same event (the accessibility InputFilter runs upstream of *all* window dispatch, so
     *   `onKeyEvent` still fires even while the focusable editor window has focus; returning
     *   pass-through here lets the key reach the editor's `dispatchKeyEvent`). Editing and playing
     *   are mutually exclusive, so nothing is lost by suspending capture during editing.
     * @param targets the active profile's targets (the "currently-enabled bound buttons" once
     *   [mappingEnabled] is on). The caller passes the active profile's list; an empty list means
     *   nothing is bound.
     */
    fun onKeyEvent(
        keyCode: Int,
        action: Int,
        mappingEnabled: Boolean,
        editorOpen: Boolean,
        targets: List<Target>,
    ): KeyCaptureDecision {
        // Suspended: mapping off, or editor open. Pass everything through and hold no state, so a
        // half-pressed combo can't survive the suspend/resume boundary. Any target held at the moment
        // of suspension is *released* rather than dropped — forgetting it here would strand its
        // synthetic touch down forever (nothing else would ever lift it).
        if (!mappingEnabled || editorOpen) {
            downKeys.clear()
            val stranded = releaseAll()
            return KeyCaptureDecision(consume = false, firedTarget = null, releasedTargets = stranded)
        }

        // Only gamepad/D-pad keys are ever candidates; never touch (or track) anything else.
        if (!isConsumableKeyCode(keyCode)) return KeyCaptureDecision.PASS_THROUGH

        // Unbound controller button: passes through untouched (and is not tracked). A component of a
        // *currently held* target counts as relevant even if [targets] no longer contains it (the
        // active profile can be edited or switched mid-hold): its release still has to lift the
        // pointer, and the emulator must not receive a stray UP for a DOWN it never saw.
        val isBoundComponent = targets.any { keyCode in it.keycodes }
        val isHeldComponent = heldTargets.any { keyCode in it.keycodes }
        if (!isBoundComponent && !isHeldComponent) return KeyCaptureDecision.PASS_THROUGH

        // A component of a bound target: consume it (both DOWN and UP, so the emulator sees neither
        // half), and report the press that completes a chord / the release that breaks a held one.
        var fired: Target? = null
        var released: List<Target> = emptyList()
        when (action) {
            KeyEvent.ACTION_DOWN -> {
                val freshlyPressed = downKeys.add(keyCode)
                // Only a newly-pressed key can complete a chord; ignoring auto-repeat DOWNs (same key
                // already held) keeps a held button from re-firing. With press-and-hold this matters
                // twice over: the single fire opens the touch, and the auto-repeats that follow while
                // the button stays down must not each open another one.
                if (freshlyPressed) {
                    fired = firstFullySatisfiedTarget(targets)?.also { heldTargets.add(it) }
                }
            }
            KeyEvent.ACTION_UP -> {
                downKeys.remove(keyCode)
                // A held target is released the moment *any* of its components lifts — its chord is no
                // longer satisfied, so the physical "button down" it represents is over. (For a
                // single-key binding this is just that key going up.)
                released = heldTargets.filterNot { downKeys.containsAll(it.keycodes) }
                heldTargets.removeAll(released.toSet())
            }
        }
        return KeyCaptureDecision(consume = true, firedTarget = fired, releasedTargets = released)
    }

    /** Empties [heldTargets], returning what was held so the caller can lift those pointers. */
    private fun releaseAll(): List<Target> {
        if (heldTargets.isEmpty()) return emptyList()
        val held = heldTargets.toList()
        heldTargets.clear()
        return held
    }

    /**
     * The first target whose every keycode is currently down **and that is not already held**.
     * First-match wins for the (unusual) case of overlapping bindings (e.g. a standalone `{L1}` and a
     * combo `{L1, R1}`) — a documented, deterministic tie-break rather than an over-engineered priority
     * scheme. Empty-keycode targets never match (an empty set is a subset of everything; guarded so a
     * malformed target can't spuriously fire).
     *
     * Skipping already-held targets is what lets **two targets be held at once** (hold a direction,
     * press fire): without it, the already-satisfied first target would keep winning the match and the
     * second press would report nothing. The side effect on overlapping bindings is that pressing `R1`
     * while `{L1}` is held additionally fires `{L1, R1}` — both are then held, and releasing `L1`
     * releases both, since both chords break at once. That is consistent (every fired target is
     * released exactly once) if a little odd, and overlapping bindings are already documented as an
     * unusual configuration.
     */
    private fun firstFullySatisfiedTarget(targets: List<Target>): Target? =
        targets.firstOrNull {
            it.keycodes.isNotEmpty() && downKeys.containsAll(it.keycodes) && it !in heldTargets
        }

    /**
     * Clears held-key state. Called by the service on disconnect so nothing survives a reconnect, and
     * whenever it needs to drop every hold (e.g. a rotation, which invalidates the tap coordinates a
     * held pointer was opened at).
     *
     * @return the targets that were held, so the caller can lift their pointers before forgetting them.
     */
    fun reset(): List<Target> {
        downKeys.clear()
        return releaseAll()
    }

    private companion object {
        /**
         * Gamepad buttons + D-pad keys — the only keycodes this resolver will ever consume. Mirrors
         * `KeyEvent.isGamepadButton` (KEYCODE_BUTTON_A..MODE plus the generic BUTTON_1..16) and adds
         * the D-pad, kept as an explicit constant set so [isConsumableKeyCode] is plain-JVM testable
         * (see the class doc's note on why the method call `KeyEvent.isGamepadButton` is avoided).
         */
        val CONSUMABLE_KEYCODES: Set<Int> = setOf(
            // Standard gamepad buttons (KeyEvent.isGamepadButton's core set).
            KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_BUTTON_C,
            KeyEvent.KEYCODE_BUTTON_X,
            KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_Z,
            KeyEvent.KEYCODE_BUTTON_L1,
            KeyEvent.KEYCODE_BUTTON_R1,
            KeyEvent.KEYCODE_BUTTON_L2,
            KeyEvent.KEYCODE_BUTTON_R2,
            KeyEvent.KEYCODE_BUTTON_THUMBL,
            KeyEvent.KEYCODE_BUTTON_THUMBR,
            KeyEvent.KEYCODE_BUTTON_START,
            KeyEvent.KEYCODE_BUTTON_SELECT,
            KeyEvent.KEYCODE_BUTTON_MODE,
            // Generic gamepad buttons BUTTON_1..BUTTON_16.
            KeyEvent.KEYCODE_BUTTON_1,
            KeyEvent.KEYCODE_BUTTON_2,
            KeyEvent.KEYCODE_BUTTON_3,
            KeyEvent.KEYCODE_BUTTON_4,
            KeyEvent.KEYCODE_BUTTON_5,
            KeyEvent.KEYCODE_BUTTON_6,
            KeyEvent.KEYCODE_BUTTON_7,
            KeyEvent.KEYCODE_BUTTON_8,
            KeyEvent.KEYCODE_BUTTON_9,
            KeyEvent.KEYCODE_BUTTON_10,
            KeyEvent.KEYCODE_BUTTON_11,
            KeyEvent.KEYCODE_BUTTON_12,
            KeyEvent.KEYCODE_BUTTON_13,
            KeyEvent.KEYCODE_BUTTON_14,
            KeyEvent.KEYCODE_BUTTON_15,
            KeyEvent.KEYCODE_BUTTON_16,
            // D-pad (not gamepad buttons per isGamepadButton, but bindable directional inputs).
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER,
        )

        fun isConsumableKeyCode(keyCode: Int): Boolean = keyCode in CONSUMABLE_KEYCODES
    }
}
