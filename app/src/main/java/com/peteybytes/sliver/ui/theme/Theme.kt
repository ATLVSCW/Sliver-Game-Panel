package com.peteybytes.sliver.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Sliver's [MaterialTheme] color scheme, built entirely from the palette tokens in Color.kt.
 *
 * We use [darkColorScheme] purely as a starting *shape* (it has the right set of slots) — every
 * single slot below is explicitly overridden with a Sliver token. None of Compose's generated
 * M3 baseline colors (e.g. the default `#6650a4` purple, `#D0BCFF`, etc.) are used anywhere.
 * Surfaces are silver, "on surface" content is [Ink]/[InkSoft]/[InkFaint], and [Spectral] is the
 * sole primary/active accent — matching CONTEXT.md's "idle = silver, alive = violet" rule.
 */
private val SliverColorScheme = darkColorScheme(
    primary = Spectral,
    onPrimary = Color.White,
    primaryContainer = VioletRich,
    onPrimaryContainer = Color.White,

    secondary = SpectralSoft,
    onSecondary = Color.White,
    secondaryContainer = VioletRich,
    onSecondaryContainer = Color.White,

    tertiary = Amber,
    onTertiary = Ink,
    tertiaryContainer = Amber,
    onTertiaryContainer = Ink,

    error = Rose,
    onError = Color.White,
    errorContainer = Rose,
    onErrorContainer = Color.White,

    background = StageBackground,
    onBackground = SilverHi,

    surface = Silver,
    onSurface = Ink,
    surfaceVariant = SilverLo,
    onSurfaceVariant = InkSoft,

    outline = Seam,
    outlineVariant = Seam,

    inverseSurface = Ink,
    inverseOnSurface = SilverHi,
    inversePrimary = SpectralSoft,

    scrim = Color.Black,
)

/**
 * Sliver's hand-built theme wrapper. Wrap any Sliver Compose content in this instead of a bare
 * [MaterialTheme] — it supplies [SliverColorScheme] and [SliverTypography] so that
 * `MaterialTheme.colorScheme.*` / `MaterialTheme.typography.*` resolve to Sliver's silver &
 * spectral-violet tokens rather than Material 3 defaults anywhere in the tree.
 *
 * Prefer reaching for the named tokens in Color.kt / Type.kt directly ([Ink], [Spectral],
 * [MetricValue], etc.) for anything that needs to match the mockups exactly; this wrapper mainly
 * exists so any incidental use of `MaterialTheme.*` (e.g. from stock Compose components) still
 * degrades to something on-brand instead of M3 purple.
 */
@Composable
fun SliverTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SliverColorScheme,
        typography = SliverTypography,
        content = content,
    )
}
