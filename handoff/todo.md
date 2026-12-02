# To Do

Problems found in testing go to the top and are fixed before new features.
Anything a coding session finishes moves to `done.md`.

## Start here (for a new coding session)

1. Read this folder first: `README.md` (workflow and rules), `decisions.md`, `done.md`, `do-not-retry.md`, then this file.
2. `CONTEXT.md` is the current source of truth for terms and behavior.
3. `sliver-spec.md` is the original spec and is partly out of date. Watched apps, auto show and hide, CPU load %, cache assist, and the usage access permission were all removed. Where the spec and `CONTEXT.md` disagree, `CONTEXT.md` wins.
4. Several files point to `specs/...` paths (for example `specs/feedback-round-2/spec.md`). That folder is not in this repo. Treat those references as history only.
5. Builds run only when the maintainer asks (see `README.md`). Pushing code never starts a build.
6. Commits are authored as ATLVSCW. No personal information anywhere in the repo.

## Current state

1. The app code is in `app/`, package `com.sliver.gamepanel`, min SDK 31, target SDK 36.
2. The front page (`README.md` at the repo root) is complete and matches the current features.
3. No build has been run yet in this repo. Build 1 will be the first real test of the workflow, signing, and the package rename.

## Problems

None reported yet.

## Next up

1. Run Build 1 (test line) when the maintainer says so, install it on the Snapdragon Galaxy Tab S9+, and check that it installs, opens, and the quick settings tile works.
2. Fix the stale notification channel description in `OverlayService.kt` (about line 1427). It still says "Shown while the Sliver overlay is active over a watched app." Watched apps were removed.
3. Decide on the short name (see `decisions.md`, Pending 1). The quick settings tile, the notification, the drawer header, and the accessibility service description (`accessibility_service_description` in `strings.xml`) still say "Sliver". The setup screen and launcher already say "Sliver Game Panel".
4. Clean up old comments that still mention watched apps (`SliverCollapsed.kt`, `OverlayService.kt`, `FpsEstimator.kt`, `AndroidManifest.xml`). Comments only, no behavior change.

## Waiting on the maintainer

1. Add the `ABOUT_TOKEN` secret (fine-grained token for this repo only, Administration read and write), then run the "Update About" workflow once to fill in the About box. See `decisions.md` for 2026-12-02.
2. Screenshots for the front page, when available.
