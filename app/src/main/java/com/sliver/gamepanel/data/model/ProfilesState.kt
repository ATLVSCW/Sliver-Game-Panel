package com.sliver.gamepanel.data.model

import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * A single per-orientation placement of a [Target]: normalized center coordinate + radius.
 *
 * Normalized (0f..1f in each axis, matching the fraction-of-screen-dimension convention already
 * used by `Settings.sliverOffsetPortrait`/`sliverOffsetLandscape`), not raw px/dp, so a placement
 * survives resolution/density changes and orientation-specific screen dimensions sanely.
 * [radius] is normalized against the smaller screen dimension (defined precisely by the placement
 * editor in task P3, which is what actually renders these); this task only needs a stable
 * normalized number to round-trip, not the render-time math.
 */
@Serializable
data class Placement(
    val centerX: Float,
    val centerY: Float,
    val radius: Float,
)

/**
 * A saved on-screen tap point belonging to a [Profile] (spec.md "Mapping" vocabulary).
 *
 * [portrait]/[landscape] are independently nullable — a target may be placed in one orientation
 * only, or both. `null` in either slot is the explicit "no placement here" state, distinct from a
 * placement at `(0f, 0f)`; task P6 ("Orientation handling") suspends a target (shows a "remap for
 * this orientation" hint instead of firing) when the *current* orientation's slot is null. Two
 * nullable fields were chosen over an enum-keyed map (e.g. `Map<Orientation, Placement>`) because
 * there are exactly two orientations, both fields are always relevant, and two plain nullable
 * properties keep the JSON flat and the "is this orientation placed?" check a simple null-check
 * rather than a map lookup - no meaningful behavior would be gained from generality here since a
 * third orientation will never exist.
 *
 * [keycodes] is a set (not a single keycode) because the spec allows binding a target to a
 * physical-button *combo*, not just one button.
 *
 * [label] is optional freeform text shown in edit mode only (per spec: "glyphs only in edit mode").
 *
 * [id] is a stable identity independent of list position, needed so P3's editor can update/remove
 * a specific target without relying on index (which shifts under concurrent list mutation).
 */
@Serializable
data class Target(
    val id: String = UUID.randomUUID().toString(),
    val portrait: Placement? = null,
    val landscape: Placement? = null,
    val keycodes: Set<Int> = emptySet(),
    val label: String? = null,
    /** What the target does when its button is pressed. Older saved targets decode to [TargetAction.TAP]. */
    val action: TargetAction = TargetAction.TAP,
    /**
     * Scroll targets only: how far one press scrolls, from 1 (a tiny nudge, about 20dp) to 100 (most
     * of the screen). See `ScrollGestureMath.lengthPx`.
     */
    val scrollDistancePercent: Int = ScrollSettings.DEFAULT_DISTANCE_PERCENT,
    /** Scroll targets only: how fast the scroll glides, 1 (slowest) to 5 (fastest). */
    val scrollSpeed: Int = ScrollSettings.DEFAULT_SPEED,
    /** Mouse targets only: the stick that moves the pointer, or null if Move was left empty. */
    val mouseStick: MouseStick? = null,
    /** Mouse targets only: the input for left click (tap, or hold and move to drag). Empty = not used. */
    val mouseLeftClick: Set<Int> = emptySet(),
    /** Mouse targets only: the input for right click (a long press). Empty = not used. */
    val mouseRightClick: Set<Int> = emptySet(),
    /** Mouse targets only: the input for Back (Android's back action). Empty = not used. */
    val mouseBack: Set<Int> = emptySet(),
    /** Mouse targets only: pointer speed, 1 (slowest) to 10. See `service/PointerMath.kt`. */
    val mouseSpeed: Int = MouseSettings.DEFAULT_SPEED,
    /** Mouse targets only: the Dead zone setting in percent. A smaller stick push than this does not move the pointer. */
    val mouseDeadZone: Int = MouseSettings.DEFAULT_DEAD_ZONE,
    /**
     * Mouse targets only: which way to push the stick to move the pointer up, in quarter turns
     * clockwise from normal: 0 = up, 1 = right, 2 = down, 3 = left. Lets a controller be held
     * sideways, like a remote. See `PointerMath.turnStick`.
     */
    val mouseUpDirection: Int = 0,
    /** Mouse targets only: the input for Zoom in (one two-finger spread at the pointer). Empty = not used. */
    val mouseZoomIn: Set<Int> = emptySet(),
    /** Mouse targets only: the input for Zoom out (one two-finger pinch at the pointer). Empty = not used. */
    val mouseZoomOut: Set<Int> = emptySet(),
    /** Mouse targets only: how much one zoom moves the fingers, 1 (the smallest pinch) to 100. */
    val mouseZoomDistance: Int = ZoomSettings.DEFAULT_DISTANCE,
    /** Mouse targets only: how fast one zoom plays, 1 (slowest) to 5 (fastest). */
    val mouseZoomSpeed: Int = ZoomSettings.DEFAULT_SPEED,
    /** Turbo tap targets only: taps per second while the button is held, 1 to 11. */
    val turboTapsPerSecond: Int = TurboSettings.DEFAULT_TAPS_PER_SECOND,
    /** System buttons targets only: the input for Android's Home. Empty = not used. */
    val systemHome: Set<Int> = emptySet(),
    /** System buttons targets only: the input for Android's Recents (recent apps). Empty = not used. */
    val systemRecents: Set<Int> = emptySet(),
    /** System buttons targets only: the input for Android's Back. Empty = not used. */
    val systemBack: Set<Int> = emptySet(),
    /** Swipe targets only: the input for Swipe left (the finger moves left). Empty = not used. */
    val swipeLeft: Set<Int> = emptySet(),
    /** Swipe targets only: the input for Swipe right (the finger moves right). Empty = not used. */
    val swipeRight: Set<Int> = emptySet(),
    /** Swipe targets only: how long one swipe is, 1 (a tiny nudge) to 100 (most of the screen's width). */
    val swipeDistance: Int = SwipeSettings.DEFAULT_DISTANCE,
    /** Swipe targets only: how fast one swipe plays, 1 (slowest) to 5 (fastest). */
    val swipeSpeed: Int = SwipeSettings.DEFAULT_SPEED,
    /** Media volume targets only: the input for Volume up. Empty = not used. */
    val volumeUp: Set<Int> = emptySet(),
    /** Media volume targets only: the input for Volume down. Empty = not used. */
    val volumeDown: Set<Int> = emptySet(),
)

/**
 * Limits for the swipe target's Distance and Speed steppers. Distance steps the same way as the
 * scroll buttons' Distance (by 1 up to 10, then by 5). See `service/SwipeGestureMath.kt`.
 */
object SwipeSettings {
    const val DEFAULT_DISTANCE = 40
    const val MIN_DISTANCE = 1
    const val MAX_DISTANCE = 100

    const val DEFAULT_SPEED = 3
    const val MIN_SPEED = 1
    const val MAX_SPEED = 5

    fun nextDistance(current: Int, deltaSteps: Int): Int = ScrollSettings.nextDistance(current, deltaSteps)

    fun nextSpeed(current: Int, deltaSteps: Int): Int = (current + deltaSteps).coerceIn(MIN_SPEED, MAX_SPEED)
}

/** Limits for the turbo tap target's Speed stepper. The number shown is taps per second. */
object TurboSettings {
    const val DEFAULT_TAPS_PER_SECOND = 6
    const val MIN_TAPS_PER_SECOND = 1
    const val MAX_TAPS_PER_SECOND = 11

    fun nextSpeed(current: Int, deltaSteps: Int): Int =
        (current + deltaSteps).coerceIn(MIN_TAPS_PER_SECOND, MAX_TAPS_PER_SECOND)

    /** Time from the start of one tap to the start of the next, in ms. */
    fun periodMs(tapsPerSecond: Int): Long =
        1000L / tapsPerSecond.coerceIn(MIN_TAPS_PER_SECOND, MAX_TAPS_PER_SECOND)
}

/** Which stick moves the mouse pointer. A one-stick controller reports its stick as [LEFT]. */
@Serializable
enum class MouseStick { LEFT, RIGHT }

/** Limits for the mouse target's Speed and Dead zone steppers. */
object MouseSettings {
    const val DEFAULT_SPEED = 5
    const val MIN_SPEED = 1
    const val MAX_SPEED = 10

    fun nextSpeed(current: Int, deltaSteps: Int): Int = (current + deltaSteps).coerceIn(MIN_SPEED, MAX_SPEED)

    /** Dead zone in percent of a full stick push. 12 is the starting value for every new mouse. */
    const val DEFAULT_DEAD_ZONE = 12
    const val MIN_DEAD_ZONE = 5
    const val MAX_DEAD_ZONE = 30

    fun nextDeadZone(current: Int, deltaSteps: Int): Int =
        (current + deltaSteps).coerceIn(MIN_DEAD_ZONE, MAX_DEAD_ZONE)
}

/**
 * Limits for the mouse target's Zoom distance and Zoom speed steppers. Distance steps the same way
 * as the scroll buttons' Distance (by 1 up to 10, then by 5). See `service/PinchZoomMath.kt`.
 */
object ZoomSettings {
    const val DEFAULT_DISTANCE = 25
    const val MIN_DISTANCE = 1
    const val MAX_DISTANCE = 100

    const val DEFAULT_SPEED = 3
    const val MIN_SPEED = 1
    const val MAX_SPEED = 5

    fun nextDistance(current: Int, deltaSteps: Int): Int = ScrollSettings.nextDistance(current, deltaSteps)

    fun nextSpeed(current: Int, deltaSteps: Int): Int = (current + deltaSteps).coerceIn(MIN_SPEED, MAX_SPEED)
}

/**
 * What a mapped button does.
 *
 * 1. [TAP]: touches the screen at the target's spot (held for as long as the button is held).
 * 2. [SCROLL_UP] / [SCROLL_DOWN]: special buttons. A press does one slow, smooth swipe at the
 *    target's spot that moves the page by the target's distance. Holding the button keeps
 *    scrolling until it is released. "Scroll down" moves further down the page, like reading on.
 * 3. [MOUSE]: the stick mouse (see below).
 * 4. [TURBO_TAP]: special button. While the button is held, it taps the target's spot over and over
 *    at the target's speed (taps per second). Letting go stops it.
 * 5. [SYSTEM]: system buttons (Home, Recents, Back), see below.
 * 6. [SCREENSHOT]: special button. One press takes a screenshot (Android's own screenshot action).
 * 7. [SWIPE]: swipe left and swipe right, see below.
 * 8. [VOLUME]: media volume up and down, see below.
 */
@Serializable
enum class TargetAction {
    TAP,
    SCROLL_UP,
    SCROLL_DOWN,

    /**
     * The stick mouse: a stick moves a pointer Sliver draws, and its own inputs click, right click
     * (long press), go back, and zoom in or out (a two-finger pinch at the pointer). Its circle is only a placeholder; where it sits does not matter.
     * Its own [Target.keycodes] stay empty, so the normal button matching never fires it.
     */
    MOUSE,

    /** Turbo tap: taps its spot again and again for as long as its button is held. */
    TURBO_TAP,

    /**
     * System buttons: its own inputs run Android's Home, Recents, and Back. Like the mouse, its
     * circle is only a placeholder and its own [Target.keycodes] stay empty.
     */
    SYSTEM,

    /**
     * Screenshot: one press of its button takes a screenshot. Its circle is only a placeholder;
     * where it sits does not matter. Holding does nothing extra.
     */
    SCREENSHOT,

    /**
     * Swipe left and swipe right: its own inputs each do one sideways swipe through the circle's
     * spot. Either row can be left empty. Its own [Target.keycodes] stay empty, like the mouse's.
     */
    SWIPE,

    /**
     * Media volume: its own inputs turn the media volume up or down one step per press, and keep
     * stepping while held. Only the media volume changes, never the ringer or Do Not Disturb.
     * Either row can be left empty. Its circle is only a placeholder; its own [Target.keycodes]
     * stay empty, like the mouse's.
     */
    VOLUME,
    ;

    val isScroll: Boolean get() = this == SCROLL_UP || this == SCROLL_DOWN
}

/** Limits and steps for the scroll target's Distance and Speed steppers. */
object ScrollSettings {
    const val DEFAULT_DISTANCE_PERCENT = 25
    const val MIN_DISTANCE_PERCENT = 1
    const val MAX_DISTANCE_PERCENT = 100

    /** Distance steps by 1 from 1 to 10 (fine control for small moves), then by 5. */
    private const val FINE_STEPS_UP_TO = 10
    private const val COARSE_STEP = 5

    const val DEFAULT_SPEED = 3
    const val MIN_SPEED = 1
    const val MAX_SPEED = 5

    fun nextDistance(current: Int, deltaSteps: Int): Int {
        var value = current.coerceIn(MIN_DISTANCE_PERCENT, MAX_DISTANCE_PERCENT)
        repeat(kotlin.math.abs(deltaSteps)) {
            value = if (deltaSteps > 0) {
                if (value < FINE_STEPS_UP_TO) value + 1 else (value / COARSE_STEP + 1) * COARSE_STEP
            } else {
                if (value <= FINE_STEPS_UP_TO) value - 1 else ((value - 1) / COARSE_STEP) * COARSE_STEP
            }
            value = value.coerceIn(MIN_DISTANCE_PERCENT, MAX_DISTANCE_PERCENT)
        }
        return value
    }

    fun nextSpeed(current: Int, deltaSteps: Int): Int =
        (current + deltaSteps).coerceIn(MIN_SPEED, MAX_SPEED)
}

/**
 * A named, standalone map of [Target]s (spec.md "Profile / map profile"). Profiles are global -
 * a flat list shared across the whole app, not tied to any particular emulator - and renamable.
 *
 * [id] is a stable identity independent of [ProfilesState.profiles]' list order/the display
 * [name], so renaming a profile or reordering the list never invalidates
 * [ProfilesState.activeProfileId] or any other reference to it.
 */
@Serializable
data class Profile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val targets: List<Target> = emptyList(),
)

/**
 * Top-level persisted state for the Mapping feature (Phase 2), persisted via
 * [com.sliver.gamepanel.data.SettingsRepository]. Exactly one profile is active at a time
 * ([activeProfileId]), switchable via the drawer selector (task P2 — not built by this task).
 *
 * Switching profiles or toggling mapping on/off must never erase bindings (AC12): this is a plain
 * flat list plus an id reference, so every profile's targets remain intact in [profiles] regardless
 * of which one is active or whether mapping is toggled on/off (the toggle itself is a separate
 * `Settings` field added by task P2, not stored here).
 *
 * There is no sensible non-empty default profile content, so [DEFAULT_PROFILE_ID]/the single
 * seeded "Default" profile below exist purely so
 * [ProfilesState] is never in a nonsensical "no active profile" state on first run - see
 * [ProfilesStateSerializer.defaultValue] in `SliverSerializers.kt`.
 */
@Serializable
data class ProfilesState(
    val profiles: List<Profile> = listOf(DEFAULT_PROFILE),
    val activeProfileId: String = DEFAULT_PROFILE.id,
) {
    /**
     * Enforces the "there is always at least one profile" invariant. If [profiles] is empty, returns
     * a state holding a single fresh [DEFAULT_PROFILE] as the active profile; otherwise returns
     * `this` unchanged. Applied at the deserialization boundary
     * ([ProfilesStateSerializer.readFrom]) so no loaded/migrated state can ever present an empty
     * profile list to the UI. This is the guarantee that lets [ProfileDeletion] drop its old
     * "Default is permanently undeletable" special case: Default can now be deleted like any other
     * profile (as long as it isn't the last one), and if the list somehow reaches empty a new
     * Default is recreated here.
     */
    fun ensureNonEmpty(): ProfilesState =
        if (profiles.isEmpty()) {
            ProfilesState(profiles = listOf(DEFAULT_PROFILE), activeProfileId = DEFAULT_PROFILE_ID)
        } else {
            this
        }

    companion object {
        /**
         * Fixed (not random) id/name for the seeded first-run default profile, so
         * [ProfilesStateSerializer.defaultValue] is a stable, deterministic constant rather than a
         * fresh random UUID minted on every JVM/process start (which would make `defaultValue`
         * itself non-reproducible across reads, a subtle DataStore footgun since `defaultValue` is
         * meant to be a stable fallback, not a moving target).
         */
        const val DEFAULT_PROFILE_ID: String = "default"
        const val DEFAULT_PROFILE_NAME: String = "Default"

        val DEFAULT_PROFILE: Profile = Profile(
            id = DEFAULT_PROFILE_ID,
            name = DEFAULT_PROFILE_NAME,
            targets = emptyList(),
        )
    }
}
