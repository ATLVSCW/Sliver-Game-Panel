package com.peteybytes.sliver.ui.theme

import android.content.Context
import android.provider.Settings

/**
 * System reduced-motion ("remove animations") detection (task 18, AC9).
 *
 * The spec requires that "motion respects system reduced-motion" (spec.md AC9); this is the one
 * signal every animated transition in the overlay is gated on. There is **no** Jetpack Compose
 * built-in composition-local for reduced motion at this project's dependency versions (Compose BOM
 * `2024.12.01` / `androidx.compose.ui:ui-android:1.7.6`, per `gradle/libs.versions.toml`), so we
 * read the platform setting directly rather than deferring to a framework primitive that doesn't
 * exist yet.
 *
 * The signal read is [Settings.Global.ANIMATOR_DURATION_SCALE] — a float the OS sets to `0` when the
 * user has turned animations off (Developer Options "Animator duration scale" = "Animation off", and
 * on the target device's One UI, the accessibility "Remove animations" toggle drives the same
 * underlying global). This constant and `Settings.Global.getFloat` are available since API 17, well
 * below this project's `minSdk 31` floor (ADR-0002), so no version guard is needed.
 *
 * The value is read fresh at each overlay window's add time (same read-once-with-sane-default pattern
 * this codebase already uses for `Settings.dockSide`/`sliverStyle`/`shelfSizingMode`) — a change to
 * the OS animation scale mid-session is picked up naturally on the next window add. The end-user does
 * not toggle "remove animations" during a single gameplay session in practice, so a live observer for
 * this global would be machinery beyond what AC9 needs.
 */

/**
 * Pure predicate: is reduced-motion active given the raw [Settings.Global.ANIMATOR_DURATION_SCALE]
 * value? The OS reports exactly `0f` when the user has disabled animations; any positive scale
 * (`0.5f`, `1f`, `2f`, ...) means animations are on (possibly sped up/slowed down, which we honor as
 * "animate normally" — only a hard `0` means "no motion"). Extracted so this trivial-but-easy-to-get-
 * backwards check is unit-testable on the plain JVM, matching this codebase's pure-function-extraction
 * precedent (e.g. `TempAlertMath`, `ThermalZones.millidegreesOrDegreesToCelsius`).
 */
fun isReducedMotion(animatorDurationScale: Float): Boolean = animatorDurationScale == 0f

/**
 * Reads the live system reduced-motion state from [context]. Defaults to `1f` (animations on) if the
 * setting is somehow unreadable, so a read failure degrades to "animate normally" rather than
 * silently suppressing all motion.
 */
fun reducedMotionActive(context: Context): Boolean =
    isReducedMotion(
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ),
    )
