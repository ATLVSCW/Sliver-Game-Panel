package com.peteybytes.sliver.ui.theme

import android.graphics.RenderEffect
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Sliver's "frosted surface" look — the translucent silver panel used by the drawer, rail,
 * stat cards, chips, and the floating mapper bar in the mockups (`.drawer`, `.stat`, `.bar`,
 * `.rail`, `.row-toggle`, etc). All of those share the same recipe:
 *
 *  1. A backdrop blur behind the surface (`backdrop-filter: blur(8-10px)` in CSS).
 *  2. A translucent silver gradient fill (`rgba(232,231,234,.94) -> rgba(217,215,220,.96)`).
 *  3. A 1px hairline border in [Seam] (`border: 1px solid var(--seam)`).
 *  4. A soft outward glow, usually spectral-tinted (`box-shadow: 0 ... rgba(127,0,255,...)`).
 *
 * Blur uses the platform [RenderEffect] (`RenderEffect.createBlurEffect`), which is available
 * unconditionally on API 31+. Per ADR-0002, minSdk is already 31, so no SDK-version fallback
 * branch is written here — the app's floor guarantees this API exists.
 */

/** Default blur radius approximating the mockups' `backdrop-filter: blur(8-10px)`. */
val FrostedBlurRadius: Dp = 12.dp

/** Default corner radius shared by most frosted cards/rows in the mockups (`border-radius: 12px`). */
val FrostedCornerRadius: Dp = 12.dp

/**
 * Applies the native backdrop blur used behind every frosted surface. Because Compose has no
 * true "blur what's behind me" primitive, this blurs the content drawn *within* this modifier's
 * node (typically a background/backdrop layer placed just behind the frosted fill) — the same
 * technique the mockups approximate with CSS `backdrop-filter`.
 */
fun Modifier.frostedBlur(radius: Dp = FrostedBlurRadius): Modifier = this.graphicsLayer {
    val px = radius.toPx()
    if (px > 0f) {
        renderEffect = RenderEffect
            .createBlurEffect(px, px, Shader.TileMode.CLAMP)
            .asComposeRenderEffect()
    }
}

/**
 * Draws a soft outward edge glow in [color], approximating the mockups' spectral box-shadows
 * (e.g. `.drawer::before { box-shadow: 0 0 12px rgba(127,0,255,.55); }`). This is a cheap
 * multi-pass blurred-outline approach rather than a true shadow, since Compose shadows don't
 * support colored/soft glow out of the box.
 */
fun Modifier.softEdgeGlow(
    color: Color = Spectral,
    shape: Shape = RoundedCornerShape(FrostedCornerRadius),
    glowRadius: Dp = 10.dp,
    alpha: Float = 0.45f,
): Modifier = this
    .graphicsLayer {
        val px = glowRadius.toPx()
        if (px > 0f) {
            renderEffect = RenderEffect
                .createBlurEffect(px, px, Shader.TileMode.DECAL)
                .asComposeRenderEffect()
        }
    }
    .background(color.copy(alpha = alpha), shape)

/**
 * The full frosted-surface treatment as a standalone container: translucent silver gradient
 * fill, hairline [Seam] border, rounded corners, and content slot. This is the composable
 * building block other UI (drawer, rail, stat cards, mapper bar — built in later tasks) will
 * wrap their content in.
 *
 * Matches the mockups' shared frosted recipe, e.g. `drawer-open-mockup.html`:
 * `.drawer{background:linear-gradient(165deg, rgba(232,231,234,.94), rgba(217,215,220,.96));
 * border-left:1px solid var(--seam); box-shadow:-14px 0 44px rgba(10,5,25,.45);
 * backdrop-filter:blur(10px);}`
 */
@Composable
fun FrostedSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(FrostedCornerRadius),
    borderColor: Color = Seam,
    fillTopLeft: Color = SilverHi.copy(alpha = 0.94f),
    fillBottomRight: Color = Silver.copy(alpha = 0.96f),
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .background(
                brush = Brush.linearGradient(
                    colors = listOf(fillTopLeft, fillBottomRight),
                    start = Offset.Zero,
                    end = Offset.Infinite,
                ),
                shape = shape,
            )
            .border(width = 1.dp, color = borderColor, shape = shape),
    ) {
        content()
    }
}
