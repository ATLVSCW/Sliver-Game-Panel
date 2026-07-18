# ADR-0001: Jetpack Compose for the WindowManager overlay UI

- **Status:** Accepted
- **Date:** 2026-07-17
- **Context source:** `specs/sliver/plan.md`

## Context

Sliver renders its entire UI — the collapsed **sliver**, the finger-tracking drawer, and the rich
**shelf** (telemetry rail, dials, tabs, stat rows, mapping editor) — inside windows added to
`WindowManager` from a foreground service, not inside an Activity. The shelf closely mirrors four
detailed mockups and is component-heavy. We had to pick a UI toolkit for surfaces that live outside
the normal Activity/Fragment lifecycle.

Options considered:

1. **Full Jetpack Compose** — declarative, minimal boilerplate for the rich shelf.
2. **Classic Views + Canvas** — no overlay-lifecycle wiring, but heavy custom-view work for dials,
   bars, and the rail.
3. **Hybrid** — Compose shelf + a Canvas `View` for the thin sliver and drag physics.

## Decision

Use **full Jetpack Compose** for all overlay and config UI.

A `ComposeView` added via `WindowManager` has no Activity to supply lifecycle context, so each
overlay window is given a small `OverlayLifecycleOwner` implementing `LifecycleOwner`,
`SavedStateRegistryOwner`, and `ViewModelStoreOwner`, attached with `setViewTreeLifecycleOwner`,
`setViewTreeSavedStateRegistryOwner`, and `setViewTreeViewModelStoreOwner` before the view is added.
This wiring is encapsulated once and reused for the sliver and shelf windows. The sliver's lit line
and finger-tracking drag are done with Compose `Canvas` + `pointerInput`.

## Consequences

- **Positive:** the mockup's component-heavy shelf maps directly to `@Composable`s; one theme system
  (`SliverTheme`) drives every surface; state flows in via `StateFlow`/`collectAsState`.
- **Negative / cost:** the ViewTree-owner wiring on WindowManager views is a known non-obvious
  gotcha; getting it wrong yields blank overlays or crashes on recomposition. Mitigated by isolating
  it in `OverlayLifecycleOwner` and covering the sliver/shelf window attach path early (task 7).
- **Reversibility:** low — this decision shapes every UI file. Recorded as an ADR for that reason.
