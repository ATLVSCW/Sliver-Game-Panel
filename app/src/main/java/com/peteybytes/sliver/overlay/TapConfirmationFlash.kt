package com.peteybytes.sliver.overlay

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.peteybytes.sliver.ui.theme.Spectral
import com.peteybytes.sliver.ui.theme.SpectralSoft
import kotlinx.coroutines.launch

/** Duration (ms) of the animated confirmation flash (fast pop-in, fade-out). */
const val TAP_FLASH_MILLIS = 320

/**
 * Duration (ms) the *static* flash is held when system reduced-motion is active — long enough to be
 * clearly seen, then removed by [com.peteybytes.sliver.service.OverlayService]. No pop/fade motion.
 */
const val TAP_FLASH_REDUCED_MILLIS = 140

/** Steady alpha the flash holds in the reduced-motion (no-animation) path. */
const val TAP_FLASH_REDUCED_ALPHA = 0.85f

/**
 * Extra padding (dp) added around the tapped circle when sizing the flash window, so the soft
 * radial glow and the slight scale-pop (up to 1.1x) are not clipped by the window bounds.
 */
const val TAP_FLASH_GLOW_PADDING_DP = 12f

/**
 * The spectral-violet tap confirmation flash (task P5 / AC10): a brief violet burst drawn at the
 * center of its (already-positioned, tap-sized) window when a bound controller press dispatches a
 * tap. This is the canonical CONTEXT.md "alive = violet" pressed/confirmation cue.
 *
 * A pure "value in, pixels out" renderer, mirroring [SliverCollapsed]'s `PulseGlow`/`ThinLine`
 * Canvas composables: the caller ([com.peteybytes.sliver.service.OverlayService]) sizes and
 * positions the window at the tapped screen point and owns the window's teardown timing; this
 * composable only draws + self-animates.
 *
 * Reduced-motion (AC9): when [reduceMotion] is true the pop-in/fade-out animation is dropped
 * entirely — the flash is drawn once at a steady [TAP_FLASH_REDUCED_ALPHA] and simply held (the
 * caller removes the window after [TAP_FLASH_REDUCED_MILLIS]), matching how every other animation in
 * this project degrades under reduced motion (snap to a visible state, no transition).
 *
 * @param radiusPx the tapped target circle's radius in px, so the flash roughly matches the mapped
 *   circle's size rather than a fixed size.
 */
@Composable
fun TapConfirmationFlash(
    radiusPx: Float,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val alpha = remember { Animatable(if (reduceMotion) TAP_FLASH_REDUCED_ALPHA else 0f) }
    val scale = remember { Animatable(if (reduceMotion) 1f else 0.6f) }

    LaunchedEffect(Unit) {
        if (reduceMotion) return@LaunchedEffect
        // Slight scale pop over the whole flash, with alpha rising fast then fading out.
        launch {
            scale.animateTo(1.1f, animationSpec = tween(TAP_FLASH_MILLIS, easing = FastOutSlowInEasing))
        }
        alpha.animateTo(1f, animationSpec = tween(TAP_FLASH_MILLIS / 3))
        alpha.animateTo(0f, animationSpec = tween(TAP_FLASH_MILLIS * 2 / 3))
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val a = alpha.value
        if (a <= 0f) return@Canvas
        val center = Offset(size.width / 2f, size.height / 2f)
        val r = (radiusPx * scale.value).coerceAtLeast(1f)

        // Soft violet glow: bright spectral core fading to transparent at the circle edge.
        drawCircle(
            brush = Brush.radialGradient(
                0.0f to Spectral.copy(alpha = a),
                0.6f to SpectralSoft.copy(alpha = a * 0.7f),
                1.0f to Color.Transparent,
                center = center,
                radius = r,
            ),
            radius = r,
            center = center,
        )
        // Crisp ring at the tapped radius for a clear "flash at the icon" cue.
        drawCircle(
            color = Spectral.copy(alpha = a),
            radius = r,
            center = center,
            style = Stroke(width = 2.dp.toPx()),
        )
    }
}
