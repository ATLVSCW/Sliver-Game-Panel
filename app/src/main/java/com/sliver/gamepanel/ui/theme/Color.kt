package com.sliver.gamepanel.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Sliver's hand-built "silver & spectral violet" palette.
 *
 * Every value below is lifted verbatim from the `:root` CSS custom properties shared across
 * the four HTML mockups at the repo root (sliver-closed-mockup.html, drawer-open-mockup.html,
 * drawer-stats-mockup.html, mapper-bar-mockup.html). Do NOT substitute Material 3 default
 * generator colors here — idle state is silver-grey + deep indigo-violet ink, spectral violet
 * is reserved strictly for active/live elements (see CONTEXT.md "Idle = silver, alive = violet").
 */

// ---- Silver surface tones (--silver-hi / --silver / --silver-lo / --seam) ----

/** `--silver-hi: #e8e7ea` — brightest frosted-surface highlight, dial centers, sliver top gradient stop. */
val SilverHi = Color(0xFFE8E7EA)

/** `--silver: #d9d7dc` — base silver surface tone; also the launcher glyph grey from task 1. */
val Silver = Color(0xFFD9D7DC)

/** `--silver-lo: #c7c4cc` — darker silver, drawer gradient's lower stop. */
val SilverLo = Color(0xFFC7C4CC)

/** `--seam: #b3afba` — hairline divider / border grey used throughout (rail dividers, card borders). */
val Seam = Color(0xFFB3AFBA)

// ---- Drawer-only greys (open shelf/drawer palette, task 9 of the toggle-revamp spec) ----
//
// These are additive, NOT repointed versions of the Silver tones above: `Silver`/`SilverHi`/
// `SilverLo`/`Seam` stay exactly as defined above and remain in use, unchanged, by
// `PlacementEditor.kt`/`MainActivity.kt`/`OnboardingScreen.kt` and the collapsed sliver. Only the
// open drawer's rail/main-column/cards/dividers (`overlay/ShelfPanel.kt`,
// `overlay/ShelfTelemetryRail.kt`, `overlay/ShelfSharedControls.kt`, `overlay/ShelfStatsTab.kt`,
// `overlay/ShelfMappingTab.kt`) are repointed to these. See CONTEXT.md's "Open-drawer greys".

/** Drawer panel fill — the telemetry rail and main column render this as one flat shade. */
val DrawerPanel = Color(0xFFA6A9BA)

/** Inner card/bubble fill (stat cards, mapping on/off toggle, Key adapter button, target rows) —
 * kept lighter than [DrawerPanel] so they still read as raised. */
val DrawerCard = Color(0xFFC4C6D2)

/** Divider seam / card border grey for the open drawer. */
val DrawerDivider = Color(0xFF8E90A2)

// ---- Ink (deep indigo-violet text, at rest) ----

/** `--ink: #210452` — primary ink color for headings, values, at-rest text. */
val Ink = Color(0xFF210452)

/** `--ink-soft: #3c2a6e` — secondary ink, slightly lighter (chip/profile text, target names). */
val InkSoft = Color(0xFF3C2A6E)

/** `--ink-faint: #6f639a` — tertiary ink, labels/captions/units. */
val InkFaint = Color(0xFF6F639A)

// ---- Spectral violet (active/live accent — the ONLY warm-active color family) ----

/** `--spectral: #7f00ff` — the spectral violet: lit seam, live values, selected tab, pressed states. */
val Spectral = Color(0xFF7F00FF)

/** `--spectral-soft: #9a3cff` — lighter spectral, gradient midpoints and glow highlights. */
val SpectralSoft = Color(0xFF9A3CFF)

/** The collapsed sliver's thin lit line only: a bluer violet than [Spectral], which read as reddish there. */
val SliverLine = Color(0xFF7319FF)

/** The lighter middle of the thin lit line: the same hue as [SliverLine], brighter. */
val SliverLineSoft = Color(0xFF8333FF)

/** `--violet-rich: #5805d8` — richer/darker violet, gradient's other stop (switches, active tabs, chips). */
val VioletRich = Color(0xFF5805D8)

// ---- Metric bands (violet normal / amber elevated / rose hot — the only non-violet accents) ----

/** Amber metric band — elevated. Per CONTEXT.md / plan.md, not the mockups' draft `--warn:#c98a00`. */
val Amber = Color(0xFFFFC96F)

/** Rose metric band — hot/critical. Per CONTEXT.md / plan.md, not the mockups' draft `--hot:#d43f6d`. */
val Rose = Color(0xFFFF6F9A)

// ---- Background / chrome (outside the frosted drawer) ----

/** Mockup `<body>` background — the dark surrounding chrome the tablet frame sits on. */
val StageBackground = Color(0xFF0B0714)

/** Tablet bezel color from the mockups' `.tablet` border. */
val BezelDark = Color(0xFF17131F)
