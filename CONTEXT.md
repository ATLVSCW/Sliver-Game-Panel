# Sliver — Context & Domain Vocabulary

Canonical definitions for the terms used across the Sliver project. Specs, plans, and
tasks should use these terms exactly. If a term needs to change, update it here first.

Source of truth for behavior/scope/theme: `sliver-spec.md` (functional spec) plus the four
HTML mockups (`sliver-closed-mockup.html`, `drawer-open-mockup.html`,
`drawer-stats-mockup.html`, `mapper-bar-mockup.html`). Standardized spec: `specs/sliver/spec.md`.

## Product & platform

- **Sliver** — the app. An always-available overlay utility for Android tablets that gives
  emulator users quick access to system telemetry and controller→screen tap mapping without
  root/Shizuku/ADB. Package ID: `com.peteybytes.sliver` (set once, never changed).
- **Primary device** — Samsung Galaxy Tab S10+ (SM-X820), One UI 8 / Android 16, MediaTek
  Dimensity 9300+ / Immortalis-G720, no root, locked bootloader. Optimized for this device;
  telemetry logic stays device-agnostic (manual pickers) so it degrades on other tablets.
- **Odin 2 shelf** — the AYN Odin 2 quick-access overlay that Sliver's interaction model is
  modeled on: a slim edge tab that slides open into a control panel.

## Overlay surfaces

- **Sliver (collapsed state)** — the slim tab docked to a screen edge. Default is a very thin
  lit line (~2–3 dp wide, ~75 dp tall) carrying the violet glow seam, nearly invisible over
  the game. Canonical dock: right edge, vertically centered.
- **Info style** — optional wider collapsed style (~24 dp) that shows temp + FPS digits.
  Off by default; the default thin line shows no text.
- **Hit zone** — the invisible touch/grab target (~24 dp × ~120 dp) extending beyond the drawn
  line so the thin sliver stays easy to grab.
- **Shelf / Drawer** — the open-state control panel (~260–300 dp wide) that slides out from the
  sliver's edge. "Shelf" and "drawer" are used interchangeably. Holds the telemetry rail, header,
  tabs, and controls.
- **Telemetry rail** — the vertical strip down the drawer's game-facing (left) edge showing the
  at-a-glance metrics (FPS, CPU/GPU/battery temp, CPU %, RAM %). Always visible while the drawer
  is open regardless of active tab. The **Stats tab** is the full labeled-bar version of the same
  metrics.

## Detection & lifecycle

- **Watched app** — an app on the user's checklist (pre-seeded emulators + manual picks). When a
  watched app is in the foreground, the overlay service runs and the sliver shows; otherwise it
  stops (battery hygiene).
- **Overlay service** — the foreground service that draws the sliver/shelf. Runs only while a
  watched app is foreground.
- **Accessibility service** — has exactly two jobs: (a) report foreground package changes to
  trigger show/hide, (b) dispatch tap gestures for button mapping. No other data collected.

## Stats

- **Metric bands** — color states for metric bars: violet (normal), amber (elevated), rose
  (hot/critical). The only non-violet accents in the app.
- **FPS estimate** — a display-smoothness estimate via `Choreographer` frame callbacks in the
  overlay's own window. NOT the emulator's true internal framerate (unavailable unprivileged).
  Always labeled honestly as an estimate.

## Mapping (Phase 2)

- **Target** — a saved on-screen tap point belonging to a profile. Stores: normalized center
  coordinate (per orientation), radius, keycode(s), optional label. Invisible during play.
- **Profile / map profile** — a named, standalone map of targets. Global (a single flat list
  shared across the whole app), not tied to any emulator. Renamable; one is active at a time.
- **Screen adapter / Key adapter** — the placement editor. "Key adapter" is the drawer button
  that launches it; it opens the floating **mapping toolbar** over the game for placing circles.
- **Mapping toolbar** — the small, movable floating bar shown over the game during editing
  (add-button control, Done). Disappears when editing ends.
- **Mapping on/off toggle** — a single switch that enables/disables the active profile's
  mappings without erasing anything. Persists across sessions and reboots.
- **Capture layer** — the overlay service's key-event listener for connected game controllers
  (Bluetooth/USB HID). Consumes only currently-enabled bound buttons; all other input passes
  through. Cross-emulator reliability is the project's key open risk.
- **Confirmation flash** — the optional brief violet flash at a tap point when a bound button
  fires (toggleable, default on).

## Theme — "silver & spectral violet"

- **Idle = silver, alive = violet** — the core rule: silver-grey surfaces and deep indigo-violet
  (`#210452`) ink at rest; spectral violet (`#7F00FF`) strictly for active/live elements (lit
  seam, filling bars, pressed states, selected tab, confirmation flash).
