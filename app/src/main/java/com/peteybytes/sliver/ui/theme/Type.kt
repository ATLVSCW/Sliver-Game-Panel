package com.peteybytes.sliver.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Sliver's two type scales, matching the mockups' `--mono` / `--sans` CSS variables:
 *
 * `--mono: 'SF Mono', ui-monospace, 'Cascadia Code', Menlo, Consolas, monospace;`
 * `--sans: 'Segoe UI', system-ui, -apple-system, Roboto, sans-serif;`
 *
 * None of those specific webfonts are bundled with the app (no font files referenced in the
 * mockups are shipped as assets), so we approximate with Compose's built-in generic families:
 * `FontFamily.Monospace` for telemetry digits/labels, `FontFamily.SansSerif` for UI chrome text.
 * This mirrors the mockups' fallback chains, which both end in a generic family anyway.
 */

/** Monospace family for numeric/telemetry values, unit labels, and mono-styled captions. */
val SliverMonoFamily: FontFamily = FontFamily.Monospace

/** Sans family for headings, body copy, and general UI chrome. */
val SliverSansFamily: FontFamily = FontFamily.SansSerif

/** Large live numeric readout, e.g. the FPS hero value (`.fps-hero .v`, 26px/700). */
val MetricHero = TextStyle(
    fontFamily = SliverMonoFamily,
    fontWeight = FontWeight.Bold,
    fontSize = 26.sp,
    lineHeight = 30.sp,
)

/** Standard stat-row numeric value, e.g. `.stat-val` (15px/700). */
val MetricValue = TextStyle(
    fontFamily = SliverMonoFamily,
    fontWeight = FontWeight.Bold,
    fontSize = 15.sp,
    lineHeight = 18.sp,
)

/** Compact telemetry-rail numeric value, e.g. `.rail .v` (13px/700). */
val MetricValueCompact = TextStyle(
    fontFamily = SliverMonoFamily,
    fontWeight = FontWeight.Bold,
    fontSize = 13.sp,
    lineHeight = 16.sp,
)

/** Uppercase, letter-spaced mono label, e.g. `.stat-label` / `.rail .k` (9px, tracked). */
val MonoLabel = TextStyle(
    fontFamily = SliverMonoFamily,
    fontWeight = FontWeight.Normal,
    fontSize = 9.sp,
    lineHeight = 12.sp,
    letterSpacing = 1.2.sp,
)

/** Small mono unit/caption text, e.g. `.rail .u` / `.caption` (8.5-10px). */
val MonoCaption = TextStyle(
    fontFamily = SliverMonoFamily,
    fontWeight = FontWeight.Normal,
    fontSize = 9.sp,
    lineHeight = 12.sp,
    letterSpacing = 0.8.sp,
)

/** Section heading, e.g. `.head h1` (14.5px/700, sans). */
val SansHeading = TextStyle(
    fontFamily = SliverSansFamily,
    fontWeight = FontWeight.Bold,
    fontSize = 14.5.sp,
    lineHeight = 18.sp,
    letterSpacing = 0.3.sp,
)

/** Body/label text within rows, e.g. `.row-toggle .t b` (12px/600, sans). */
val SansBody = TextStyle(
    fontFamily = SliverSansFamily,
    fontWeight = FontWeight.SemiBold,
    fontSize = 12.sp,
    lineHeight = 16.sp,
)

/** Small sans caption under a body label, e.g. `.row-toggle .t small` (9.5px, sans). */
val SansSmall = TextStyle(
    fontFamily = SliverSansFamily,
    fontWeight = FontWeight.Normal,
    fontSize = 9.5.sp,
    lineHeight = 12.sp,
)

/**
 * A Material 3 [Typography] built entirely from the styles above, so any place that reads
 * `MaterialTheme.typography.*` inside [SliverTheme] still gets Sliver's mono/sans scale rather
 * than M3's default Roboto-based type ramp.
 */
val SliverTypography = Typography(
    displayLarge = MetricHero,
    displayMedium = MetricValue,
    displaySmall = MetricValueCompact,
    headlineLarge = SansHeading,
    headlineMedium = SansHeading,
    headlineSmall = SansHeading,
    titleLarge = SansHeading,
    titleMedium = SansBody,
    titleSmall = SansBody,
    bodyLarge = SansBody,
    bodyMedium = SansSmall,
    bodySmall = SansSmall,
    labelLarge = MonoLabel,
    labelMedium = MonoLabel,
    labelSmall = MonoCaption,
)
