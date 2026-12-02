# ADR-0003: Accessibility key-event filter (not overlay-window focus) as the controller-capture mechanism

- **Status:** Accepted (provisional — one on-device confirmation outstanding, see Consequences)
- **Date:** 2026-07-18
- **Context source:** `specs/sliver/spec.md` (Mapping / Open Questions), `specs/sliver/plan.md`,
  P0 spike `specs/sliver/mapping-spike.md`

## Context

Phase 2 (Mapping) requires Sliver to consume *only* currently-enabled bound controller buttons and
pass every other controller input through to the emulator underneath (AC14), across a range of
emulators (RetroArch, Dolphin, DuckStation, PPSSPP, AetherSX2/NetherSX2, DraStic, melonDS, Lemuroid,
Citra fork) on a non-rooted Snapdragon Galaxy Tab S9+ (no root, no Shizuku, locked bootloader). The spec named
this the project's chief technical risk and gated all mapping work behind a `prototype` spike (P0).

The spec framed the *primary* design as "focus-based key interception" — the overlay window
intercepting controller `KeyEvent`s before/instead of the emulator — with a "sliver quick-bar of tap
targets" as the named fallback if that proved unreliable.

The P0 spike (static analysis against the real `android-36` SDK, plus a compiled throwaway harness —
no device was available) found the literal overlay-focus mechanism **cannot** satisfy AC14:

- Key events dispatch only to the single focused window; there is **no z-order fall-through** for
  keys (no key analogue of `FLAG_WATCH_OUTSIDE_TOUCH`).
- Sliver's overlay windows are `FLAG_NOT_FOCUSABLE` (so they never steal focus from the game) and
  thus receive no keys. Making them focusable would capture *all* controller keys, and the unbound
  ones could neither fall through nor be re-injected (`InputManager.injectInputEvent` is
  signature-permission-only; unavailable without root). A focusable overlay would swallow every
  non-bound button, breaking AC14.

The spike identified that an `AccessibilityService` can filter key events upstream of app dispatch —
a standard, root-free mechanism — and Sliver already runs `SliverAccessibilityService`.

## Decision

Adopt the **`AccessibilityService` key-event filter** as the controller-capture mechanism:
`onKeyEvent(KeyEvent): Boolean` with `canRequestFilterKeyEvents="true"` +
`flagRequestFilterKeyEvents` on `SliverAccessibilityService`. `return true` consumes a bound,
enabled button (the emulator never sees it); `return false` passes everything else through
untouched.

Consequently the **capture layer (task P4) lives in `SliverAccessibilityService`, not
`OverlayService`.** The overlay windows remain `FLAG_NOT_FOCUSABLE` (no Core-v1 regression). This
overrides plan.md's Files/modules table and P4's current wording, which is flagged for
reconciliation rather than edited by the spike.

The quick-bar fallback is **not** adopted; it is retained only as a contingency if the one
outstanding on-device check fails.

## Consequences

- **Positive:** Satisfies AC14 exactly with no window-focus juggling, no event re-injection, and no
  special permissions beyond the Accessibility grant the app already requires. The filter runs
  *above* per-app input reading, so it is agnostic to how each emulator consumes input (native NDK
  `AInputQueue` vs. Java `dispatchKeyEvent`) — the cross-emulator robustness the spike needed to
  establish. Capture (`onKeyEvent`) and tap dispatch (`dispatchGesture`, P5) end up in the same
  service that owns both, a clean pairing.
- **Negative / limits:** Analog inputs (sticks, and L2/R2 *where a controller reports them as
  axes*) arrive via `onGenericMotionEvent`, not `onKeyEvent`, so they are out of scope for button
  mapping — trigger buttons must be documented as best-effort/possibly-unmappable. Combos require
  tracking the currently-down keycode set in the service.
- **Outstanding on-device confirmation (why status is "provisional"):** that a connected HID pad's
  button presses actually reach `onKeyEvent` and are consumable on the Snapdragon Galaxy Tab S9+ / One UI 8 /
  Android 16. This is the first thing P4 must verify on hardware; it could not be exercised in the
  sandbox (no device/emulator/`adb`). If it fails, revisit the quick-bar fallback.
- **Reversibility:** low-to-moderate. The pure decision (`shouldConsumeKey`) and the service wiring
  are small and isolated, but the *choice of layer* (accessibility service vs. overlay) shapes all
  of P1–P6. Recorded as an ADR because it is foundational to Phase 2, non-obvious (it overrides the
  spec's named primary mechanism), and expensive to unwind once the editor/persistence are built on
  it.
