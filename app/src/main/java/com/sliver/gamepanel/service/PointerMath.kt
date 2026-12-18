package com.sliver.gamepanel.service

import com.sliver.gamepanel.data.model.MouseSettings
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Pure math for the stick mouse: turns a stick position into pointer movement, the way games with
 * a stick-driven cursor do it (Stardew Valley is the model). Free of Android classes so it can be
 * unit-tested.
 *
 * 1. Round (radial) dead zone: the stick's distance from center is measured as a circle, so
 *    diagonals feel the same as straight pushes. Inside [INNER_DEAD_ZONE] nothing moves; past
 *    [OUTER_DEAD_ZONE] counts as a full push. What is between is stretched back to 0..1, so movement
 *    starts smoothly at the dead zone's edge instead of jumping.
 * 2. Relaxed curve: speed = max speed x push^[CURVE]. A light push is slow and precise; a full push
 *    is fast.
 * 3. Edge boost: a full push held for [BOOST_DELAY_S] speeds up to [BOOST_MAX]x over [BOOST_RAMP_S],
 *    so the pointer can cross the screen quickly without making small moves jumpy. It drops back as
 *    soon as the push eases.
 * 4. Movement is speed x the time since the last frame, so it feels the same at 60 or 120 Hz.
 *    Positions are kept as fractions of a pixel, so slow movement stays smooth.
 */
class PointerMath {

    /** How long the stick has been fully pushed, in seconds. */
    private var fullPushSeconds = 0f

    data class Step(val dxPx: Float, val dyPx: Float)

    /**
     * Movement for one frame.
     *
     * @param stickX stick left/right, -1..1 (Android axis values).
     * @param stickY stick up/down, -1..1 (-1 is up).
     * @param dtSeconds time since the last frame (capped at [MAX_DT_S] so a stall does not jump).
     * @param screenWidthPx used to scale speed, so it feels the same on any screen size.
     * @param speed the Speed setting, 1..10.
     * @param deadZone the Dead zone setting as a fraction of a full push (0.12 is 12%).
     */
    fun step(
        stickX: Float,
        stickY: Float,
        dtSeconds: Float,
        screenWidthPx: Float,
        speed: Int,
        deadZone: Float = INNER_DEAD_ZONE,
    ): Step {
        val dt = dtSeconds.coerceIn(0f, MAX_DT_S)
        val magnitude = sqrt(stickX * stickX + stickY * stickY)
        val push = pushAmount(magnitude, deadZone)
        if (push <= 0f) {
            fullPushSeconds = 0f
            return Step(0f, 0f)
        }

        fullPushSeconds = if (push >= FULL_PUSH) fullPushSeconds + dt else 0f
        val boost = boostFor(fullPushSeconds)

        val level = speed.coerceIn(MouseSettings.MIN_SPEED, MouseSettings.MAX_SPEED)
        val maxPxPerSecond = screenWidthPx * SCREEN_WIDTHS_PER_SECOND_PER_LEVEL * level
        val pxPerSecond = maxPxPerSecond * push.pow(CURVE) * boost
        // Direction comes from the raw stick; the dead zone and curve only change how fast.
        val dirX = stickX / magnitude
        val dirY = stickY / magnitude
        return Step(dirX * pxPerSecond * dt, dirY * pxPerSecond * dt)
    }

    fun reset() {
        fullPushSeconds = 0f
    }

    companion object {
        const val INNER_DEAD_ZONE = 0.12f
        const val OUTER_DEAD_ZONE = 0.93f
        const val CURVE = 2.2f
        const val FULL_PUSH = 0.99f
        const val BOOST_DELAY_S = 0.25f
        const val BOOST_RAMP_S = 0.5f
        const val BOOST_MAX = 2f
        const val MAX_DT_S = 0.05f

        /**
         * Frozen reading: on some tablets the stick's "let go" reading reaches the app late, so the
         * pointer keeps moving on the last reading it got. A reading that has not changed at all for
         * [FROZEN_MS] counts as let go, and the pointer moves again as soon as a new reading arrives.
         * A full push (above [FROZEN_MAX]) is never stopped this way, so the stick can be held all
         * the way over to cross the screen.
         *
         * Trade-off: holding the stick perfectly still at a partial push also stops the pointer.
         * (Before this, only readings within 30% of center were stopped, after a full second.)
         */
        const val FROZEN_MAX = 0.90f
        const val FROZEN_MS = 330L

        /** True when a stick reading below a full push has sat unchanged long enough to count as let go. */
        fun isFrozenReading(magnitude: Float, msSinceChange: Long): Boolean =
            magnitude <= FROZEN_MAX && msSinceChange >= FROZEN_MS

        /** Speed 5 crosses about one screen width per second at a full push. */
        const val SCREEN_WIDTHS_PER_SECOND_PER_LEVEL = 0.2f

        /**
         * Turns a stick position for the "Up direction" setting: [quarterTurns] 1 means pushing the
         * stick right moves the pointer up (and pushing it up moves the pointer left), and so on.
         * Screen coordinates: y grows downward.
         */
        fun turnStick(x: Float, y: Float, quarterTurns: Int): Pair<Float, Float> = when (Math.floorMod(quarterTurns, 4)) {
            1 -> y to -x
            2 -> -x to -y
            3 -> -y to x
            else -> x to y
        }

        /**
         * Stick distance from center (0..~1.4) to push amount 0..1, after the round dead zone.
         * [deadZone] is the mouse's Dead zone setting as a fraction; [INNER_DEAD_ZONE] (12%) is the
         * starting value.
         */
        fun pushAmount(magnitude: Float, deadZone: Float = INNER_DEAD_ZONE): Float {
            val inner = deadZone.coerceIn(0f, OUTER_DEAD_ZONE - 0.05f)
            if (magnitude <= inner) return 0f
            return ((magnitude - inner) / (OUTER_DEAD_ZONE - inner)).coerceIn(0f, 1f)
        }

        /** The Dead zone setting in percent as a fraction for [step] and [pushAmount]. */
        fun deadZoneFraction(percent: Int): Float = percent / 100f

        /** Speed multiplier after [fullPushSeconds] of a full push: 1 at first, up to [BOOST_MAX]. */
        fun boostFor(fullPushSeconds: Float): Float {
            if (fullPushSeconds <= BOOST_DELAY_S) return 1f
            val t = ((fullPushSeconds - BOOST_DELAY_S) / BOOST_RAMP_S).coerceIn(0f, 1f)
            return 1f + (BOOST_MAX - 1f) * t
        }
    }
}
