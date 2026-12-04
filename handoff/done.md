# Done

Newest first.

## 2026-12-04

1. Mapping tab: new "Tap flash" switch under the Mapping switch, turning on the already-built tap flash (`Settings.confirmationFlashEnabled`, still off by default). Only tap buttons flash; scroll buttons do not. Not yet built.
2. Button-placing screen: the movable box is rebuilt smaller, from the approved mock. Delete area edge to edge on top (same 52dp height), drag handle beside a 280dp label field in the middle, bottom row with Size on the left and Distance and Speed on the right. − and + buttons 36dp (were 48dp). Built as Build 10. Not yet built.
3. Stick and D-pad directions can be mapped (Android 14 and up). New `service/StickDirections.kt` (`StickKeys` codes for each stick direction; D-pad directions use the normal D-pad keycodes; `StickDirectionTracker` turns axis values into presses and releases, with unit tests) and `service/StickAxisReader.kt` (reads a `MotionEvent`, finding the right stick on Z/RZ or RX/RY). The button-placing screen reads movement while waiting for a button and ignores the arrow presses Android makes up from it. The accessibility service turns on `motionEventSources = SOURCE_JOYSTICK` only while mapping is on, the active profile has a stick or D-pad direction mapped, and the placing screen and drawer text boxes are closed, because while it listens no stick or D-pad movement reaches the app on screen. Built as Build 9.
4. Scroll Distance is now 1 to 100 (steps of 1 up to 10, then 5): 1 drags about 20dp, 100 drags 90% of the screen height, evenly spread between. Shown as a plain number. Built as Build 9.
5. Scroll buttons: changed each scroll to one plain swipe (no held stroke or end pause), since Build 7's version did nothing on device. Slow swipes only drift a little after lifting. Built as Build 8 (tag `build-8`, test pre-release).

## 2026-12-03

1. Special scroll buttons. Targets now have an action (`TargetAction`: tap, scroll up, scroll down) plus `scrollDistancePercent` and `scrollSpeed`; older saved targets load as taps. Button-placing screen: new "+ Special" toolbar button (same height and color as "+ Add", narrower; "+ Add" and "Done" are now at least 96dp wide) opens a pick list (Scroll screen up, Scroll screen down); after picking, the next pressed button is assigned and "+ Add" goes back to normal. Scroll circles show a drawn arrow unless labeled. With a scroll circle selected, the movable box shows Size and Label as before, then Distance (5 to 90% of the screen, steps of 5, default 25%) and Speed (1 to 5, default 3) at the bottom. During play, a press does one slow vertical swipe through the circle's spot, then a short still pause so the page stops without flinging; holding repeats swipes until release (60 s safety stop). New `service/ScrollGestureMath.kt` with unit tests. Built as Build 7 (tag `build-7`, test pre-release); not yet tested on a device.
2. Mapping tab: the profile picker, Rename, and + New no longer have the lighter gray fill; they match the card's gray, with just the outline. In Build 7.
3. Heat reading for tablets that block the CPU and GPU temps. New `telemetry/HeatLevel.kt` (labels, percent lines, fallbacks) with unit tests. `TelemetrySampler` now reads Android's thermal status, thermal headroom, and (Android 15 and up) the tablet's headroom thresholds, and flags when both chip temps are unreadable. A "HEAT" row is shown under FPS on the rail and the Stats tab only in that case. The temp alert has a second part, a heat percent stepper (new setting `heatAlertThresholdPercent`, default 100%), and the sliver pulses when either part is reached. Built as Build 6 (tag `build-6`, test pre-release); not yet tested on a device.
4. Bigger text and buttons in the Mapping tab and the button-placing screen, so they are easier to read and tap. Mapping tab: larger text throughout, a full-width profile picker, Rename and + New as real buttons, and "Delete profile" on its own line as a quiet grey outlined button. The delete question now has full-size Cancel and Delete buttons. Switch profile rows are at least 48dp tall and the Close button is gone (tap outside to close). Button-placing screen: the delete area and the label box are joined into one box with its own drag handle, so it can be moved off any spot where a circle needs to go; the circle release hit-test follows the box's live position. Toolbar buttons are 48dp tall and read "+ Add" and "Done". The "press a key" prompt has bigger text and a real Cancel button. Circle names use larger text; circle size is unchanged. Built as Build 3 (tag `build-3`, test pre-release); not yet tested on a device.
5. Added `android:isAccessibilityTool="true"` to the accessibility service config (`res/xml/accessibility_service_config.xml`). Nothing else changed. Built as Build 2 (tag `build-2`, test pre-release). Tested on the Snapdragon Galaxy Tab S9+: the "can view and control your screen" reminders stopped.

## 2026-12-02

1. Keyboard keys can now be mapped, alongside controller buttons. New `service/BindableKeys.kt` holds the one list of mappable keys, used by both the editor and the play-time filter: every key that normally comes on a keyboard, including modifiers (Shift, Ctrl, Alt, Win, Fn, lock keys), Backspace, Print Screen, Pause, Menu, and the media and volume keys. Escape and the keyboard Home key are mappable. Only the Android Back key, the Android system Home key, and the power key are never mapped. Keyboard keys show as "⌨" plus the key name in the editor, so "⌨A" is not confused with controller "A". The editor prompt now reads "Press a controller button or keyboard key". Mapped keys pass through while the profile name box is open. Unit tests updated and added. Built as Build 1 (tag `build-1`, test pre-release); not yet tested on a device.
2. Rewrote the old code comments that mentioned watched apps so they describe the current tile-only on/off model. Comments only; no behavior change.
3. Retired the original design files from the repo: `sliver-spec.md` and the four HTML mockups. They described an older design. `CONTEXT.md` and the handoff no longer point to them.
4. Official Release 1 built and published (tag `official-1`). Tested on the Snapdragon Galaxy Tab S9+ and working.
5. Build workflow: the Android SDK setup step now installs only `platform-tools`. Its default list included the retired `tools` package, which made the first Official Release run fail.
6. Renamed user-facing text from "Sliver" to "Sliver Game Panel": the quick settings tile label, the status notification title and text, the notification channel description (which also dropped "watched app"), and the accessibility service description.
7. Added `handoff/todo.md` with a start-here section for coding sessions, the current state, and the next steps.
8. README expanded into a full front page: Features, Device support, Permissions, Accessibility, Getting it, and License sections, written from the app's own text and the current code.
9. Added `.github/workflows/about.yml` and `.github/about.txt`. Editing `about.txt` and pushing to `main` updates the About description. The text matches the README summary.
10. About text and README summary rewritten from the app's own description, using the proper names: Sliver Game Panel and Snapdragon Samsung Galaxy Tab S9+. It notes that on other chips only the temperature readings may not work.
11. Device references changed to the Snapdragon Galaxy Tab S9+ everywhere: `CONTEXT.md`, `sliver-spec.md`, `docs/adr/0002`, `docs/adr/0003`, and `sliver-closed-mockup.html`. Removed the Tab S10+ and MediaTek mentions.

## 2026-12-01

1. Added the `handoff/` folder.
2. Added the manual build and release workflow (`.github/workflows/build-release.yml`) with test and official release lines.
3. Added release signing to `app/build.gradle.kts`, read from GitHub Secrets at build time.
4. Version code and version name are now set by the workflow.
5. Added `LICENSE.md` (PolyForm Noncommercial 1.0.0).
6. Release names changed to plain numbers: "Build N" for tests, "Official Release N" for official releases.
7. Package ID and Kotlin package renamed to `com.sliver.gamepanel`.
8. App name under the launcher icon set to "Sliver Game Panel".
9. Added `README.md` (repo front page) with the Contributors list.
10. Setup screen text: app name changed to "Sliver Game Panel", Contributors card updated to match the README, and the ideas/requests line now points to the Contributors contact.
11. GitHub About description set by hand by the maintainer.
