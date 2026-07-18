package com.peteybytes.sliver.overlay

import com.peteybytes.sliver.data.model.ShelfSizingMode

/**
 * Pure layout math for the shelf/drawer window's **height**, given `Settings.shelfSizingMode`
 * (task 10). Extracted out of `OverlayService.buildShelfLayoutParams` for the same reason as
 * `SliverWindowLayout`/`ShelfDragMath`: it's easy-to-get-wrong arithmetic (clamping an estimated
 * content height into a sane range) worth unit-testing on the plain JVM without a device.
 *
 * ## Why an *estimated* content height, not a real Compose measurement
 *
 * `WindowManager.LayoutParams` for the shelf window is constructed in `OverlayService` **before**
 * the `ComposeView` it hosts has ever been measured/laid out (the params are handed to
 * `windowManager.addView`, which is what triggers the first measure pass) — there is no already-
 * measured Compose tree to ask "how tall are you" at the point this decision has to be made. Two
 * options exist for content-height sizing under that constraint:
 *
 *  1. Size the window generously up front (e.g. `WRAP_CONTENT` height, or a fixed estimate), let
 *     Compose lay out within it, and don't attempt to shrink-wrap exactly to the measured content.
 *  2. Add the window once off-screen, measure the real composed content, then call
 *     `updateViewLayout` a second time with the corrected height before revealing it.
 *
 * **Chose (1) via a fixed, generous estimate** ([ESTIMATED_CONTENT_HEIGHT_DP]), matching this
 * task's own placeholder-content scope (task 11+ will add real telemetry sampler content whose
 * height this estimate should comfortably cover — header + tabs + rail-equivalent stat rows).
 * Approach (2) is strictly more precise but adds a second relayout round-trip and measurement-
 * callback plumbing for a window that's about to animate open anyway; that complexity is not
 * justified for a content region whose approximate height is already well known from the mockup
 * (header ~56dp + tab bar ~40dp + up to 6 stat rows * ~64dp + alert row ~50dp, comfortably under
 * 600dp even with generous padding). If a future task finds real content overflowing this
 * estimate, revisiting toward approach (2) is the documented escape hatch.
 */
object ShelfWindowLayout {

    /**
     * Generous fixed estimate of the shelf's content height in dp for [ShelfSizingMode.CONTENT_HEIGHT]
     * — see this object's doc comment for why a fixed estimate (not a real measurement) is used.
     * Sized to comfortably fit the Stats tab's full content (header, tab bar, FPS hero, 5 stat
     * rows, temp-alert row) with room to spare, per `drawer-stats-mockup.html`.
     */
    const val ESTIMATED_CONTENT_HEIGHT_DP = 620

    /**
     * Floor so a content-height window is never absurdly short (e.g. a tiny/oddly-configured
     * screen) — never smaller than the rail alone needs to comfortably show its 6 cells.
     */
    const val MIN_CONTENT_HEIGHT_DP = 360

    /**
     * Resolves the shelf window's height in dp for the given [mode] and [screenHeightDp].
     *
     * - [ShelfSizingMode.FULL_HEIGHT]: spans the entire screen height (task 9's existing
     *   behavior, confirmed unchanged here).
     * - [ShelfSizingMode.CONTENT_HEIGHT]: [ESTIMATED_CONTENT_HEIGHT_DP], clamped to
     *   `[MIN_CONTENT_HEIGHT_DP, screenHeightDp]` so it never estimates taller than the physical
     *   screen (e.g. a small/landscape tablet) or shorter than the sane floor.
     */
    fun windowHeightDp(mode: ShelfSizingMode, screenHeightDp: Float): Int = when (mode) {
        ShelfSizingMode.FULL_HEIGHT -> screenHeightDp.toInt()
        ShelfSizingMode.CONTENT_HEIGHT ->
            ESTIMATED_CONTENT_HEIGHT_DP.coerceIn(MIN_CONTENT_HEIGHT_DP, screenHeightDp.toInt().coerceAtLeast(MIN_CONTENT_HEIGHT_DP))
    }

    /**
     * True if [mode] should vertically center the (shorter-than-screen) window rather than pin it
     * to the top — content-height mode only; full-height mode always spans top-to-bottom so
     * centering is a no-op there.
     */
    fun shouldCenterVertically(mode: ShelfSizingMode): Boolean = mode == ShelfSizingMode.CONTENT_HEIGHT
}
