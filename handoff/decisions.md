# Decisions

Newest first. Each entry says what was decided and, where useful, why.

## 2026-12-03

### Agreed

1. Off means fully off: when Sliver is switched off (quick settings tile or the switch on the app's main screen), nothing is mapped, the stick mouse is gone, and Sliver stops reading buttons and sticks. The main screen has its own on/off switch at the top, the same as the tile.
2. Tap flash: one "Tap flash" switch on the Mapping tab, under the Mapping switch, for all buttons. It flashes for tap buttons only, never for scroll buttons. When the stick mouse is added, left and right clicks flash, but pointer movement and scrolling do not. A bigger touch area for Size was turned down: Android only touches exact points, and apps use the touch's center anyway; Size stays for visibility and sizes the flash.
3. Special scroll buttons, added from a "+ Special" button on the button-placing toolbar, for smooth reading in books, PDFs, slides, and flashcards.
   1. Pick list: "Scroll screen up" and "Scroll screen down". Pick one, press the button to assign, and the toolbar goes back to normal "+ Add" mode. Adding another special means tapping "+ Special" again.
   2. Toolbar order: drag handle, profile name, "+ Special", "+ Add", "Done". "+ Special" matches "+ Add" in height and color but is narrower; "+ Add" and "Done" are bigger.
   3. A scroll circle shows a down or up arrow. Its movable box shows Size and Label as usual (Size buttons unchanged), then Distance and Speed at the bottom so they stand out. These two show only for scroll circles.
   4. Distance is the percent of the screen height one press moves (default 25%, so four presses move one screen). Speed is how fast it glides, 1 slowest to 5.
   5. A tap moves one Distance; holding keeps scrolling slowly until release. "Scroll down" moves further down the page (the finger swipes up).
   6. Distance is a level from 1 to 100. 1 barely moves the page (about a 20dp drag); 100 drags most of the screen.
   7. Scroll buttons can be assigned to a stick or D-pad direction (Android 14 and up). They are meant for reading, not games: while a profile with a stick or D-pad direction is active and mapping is on, no stick or D-pad movement reaches the app on screen, since Android only lets Sliver take all of it or none.
4. Heat reading for tablets that block the chip temperature files (for example the MediaTek Galaxy Tab S10, where the CPU and GPU temps read "n/a"). It uses Android's own thermal status and thermal headroom, which any app can read without root, Shizuku, or ADB. The existing CPU, GPU, battery, and RAM readings are not changed.
   1. A "HEAT" row sits right under FPS on the rail (shows a percent) and on the Stats tab (HEAT, status label, percent, and a bar). It shows only when the CPU and GPU temps can't be read.
   2. The percent is thermal headroom times 100. 100% is where heavy slowdown (Android's Severe level) starts, and it can go above 100%. 0% is not a temperature. It mostly follows the skin temperature, not the chip.
   3. Android's seven status levels are shown with plain labels: None = "Normal", Light = "Light slowdown", Moderate = "Some slowdown", Severe = "Heavy slowdown", Critical = "Max slowdown", Emergency = "Shutting parts off", Shutdown = "Shutting down".
   4. Bar color uses the tablet's own percent lines for each level (Android 15 and up): amber from "Some slowdown", rose from "Heavy slowdown". Backup lines when the tablet gives none: 60, 80, 100, 120, 140, 160%. Only 100% is fixed by Android.
   5. The temp alert has two parts on every tablet, sharing one switch: degrees (as before) and heat percent (default 100%, 50 to 150%, steps of 10). Either one pulses the sliver.
   6. Turned down for now: Shizuku or ADB access for exact chip degrees, since the app works without root, Shizuku, or ADB.
5. The accessibility service is marked as an accessibility tool (`android:isAccessibilityTool="true"`). Android's Permission controller keeps showing "this app can view and control your screen" reminders, and it skips them for services marked this way. The reminder's notifications can't be turned off in Settings, and blocking them with ADB is unreliable. The flag does not change what the app can do. Google Play allows it only for real accessibility apps; this app is not distributed on Play. If it is ever published there, review this decision.

## 2026-12-02

### Agreed

1. The repo's About description is set by a workflow (`.github/workflows/about.yml`) from `.github/about.txt`, because remote editing sessions cannot change repo settings. It runs only when that file changes, never builds anything, and needs the `ABOUT_TOKEN` secret (a fine-grained token for this repo only, with Administration read and write).
2. The About box does not need to be filled in. The README is the app's description, so the `ABOUT_TOKEN` secret will not be added. Do not raise this again.
3. The quick settings tile label, the status notification, and the accessibility service description say "Sliver Game Panel". The Setup screen line "find the Sliver tile" and the drawer header stay "Sliver".

## 2026-12-01

### Agreed

1. This repo (`Sliver-Game-Panel`) is the single home for the app. Code, builds, and releases all live here.
2. The project stays separate from other repos.
3. Builds and releases run only when the maintainer asks. No build on push.
4. Handoff edits never trigger a build or release.
5. Two release lines with plain numbers: test builds ("Build 1", "Build 2" ...) and official releases ("Official Release 1", "Official Release 2" ...). Each line counts on its own.
6. Both lines are signed with the app's own release key, kept in GitHub Secrets.
7. `versionCode` comes from the workflow run number, so every new build can install over the previous one.
8. The handoff is written for a public audience. No personal information.
9. Testing stays light. This is a small app and does not need a heavy test process.
10. License: PolyForm Noncommercial 1.0.0 (`LICENSE.md`), copyright ATLVSCW.
11. Package ID changed to `com.sliver.gamepanel`. Keep it fixed from here on. Older installs under the previous ID must be uninstalled once.
12. The app's official name, shown under the launcher icon, is "Sliver Game Panel" (the repo name without hyphens).
13. Credits on the repo front page: ATLVSCW (Creator, Designer, and Maintainer) and Peteybytes (Version 1 Developer and Collaborator). A fuller explanation will be added later.
14. The only device named anywhere in the project is the Snapdragon Galaxy Tab S9+. The setup screen, `CONTEXT.md`, `sliver-spec.md`, the ADRs, and the mockups all say this.

### Pending

1. Whether the quick settings tile, notification, drawer header, and accessibility description (all still "Sliver") should change to "Sliver Game Panel". The full name may be cut off on the tile.
2. Build 1 has not been run yet. It will be the first real test of the build workflow, signing, and the package rename.

### Turned down

1. A separate private folder or second repo for working notes.
2. Automatic builds on every push.
3. Semantic version numbers (like v1.0.0) for release names.
