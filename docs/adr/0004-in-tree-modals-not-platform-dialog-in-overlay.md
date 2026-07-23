# ADR-0004: Custom in-tree Compose modals, not `androidx.compose.material3.AlertDialog`, for any UI hosted inside the overlay windows

- **Status:** Accepted
- **Date:** 2026-07-22
- **Context source:** `specs/sliver-toggle-revamp/spec.md` (Goal 5, AC7/AC8 — profile create/rename
  crash fix), end-user crash report (`feedback.md`)

## Context

The end user reported that both "+ New profile" and "Rename profile" in the Mapping tab crash the
app immediately on tap. Both actions are wired through `ShelfMappingTab.kt`'s `NamePromptDialog`,
which — like the tab's `SwitchProfileDialog` — is built on
`androidx.compose.material3.AlertDialog`.

The shelf/drawer (and everything in it, including `ShelfMappingTab`) is not hosted inside an
`Activity`. It's a `ComposeView` added directly to a `WindowManager` from `OverlayService`, a
`Service` with no window token of its own (see ADR-0001's `OverlayLifecycleOwner`, and
`OverlayService`'s own doc comment: "no host Activity"). Compose Material3's `AlertDialog`
delegates to `androidx.compose.ui.window.Dialog`, whose platform implementation constructs a real
`android.app.Dialog` and adds its window as `TYPE_APPLICATION` — a window type that requires a
valid **Activity** window token. A `Service`-derived `Context` has none, so the platform rejects
the add with `WindowManager$BadTokenException` the instant the dialog tries to show. This is a
well-documented Android platform limitation (any `Dialog`/`AlertDialog` shown from a non-Activity
context fails the same way), not a bug in `ProfileNaming` or the profile-persistence code — both
were checked and are correct (see the toggle-revamp research handoff).

`WatchedAppsScreen.kt`'s `InstalledAppPickerDialog` uses the identical `AlertDialog` API and works
fine today, because it's hosted inside `MainActivity` — a real `Activity` with a valid token. That
this pairing (same API, different host) produces "works" vs. "always crashes" is exactly what
makes the bug non-obvious from reading `ShelfMappingTab.kt` alone.

`SwitchProfileDialog` shares the same root cause and — although the user didn't report it —
structurally must crash identically; it is fixed alongside the other two rather than left as a
latent duplicate of the same bug.

## Decision

Any modal UI hosted inside an overlay window (the shelf/drawer, or any future overlay surface)
must be built as an **in-tree Compose modal** — ordinary composables (a full-size `Box` scrim +
a `ShelfCard`-styled panel) rendered as part of the *already-added* overlay window's own content,
gated by a `remember { mutableStateOf(false) }` boolean exactly as `showSwitchDialog` /
`showNewProfileDialog` / `showRenameDialog` already do — never `androidx.compose.material3.Dialog`
/ `AlertDialog` / `Popup`, which all require their own platform window and therefore their own
valid window token.

This is not a new pattern for the project: `PlacementEditor.kt` already renders its full-screen
dim scrim and floating toolbar chrome this way — a `Box.fillMaxSize()` scrim plus plain Compose
content, no platform `Dialog` — inside the same kind of Service-hosted overlay window. The fix
extends that existing precedent to `ShelfMappingTab`'s three profile dialogs instead of introducing
a second technique (e.g. forcing the `Dialog`'s window type to `TYPE_APPLICATION_OVERLAY` via
`Dialog.window?.setType(...)`), which would work but would leave two different modal-hosting
techniques in the codebase for no functional benefit and would still require assembling a manual
window-token/lifecycle setup analogous to what `OverlayLifecycleOwner` already solves once for the
shelf window itself.

## Consequences

- **Positive:** Fixes the crash for all three profile dialogs with one reusable modal building
  block instead of three ad hoc patches. Consistent with the project's existing overlay-content
  precedent (`PlacementEditor`), so there is exactly one way to build modal UI inside an overlay
  window, not two. No new permissions, dependencies, or window-token plumbing — the modal renders
  inside the shelf `ComposeView` that already has a valid, working `OverlayLifecycleOwner`.
- **Negative / limits:** Loses `AlertDialog`'s built-in platform affordances (back-button dismiss,
  outside-touch dismiss, focus/IME handling) "for free" — the in-tree replacement must reimplement
  whatever subset of that behavior the UX still needs (at minimum: tap-scrim-to-dismiss, matching
  `PlacementEditor`'s existing scrim-tap-to-cancel behavior). `ShelfMappingTab.kt` grows a bit more
  Compose UI code instead of a few-line `AlertDialog` call.
- **Reversibility:** low-to-moderate. The rule is narrow in scope (overlay-hosted UI only —
  `MainActivity`/`OnboardingScreen`/`WatchedAppsScreen`, all real `Activity`-hosted, are unaffected
  and may keep using `AlertDialog` normally) but is foundational for *any* future modal added
  inside the shelf/drawer or `PlacementEditor`: recorded as an ADR because the platform failure mode
  is surprising without this context (identical code, host-dependent crash) and because silently
  reaching for `AlertDialog` again in overlay content would reintroduce the same crash class.
