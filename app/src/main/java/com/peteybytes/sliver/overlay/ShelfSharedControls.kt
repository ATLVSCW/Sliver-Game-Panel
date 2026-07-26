package com.peteybytes.sliver.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.peteybytes.sliver.ui.theme.DrawerCard
import com.peteybytes.sliver.ui.theme.DrawerDivider
import com.peteybytes.sliver.ui.theme.Spectral
import com.peteybytes.sliver.ui.theme.VioletRich

/**
 * A small on/off switch matching `drawer-stats-mockup.html`'s `.switch` (38x21dp pill, violet-rich
 * -> spectral gradient thumb-track when on, silver/seam when off, white thumb). No Material 3
 * `Switch` is used (per this project's "no Material 3 default colors" rule, task 2) — this is a
 * minimal hand-built equivalent using only existing theme tokens ([VioletRich]/[Spectral]/
 * [DrawerDivider] — task 9's drawer-scoped repoint of what was originally the shared `Seam` token
 * here).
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
        Modifier.background(DrawerDivider.copy(alpha = 0.5f))
    }
    // The gesture detector is keyed on Unit so it launches once and is never restarted — a stable
    // `onCheckedChange` reference (the common case: a toggle wired straight to a caller param) would
    // otherwise leave the block capturing a stale `checked` forever, so the first tap flips it but
    // every subsequent tap re-sends the same value and the switch appears stuck until the tab is
    // re-composed. rememberUpdatedState keeps both reads pointing at the latest recomposition.
    val currentChecked by rememberUpdatedState(checked)
    val currentOnCheckedChange by rememberUpdatedState(onCheckedChange)
    Box(
        modifier = Modifier
            .width(38.dp)
            .height(21.dp)
            .clip(RoundedCornerShape(12.dp))
            .then(trackModifier)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    val up = waitForUpOrCancellation()
                    if (up != null) currentOnCheckedChange(!currentChecked)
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
            // Opaque DrawerCard (rather than a translucent white overlay) so this card renders
            // as the exact #C4C6D2 spec'd for the open drawer's inner cards/bubbles.
            .background(DrawerCard)
            .border(width = 1.dp, color = DrawerDivider, shape = RoundedCornerShape(12.dp))
            .padding(horizontal = 11.dp, vertical = 9.dp),
    ) {
        content()
    }
}

/**
 * Dim scrim behind a [ShelfModal]'s panel — the same value `PlacementEditor.kt` uses for its
 * fullscreen editor scrim, reused here so overlay-hosted modals dim their backdrop identically.
 */
private val ShelfModalScrimColor = Color(0x6B0A0516)

/**
 * The reusable in-tree modal for **overlay-hosted** content (ADR-0004): a full-size dim scrim
 * ([Box.fillMaxSize] over [ShelfModalScrimColor]) with a centered [ShelfCard]-styled panel,
 * rendered as ordinary composable content inside the *already-added* shelf/drawer window — gated by
 * a `remember { mutableStateOf(false) }` boolean by the caller, exactly like the dialog booleans it
 * replaces.
 *
 * This deliberately does **not** use `androidx.compose.material3.Dialog`/`AlertDialog`/`Popup`: each
 * of those builds its own platform window requiring a valid **Activity** window token, which the
 * `Service`-hosted overlay has none of, so any of them throws `WindowManager$BadTokenException` the
 * instant it shows (see ADR-0004 for the full root cause). It follows `PlacementEditor.kt`'s
 * existing precedent instead — a `fillMaxSize` `Box` scrim plus plain Compose content, no platform
 * `Dialog`.
 *
 * Behavior: a tap anywhere on the scrim *outside* the panel invokes [onDismiss] (matching
 * `PlacementEditor`'s scrim-tap-to-cancel); taps that land on the panel are consumed by
 * [consumeTaps] so interacting with the panel never dismisses the modal. Back-button dismiss and
 * IME/focus handling that `AlertDialog` provided "for free" are intentionally not reproduced here
 * (see ADR-0004's consequences) — the callers being converted never relied on them beyond
 * tap-outside-to-dismiss.
 *
 * @param onDismiss invoked on a scrim tap outside the panel.
 * @param content the panel body, rendered inside a [ShelfCard].
 */
@Composable
fun ShelfModal(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ShelfModalScrimColor)
            .pointerInput(onDismiss) {
                awaitEachGesture {
                    awaitFirstDown()
                    val up = waitForUpOrCancellation()
                    if (up != null) onDismiss()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .widthIn(max = 320.dp)
                .consumeTaps(),
        ) {
            ShelfCard { content() }
        }
    }
}

/**
 * Swallows taps that land on the modal panel so they never reach the scrim's dismiss gesture below.
 * Only an *unconsumed* down reaches here — a down already consumed by an inner control (a button, a
 * text field) is left alone, so those keep working; a down on the panel's own empty space is
 * consumed here, blocking the scrim from treating it as a tap-outside dismiss.
 */
private fun Modifier.consumeTaps(): Modifier = this.pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown().also { it.consume() }
    }
}
