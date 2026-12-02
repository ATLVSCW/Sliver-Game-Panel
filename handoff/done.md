# Done

Newest first.

## 2026-12-02

1. Rewrote the old code comments that mentioned watched apps so they describe the current tile-only on/off model. Comments only; no behavior change.
2. Retired the original design files from the repo: `sliver-spec.md` and the four HTML mockups. They described an older design. `CONTEXT.md` and the handoff no longer point to them.
3. Official Release 1 built and published (tag `official-1`). Tested on the Snapdragon Galaxy Tab S9+ and working.
4. Build workflow: the Android SDK setup step now installs only `platform-tools`. Its default list included the retired `tools` package, which made the first Official Release run fail.
5. Renamed user-facing text from "Sliver" to "Sliver Game Panel": the quick settings tile label, the status notification title and text, the notification channel description (which also dropped "watched app"), and the accessibility service description.
6. Added `handoff/todo.md` with a start-here section for coding sessions, the current state, and the next steps.
7. README expanded into a full front page: Features, Device support, Permissions, Accessibility, Getting it, and License sections, written from the app's own text and the current code.
8. Added `.github/workflows/about.yml` and `.github/about.txt`. Editing `about.txt` and pushing to `main` updates the About description. The text matches the README summary.
9. About text and README summary rewritten from the app's own description, using the proper names: Sliver Game Panel and Snapdragon Samsung Galaxy Tab S9+. It notes that on other chips only the temperature readings may not work.
10. Device references changed to the Snapdragon Galaxy Tab S9+ everywhere: `CONTEXT.md`, `sliver-spec.md`, `docs/adr/0002`, `docs/adr/0003`, and `sliver-closed-mockup.html`. Removed the Tab S10+ and MediaTek mentions.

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
