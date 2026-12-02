# ADR-0002: `minSdk 31` (Android 12) as the minimum-supported floor

- **Status:** Accepted
- **Date:** 2026-07-17
- **Context source:** `specs/sliver/plan.md`

## Context

Sliver's optimization target is a single modern tablet — the Snapdragon Galaxy Tab S9+, One UI 8 /
Android 16 (API 36) — with only best-effort support promised for other Android tablets. The
"silver & spectral violet" theme calls for frosted/translucent surfaces (real blur where supported,
high-alpha solid fallback otherwise). Native blur via `RenderEffect.createBlurEffect` requires
**API 31+**. Cache-size display uses `StorageStatsManager` (API 26+). We had to choose a `minSdk`.

Options considered: API 26 (widest reach, but blur needs an API-gated fallback branch), **API 31**
(native blur, clean API surface, drops pre-2021 devices), API 34 (fewest compat shims, narrowest
reach).

## Decision

Set **`minSdk 31`**, `compileSdk`/`targetSdk 36`.

## Consequences

- **Positive:** native `RenderEffect` blur means the frosted-glass look needs **no separate
  fallback code path** at our floor; `StorageStatsManager` and all telemetry APIs are available
  without version guards; simplest possible code.
- **Negative:** excludes devices older than Android 12. Acceptable — the product targets one modern
  tablet and only promises *best-effort* elsewhere via device-agnostic telemetry + manual pickers.
- **Reversibility:** lowering `minSdk` later is possible but would require auditing API usage and
  adding a blur fallback branch; raising it is trivial. Recorded as an ADR because it is a
  foundational, project-wide constraint whose rationale (blur + clean API surface) is non-obvious.
