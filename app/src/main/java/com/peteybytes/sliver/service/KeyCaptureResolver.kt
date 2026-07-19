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
 */
data class KeyCaptureDecision(
    val consume: Boolean,
    val firedTarget: Target? = null,
) {
    companion object {
        /** Pass the event through untouched, fire nothing. */
        val PASS_THROUGH = KeyCaptureDecision(consume = false, firedTarget = null)
    }
}

/**
 * Pure, Android-framework-free controller key-capture decision logic (ADR-0003), extracted out of
 * [SliverAccessibilityService] specifically so it can be exercised by plain-JVM unit tests
 * (`KeyCaptureResolverTest`) — exactly the same pattern [ForegroundTransitionResolver] follows for
 * the foreground-detection half of the service. The real `onKeyEvent` override is a thin adapter
 * that reads `event.keyCode`/`event.action` off the framework [KeyEvent] and hands the primitives
 * here.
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
 * ## Suspended states
 *
 * When mapping is OFF, or the placement editor is open, the filter is fully suspended: every event
 * passes through and [downKeys] is cleared (so no stale half-combo survives a suspend/resume). See
 * [onKeyEvent] for why the editor-open case matters.
 *
 * Not thread-safe by design — [SliverAccessibilityService] only ever calls this from the single
 * key-event-dispatch thread, mirroring [ForegroundTransitionResolver]. No synchronization is added.
 */
class KeyCaptureResolver {

    /**
     * Currently-held *bound* keycodes, updated on `ACTION_DOWN`/`ACTION_UP`. Only ever contains
     * consumable (gamepad/D-pad), bound keycodes — the two guards below run before anything is added
     * — so a combo can be matched with a plain [Set.containsAll] against a target's keycodes.
     */
    private val downKeys = linkedSetOf<Int>()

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
        // half-pressed combo can't survive the suspend/resume boundary.
        if (!mappingEnabled || editorOpen) {
            downKeys.clear()
            return KeyCaptureDecision.PASS_THROUGH
        }

        // Only gamepad/D-pad keys are ever candidates; never touch (or track) anything else.
        if (!isConsumableKeyCode(keyCode)) return KeyCaptureDecision.PASS_THROUGH

        // Unbound controller button: passes through untouched (and is not tracked).
        val isBoundComponent = targets.any { keyCode in it.keycodes }
        if (!isBoundComponent) return KeyCaptureDecision.PASS_THROUGH

        // A component of a bound target: consume it (both DOWN and UP, so the emulator sees neither
        // half), and on a *fresh* completing DOWN report which target's chord just became satisfied.
        val fired: Target? = when (action) {
            KeyEvent.ACTION_DOWN -> {
                val freshlyPressed = downKeys.add(keyCode)
                // Only a newly-pressed key can complete a chord; ignoring auto-repeat DOWNs (same
                // key already held) keeps a held button from re-firing the tap every repeat.
                if (freshlyPressed) firstFullySatisfiedTarget(targets) else null
            }
            KeyEvent.ACTION_UP -> {
                downKeys.remove(keyCode)
                null
            }
            else -> null
        }
        return KeyCaptureDecision(consume = true, firedTarget = fired)
    }

    /**
     * The first target whose every keycode is currently down. First-match wins for the (unusual)
     * case of overlapping bindings (e.g. a standalone `{L1}` and a combo `{L1, R1}`) — a documented,
     * deterministic tie-break rather than an over-engineered priority scheme. Empty-keycode targets
     * never match (an empty set is a subset of everything; guarded so a malformed target can't
     * spuriously fire).
     */
    private fun firstFullySatisfiedTarget(targets: List<Target>): Target? =
        targets.firstOrNull { it.keycodes.isNotEmpty() && downKeys.containsAll(it.keycodes) }

    /** Clears held-key state. Called by the service on disconnect so nothing survives a reconnect. */
    fun reset() {
        downKeys.clear()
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
