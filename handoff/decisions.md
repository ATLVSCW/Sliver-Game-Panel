# Decisions

Newest first. Each entry says what was decided and, where useful, why.

## 2026-12-03

### Agreed

1. The accessibility service is marked as an accessibility tool (`android:isAccessibilityTool="true"`). Android's Permission controller keeps showing "this app can view and control your screen" reminders, and it skips them for services marked this way. The reminder's notifications can't be turned off in Settings, and blocking them with ADB is unreliable. The flag does not change what the app can do. Google Play allows it only for real accessibility apps; this app is not distributed on Play. If it is ever published there, review this decision.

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
