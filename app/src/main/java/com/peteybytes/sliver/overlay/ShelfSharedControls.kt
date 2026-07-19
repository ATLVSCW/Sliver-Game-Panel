package com.peteybytes.sliver.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.peteybytes.sliver.ui.theme.Seam
import com.peteybytes.sliver.ui.theme.Spectral
import com.peteybytes.sliver.ui.theme.VioletRich

/**
 * A small on/off switch matching `drawer-stats-mockup.html`'s `.switch` (38x21dp pill, violet-rich
 * -> spectral gradient thumb-track when on, silver/seam when off, white thumb). No Material 3
 * `Switch` is used (per this project's "no Material 3 default colors" rule, task 2) — this is a
 * minimal hand-built equivalent using only existing theme tokens ([VioletRich]/[Spectral]/[Seam]).
 *
 * Originally task 14's private `TempAlertSwitch` (in `ShelfStatsTab.kt`), extracted here by task
 * P2 so the Mapping tab's on/off toggle reuses the exact same switch styling rather than a second,
 * differently-styled control — [ShelfStatsTab]'s Temp-alert row now calls this same composable.
 */
@Composable
fun ShelfSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val trackModifier = if (checked) {
        Modifier.background(Brush.linearGradient(colors = listOf(VioletRich, Spectral)))
    } else {
        Modifier.background(Seam.copy(alpha = 0.5f))
    }
    Box(
        modifier = Modifier
            .width(38.dp)
            .height(21.dp)
            .clip(RoundedCornerShape(12.dp))
            .then(trackModifier)
            .pointerInput(onCheckedChange) {
                awaitEachGesture {
                    awaitFirstDown()
                    val up = waitForUpOrCancellation()
                    if (up != null) onCheckedChange(!checked)
                }
            }
            .padding(2.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .size(17.dp)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

/**
 * Shared frosted card container matching `ShelfStatsTab`'s original private `StatCard`: a
 * translucent-white, seam-bordered, rounded-12dp box used for every row-shaped piece of shelf
 * content. Extracted here by task P2 so the Mapping tab's rows (toggle, key adapter, profile
 * selector, targets list) read as "the same app" as the Stats tab rather than inventing a second
 * card style.
 */
@Composable
fun ShelfCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.5f))
            .border(width = 1.dp, color = Seam, shape = RoundedCornerShape(12.dp))
            .padding(horizontal = 11.dp, vertical = 9.dp),
    ) {
        content()
    }
}
