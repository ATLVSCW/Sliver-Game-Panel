# Sliver — Functional Spec

This document is the authoritative reference for scope, behavior, permissions, and theme. The four accompanying HTML mockups (closed sliver, mapping drawer, stats drawer, mapping editor) are the visual targets. **Note: mapped buttons are fully invisible during play — a deliberate design choice.**

**App name: Sliver.** Launcher presence: the app icon is a **violet background with a simple grey handheld gaming device centered on it**, and the label under it reads **Sliver** in the app drawer. Suggested icon colors from the theme palette: background `#4700B5` (or a subtle `#31007D`→`#4700B5` gradient), device glyph in the silver-grey `#D9D7DC` — flat, minimal, no detail beyond the handheld silhouette (screen + side grips). Provide adaptive-icon layers (background + foreground glyph) so it renders correctly across launcher shapes. Suggested package ID pattern: `io.github.<devusername>.sliver` — set once, never changed.

Overlay utility for Android tablets (target device: Snapdragon Samsung Galaxy Tab S9+, One UI 8 / Android 16, no root, locked bootloader). Modeled on the AYN Odin 2 quick-access overlay: a slim edge tab that slides open into a control panel while an emulator is running.

Constraints that shape everything: no root, no Shizuku, no ADB steps. The app must run entirely on two user-granted permissions: **Display over other apps** (SYSTEM_ALERT_WINDOW) and one **Accessibility service**. Nothing per-reboot; once granted, it just works.

---

## 1. App structure

1. **Main app (settings/config activity)** — where the user manages the emulator list, mappings, theme position, and permissions onboarding. Opened rarely.
2. **Foreground overlay service** — draws the sliver/shelf. Runs only while a watched app is in the foreground; stops itself otherwise (battery hygiene).
3. **Accessibility service** — two jobs only: (a) report foreground package changes to trigger show/hide, (b) dispatch tap gestures for button mapping. Declare/describe both uses plainly for the user; no other accessibility data collected.

## 2. Launch detection (auto show/hide)

1. User maintains a checklist of "watched apps" — pre-seed with common emulators (RetroArch, RetroArch AArch64, Dolphin, DuckStation, PPSSPP, AetherSX2/NetherSX2, DraStic, melonDS, Lemuroid, Citra forks), plus a manual "add any installed app" picker.
2. Accessibility service listens for window-state/package changes. Foreground package ∈ watched list → start overlay service, sliver fades in (~200 ms). Package leaves list → sliver fades out, overlay service stops.
3. Edge case: ignore transient windows (IMEs, system dialogs, the overlay itself) so the sliver doesn't flicker during popups.

## 3. The sliver (collapsed state)

1. Slim tab docked to a screen edge. **Default closed state is a very thin lit line, ~2–3 dp wide and ~75 dp tall — nearly invisible over the game.** The line carries the spectral-violet glow seam as its only visible identity; no digits fit or belong at this width. An optional wider "info" style (~24 dp, shows temp + FPS digits) is available in settings for users who want at-a-glance numbers, but thin-line is the default. **Canonical behavior: right edge, vertically centered — user pulls the sliver leftward and the drawer opens, exactly like the AYN Odin 2 quick-access shelf.** Left-edge docking is a settings option, not the default. The touch/grab target extends invisibly beyond the drawn line (~24 dp wide, ~120 dp tall hit zone) so the thin line stays easy to grab.
2. At-a-glance digits (SoC temp + FPS, small tabular text) appear only in the optional wider "info" style; the default thin line shows no text.
3. Drag along the edge to reposition vertically; long-press-drag to the opposite edge to switch sides. Position persists per orientation.
4. Pull the sliver left → the drawer follows the finger out (interactive drag, not a canned animation), and snaps fully open on release past a distance/velocity threshold. A plain tap also toggles it open. Push right or tap the game → it slides back and tucks in. The whole interaction should feel like pulling a physical drawer, matching the Odin 2 shelf.
5. An "opacity when idle" setting (e.g., 100% → 30%) so it can nearly vanish during play.

## 4. The shelf (open state)

1. Panel ~260–300 dp wide, full-height or content-height (user setting), sliding from the sliver's edge.
2. Closes on: swipe back toward the edge, tap on the game area outside the panel, or auto-close timeout (optional, default off).
3. **Layout:** a **vertical telemetry rail runs down the drawer's left side** (the edge facing the game): FPS at top, then CPU temp, GPU temp, and battery temp (each °C with a micro-bar), then CPU % and RAM % as small dials — compact icon+number cells stacked vertically, always visible whenever the drawer is open regardless of active tab. The main column to the right of the rail holds the header (current emulator's name), tabs, and controls. The Stats tab expands these same metrics into full labeled bars; the rail is the at-a-glance version. Battery temp comes from `BatteryManager` (EXTRA_TEMPERATURE broadcast — no extra permission); CPU and GPU temps from their thermal zones per section 5.
4. Two internal tabs: **Stats** and **Mapping**. Remembers last-used tab.
5. While open, game touches outside the panel pass through untouched except the tap-to-close.

## 5. Stats tab

1. **CPU temp + GPU temp + battery temp.** CPU/GPU read from `/sys/class/thermal/thermal_zone*/temp`; battery temp from the `BatteryManager` EXTRA_TEMPERATURE broadcast (no permission needed). On first run, enumerate zones and their `type` names; auto-pick the CPU/SoC and GPU zones by name match (device ships MediaTek Dimensity 9300+ / Immortalis-G720 — zone names will reflect that); expose a manual zone-picker in settings as fallback. Poll every 1–2 s only while shelf/sliver is visible. Reference proof these nodes are world-readable on this device: the open-source CPU Info app (kamgurgul/cpu-info on GitHub) displays them unrooted.
2. **CPU load.** From `/proc/stat` deltas, overall %, same poll cadence.
3. **RAM.** `ActivityManager.MemoryInfo` — used / total, bar + numbers.
4. **FPS (estimate).** No unprivileged API exposes another app's real framerate. Implement as a display-smoothness estimate via `Choreographer` frame callbacks in the overlay's own window (tracks compositor jank; correlates with game smoothness). Label it honestly in-app as an estimate. If a zone/node for GPU utilization turns out readable on this device, showing GPU load % is a nice-to-have — probe, don't promise.
5. Each metric: label, numeric value, thin horizontal bar. Bars recolor by band (see Theme).
6. Optional temp alert: user-set threshold; crossing it pulses the sliver even when collapsed.

## 6. Mapping tab (controller → screen tap)

Purpose: fire an emulator's **on-screen-only** buttons (save state, load state, rewind, open menu) from spare physical controller buttons. Utility taps, not gameplay input — latency tolerance is generous (≤150 ms fine).

The Mapping tab has exactly **two primary controls**:

1. **"Screen adapter" (placement editor).** The exact end-to-end flow, in order:
   1. User slides the drawer open.
   2. User flips the **mapping on/off toggle** as needed (enable mapping for this game, or switch off a previous game's map — toggling never erases saved targets).
   3. User presses the **Key adapter** button in the drawer.
   4. The drawer closes.
   5. A **floating mapping toolbar** appears over the game — small, horizontal, and **itself movable: the user can drag the whole bar anywhere on screen by finger** so it never blocks the spot being mapped.
   6. User taps the **add-button control** on the toolbar → the app prompts: "press the key on the physical controller."
   7. User presses a physical controller button (or combination — combos supported) → a translucent circle labeled with that button's glyph **pops onto the screen**, ready to place.
   8. User drags the circle by finger to sit exactly over the emulator's on-screen target; resizes via pinch or a small +/− stepper for precision. Repeat steps 6–8 to place additional buttons in the same session. A "move here to delete" zone removes an unwanted circle.
   9. User taps **Done** on the toolbar.
   10. The map is saved. **The toolbar disappears, all mapped buttons immediately go invisible, and the slide drawer automatically reopens** with the full feature set.
   11. From here the user either slides the drawer closed (mapping is already live and invisible) — or goes back into Key adapter, where **tapping a previously placed button lets them move it to a different spot or remove it**.
   
   Each saved target stores: normalized center coordinate, radius, keycode(s), optional user label — all belonging to the profile being edited. Re-entering the editor shows all existing circles with their glyphs; glyphs only appear in edit mode, never during play.
2. **Mapping on/off toggle.** A single switch that enables/disables the active profile's mappings **without erasing anything** — bindings persist and come back exactly as configured when re-enabled. Rationale: different games need different setups, so the user flips mapping off or switches profiles rather than tearing down their work. The toggle state persists across sessions and reboots.

Behavior during play:

3. When mapping is ON, circles are **invisible** — no outlines, no ghosts on the game screen. Pressing a bound physical button (or combo) makes the accessibility service dispatch a tap gesture at that circle's center. Optional brief violet flash at the tap point as confirmation (toggleable, default on).
4. When mapping is OFF, bound controller buttons pass through to the emulator untouched, as if the app weren't there.
5. **Capture layer.** Overlay service registers a key-event listener for connected game controllers (Bluetooth/USB HID). Only currently-enabled bound buttons are consumed; all other controller input passes through untouched. If focus-based key interception proves unreliable across emulators, flag it early — fallback design is a small quick-bar of tap targets on the sliver, but controller capture is the primary goal.
6. **Named map profiles (global, not per-emulator).** Profiles are **standalone** — a single flat list shared across the whole app, not tied to any emulator. Each profile holds its own map — e.g., Profile 1 with 3 buttons, Profile 2 with 2, Profile 3 with 7. No fixed limit on profiles or targets per profile.
   - **Renamable:** every profile has a user-editable name (long-press or an edit icon → rename). Defaults to "Profile 1/2/3…" until renamed (users will name them per game, e.g., "Zelda", "Mario Kart").
   - **Switching:** a **profile selector button/row lives directly in the drawer** — one tap switches the active profile, instantly swapping which map is live, regardless of which emulator is open. Switching never deletes anything; every profile's targets persist exactly as configured.
   - The mapping on/off toggle applies to the currently active profile; Key adapter edits the currently active profile. New profiles are created from the selector ("+ New profile").
   - Stored globally: the profile list, each profile's name and targets, and which profile is active. The active profile stays active until the user switches, and persists across sessions and reboots.
   - The mapped-targets list in the drawer shows the active profile's targets (label, bound button(s), size) for quick review.
7. **Orientation handling.** Coordinates and radius stored normalized per orientation. If a target was placed in landscape and the app is now portrait, that target is suspended with a subtle "remap for this orientation" hint rather than tapping the wrong spot.

## 7. Cache assist

Silent clearing of other apps' caches is not possible without system privileges — do not attempt fake versions.

1. Shelf button "Clear cache" → **closes the drawer** (this is the one drawer control that dismisses it) and deep-links to the current foreground emulator's App Info / storage settings screen (`ACTION_APPLICATION_DETAILS_SETTINGS` with the package), where clearing is two taps.
2. Before jumping, show the app's cache size if obtainable (`StorageStatsManager` — requires Usage Access permission; make this an optional third permission that unlocks the size display, app functions without it).
3. Also offer "clear my cache" for the overlay app's own data — trivial, instant, mostly cosmetic.

## 8. Permissions & onboarding

1. First-run walkthrough, one screen per grant, each stating exactly why: (1) Display over other apps → "draws the shelf," (2) Accessibility → "detects your emulator opening and performs your mapped taps," (3, optional) Usage access → "shows cache sizes."
2. App must degrade gracefully: no accessibility grant → sliver can still be shown manually via a notification-tile/quick-settings toggle, mapping disabled with an explainer.
3. No network permission at all. State it in the app: fully offline, nothing leaves the device. (Target user sideloads via Obtainium; distribute as a GitHub-releases APK with an update feed Obtainium can track.)

## 9. Theme — "silver & spectral violet"

1. **Surfaces:** soft warm silver-grey (light theme, not charcoal). Panel a step darker than the sliver. Frosted/translucent (blur where supported, high-alpha solid fallback) so game content ghosts through.
2. **Dividers:** hairline mid-silver seams; no heavy borders, no shadows beyond a soft edge glow.
3. **Text/ink:** deep indigo-violet `#210452` for all idle text and labels.
4. **Live accent:** spectral violet `#7F00FF` strictly for active elements — the sliver's lit seam (a 2 px vertical glow line down its length), filling bars, pressed states, selected tab, mapping confirmation flash. Idle = silver, alive = violet, no exceptions.
5. **Status bands:** metric bars are violet in the normal band, shift amber `#FFC96F`-range when elevated, rose `#FF6F9A`-range when hot/critical. These are the only non-violet accents in the app.
6. Extended palette available if more violet steps are needed: `#4700B5`, `#31007D`, `#3C0091`, `#5805D8`, `#5325A2`.
7. Motion: slide/snap ~300 ms with a decelerate curve; respect the system reduced-motion setting.

## 10. Explicitly out of scope

1. Live streaming / recording, screenshots, performance governors, or any system tweaking.
2. Real input injection for gameplay (low-latency), root/Shizuku/ADB pathways of any kind.
3. Reading the emulator's true internal FPS counter.
4. Any network feature, analytics, or telemetry.

## 11. Acceptance checklist

1. Open RetroArch → sliver appears within ~1 s, showing live temp + FPS digits.
2. Swipe sliver → shelf opens tracking the finger; temps/CPU/RAM update ~1–2 s cadence; values match CPU Info within sensor tolerance.
3. Map a controller button to RetroArch's on-screen save-state icon; press it during a game → state saves, violet flash at the icon, no other input disturbed.
4. Switch profiles from the drawer's selector → the newly selected profile's map is live immediately; the previous profile's targets remain saved untouched.
5. Press Home → sliver disappears; battery drain from the app while no watched app is open ≈ zero.
6. Reboot tablet → everything above still works with no user action.
