# Sliver — Context & Domain Vocabulary

Canonical definitions for the terms used across the Sliver project. Specs, plans, and
tasks should use these terms exactly. If a term needs to change, update it here first.

Source of truth for behavior/scope/theme: the app's code. The original functional spec and
HTML mockups were retired from the repo on 2026-12-02.

## Product & platform

- **Sliver** — the app. An always-available overlay utility for Android tablets that gives
  emulator users quick access to system telemetry and controller→screen tap mapping without
  root/Shizuku/ADB. Package ID: `com.sliver.gamepanel` (changed from the original ID on 2026-12-01; keep it fixed from here on).
- **Primary device** — Snapdragon Samsung Galaxy Tab S9+, One UI 8 / Android 16, no root,
  locked bootloader. Sliver is developed and tested on this device. The onboarding disclaimer
  states Snapdragon support accordingly (`specs/feedback-round-2/spec.md`). Optimized for this device class;
  telemetry logic stays device-agnostic (manual pickers) so it degrades gracefully elsewhere.
- **Temperature unit** — telemetry temps are sampled and stored in **Celsius** always; a
  user setting (`TemperatureUnit`, Celsius/Fahrenheit, default Celsius) governs **display only**,
  converting every on-screen temp (rail, Stats tab, info-style sliver, temp-alert threshold) at
  render time (`specs/feedback-round-2/spec.md`).
- **Odin 2 shelf** — the AYN Odin 2 quick-access overlay that Sliver's interaction model is
  modeled on: a slim edge tab that slides open into a control panel.

## Overlay surfaces

- **Sliver (collapsed state)** — the slim tab docked to a screen edge. Default is a very thin
  lit line (~2–3 dp wide, ~75 dp tall) carrying the violet glow seam, nearly invisible over
  the game. Canonical dock: right edge, vertically centered.
- **Info style** — optional wider collapsed style (~24 dp) that shows three stacked, label-less
  digits: CPU temp, GPU temp, then FPS (`specs/feedback-round-2/spec.md`). Off by default; the
  default thin line shows no text.
- **Hit zone** — the invisible touch/grab target (~24 dp × ~120 dp) extending beyond the drawn
  line so the thin sliver stays easy to grab.
- **Shelf / Drawer** — the open-state control panel (~260–300 dp wide) that slides out from the
  sliver's edge. "Shelf" and "drawer" are used interchangeably. Holds the telemetry rail, header,
  tabs, and controls.
- **Telemetry rail** — the vertical strip down the drawer's game-facing (left) edge showing the
  at-a-glance metrics (FPS, CPU/GPU/battery temp, RAM %). On tablets that block the CPU and GPU
  temps, a **Heat** row (Android's thermal headroom as a percent, plus its thermal status label on
  the Stats tab) is added right under FPS. Always visible while the drawer is open
  regardless of active tab. Every metric — RAM % included — renders as a horizontal micro-bar;
  RAM sits directly under battery temp (the old RAM ring/dial was retired,
  `specs/feedback-round-2/spec.md`). The **Stats tab** is the full labeled-bar version of the same
  metrics.
  (CPU % was retired — see Stats section below.)

## Detection & lifecycle

- **Sliver toggle** — the sole activation mechanism (per `specs/sliver-toggle-revamp/spec.md`): a
  quick-settings tile the user taps to turn Sliver on/off, global across whatever app is in the
  foreground (including the home screen/launcher). Replaces the retired "watched app" /
  auto-launch model below.
- **Overlay service** — the foreground service that draws the sliver/shelf. Runs while the Sliver
  toggle is on; stops when toggled off. No longer tied to any specific app being foreground.
- **Accessibility service** — has exactly one job: dispatch tap gestures for button mapping (the
  Capture layer). It no longer reports foreground package changes — that job was retired along
  with watched apps/auto-launch. No other data collected.
- ~~**Watched app**~~ — **retired** (`specs/sliver-toggle-revamp/spec.md`). Previously: an app on
  a user checklist that gated auto-show/hide and the cache-assist deep-link. Both consumers are
  gone, so the concept, its checklist UI, pre-seeded emulator list, and onboarding screen are
  removed from the app entirely.

## Stats

- **Metric bands** — color states for metric bars: violet (normal), amber (elevated), rose
  (hot/critical). The only non-violet accents in the app.
- **FPS estimate** — a display-smoothness estimate via `Choreographer` frame callbacks in the
  overlay's own window. NOT the emulator's true internal framerate (unavailable unprivileged).
  Always labeled honestly as an estimate.
- Telemetry rail/Stats tab show **CPU/GPU/battery temp** and **RAM %**, plus **Heat** only on
  tablets that block the chip temps (see `telemetry/HeatLevel.kt`). CPU load % is
  **retired** (`specs/sliver-toggle-revamp/spec.md`: didn't render correctly and wasn't wanted
  even if fixed).

## Mapping (Phase 2)

- **Target** — a saved on-screen tap point belonging to a profile. Stores: normalized center
  coordinate (per orientation), radius, keycode(s), optional label. Invisible during play. The
  dispatched tap always fires at the target's **center** regardless of radius; radius only sizes
  the confirmation flash (so radius is presentational, not aim-widening — see
  **Tap radius resizability** below).
- **Profile / map profile** — a named, standalone map of targets. Global (a single flat list
  shared across the whole app), not tied to any emulator. Renamable; one is active at a time.
  Deletable except the protected built-in Default; the last remaining profile is never deletable.
- **Tap radius resizability** — a global setting (`Settings.tapRadiusResizable`, default `false`)
  governing whether the placement editor lets the user change a circle's radius (pinch + the +/-
  stepper). Off (default): the stepper pill is hidden, pinch is a no-op, and new circles take the
  default radius; dragging and label editing are unaffected and stored radii still round-trip. Off
  by default (with **no UI to enable it**) because radius currently has no functional effect on aim —
  the tap fires at the circle's center regardless. The resize code is kept, only gated, so it can be
  re-enabled later if radius ever gains meaning. Read once at editor-open time in
  `OverlayService.openPlacementEditor` and passed into `PlacementEditor`.
- **Screen adapter / Key adapter** — the placement editor. "Key adapter" is the drawer button
  that launches it; it opens the floating **mapping toolbar** over the game for placing circles.
- **Special button** — a mapped target that does something other than a tap. Today: **scroll up** and **scroll down** (`TargetAction`), added with the toolbar's "+ Special" button. A press does one slow, smooth swipe of the target's Distance at its spot; holding keeps scrolling. Later specials: the stick mouse, turbo tap, system buttons (Home, Recents, Back), swipe left and swipe right (one sideways swipe at the circle's spot per press), screenshot, and media volume (up and down; only the media volume, never the ringer).
- **Mapping toolbar** — the small, movable floating bar shown over the game during editing
  (add-button control, Done). Disappears when editing ends.
- **Mapping on/off toggle** — a single switch that enables/disables the active profile's
  mappings without erasing anything. Persists across sessions and reboots.
- **Capture layer** — the overlay service's key-event listener for connected game controllers
  (Bluetooth/USB HID). Consumes only currently-enabled bound buttons; all other input passes
  through. Cross-emulator reliability is the project's key open risk.
- **Confirmation flash** — the brief violet flash at a tap point when a bound button fires. A global
  setting (`Settings.confirmationFlashEnabled`), **default `false`** (was `true`), gated in
  `SliverAccessibilityService` at flash-emit time. Disabled by default with **no UI to enable it** —
  the user opted not to see it; the flash code is kept, only gated, so it can be re-enabled later.
  Only the *visual* flash is gated — the tap itself always dispatches regardless.

## Theme — "silver & spectral violet"

- **Idle = silver, alive = violet** — the core rule: silver-grey surfaces and deep indigo-violet
  (`#210452`) ink at rest; spectral violet (`#7F00FF`) strictly for active/live elements (lit
  seam, filling bars, pressed states, selected tab, confirmation flash).
- **Open-drawer greys** (`specs/sliver-toggle-revamp/spec.md`) — the collapsed sliver's own
  colors are unchanged; only the open shelf/drawer's greys moved to a flatter, darker set:
  - **Drawer panel** (telemetry rail and main column alike — no longer two different shades) —
    `#A6A9BA`.
  - **Inner cards/bubbles** (stat cards, mapping on/off toggle, Key adapter button, mapped-target
    rows) — `#C4C6D2`, kept lighter than the panel so they still read as raised.
  - **Divider seams / card borders** — `#8E90A2`.
