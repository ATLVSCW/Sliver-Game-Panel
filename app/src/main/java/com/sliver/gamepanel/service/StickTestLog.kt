package com.sliver.gamepanel.service

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * A short running record of what the stick mouse's controller sends and when, for finding out why
 * the pointer sometimes keeps moving after the stick is let go. The "Stick test" card at the bottom
 * of the drawer's Stats tab copies it to the clipboard and clears it.
 *
 * It only keeps the newest [MAX_LINES] lines, in memory. Nothing is saved or sent anywhere.
 *
 * To keep the record short, stick readings that are close to the last one written are counted, not
 * written. A reading is written when it is the first one, when it arrives after a quiet gap of
 * [GAP_MS] or more, when the stick goes in or out of the dead zone, or when it has moved by
 * [MIN_CHANGE] or more. Each written line also says how many readings were left out before it, the
 * longest gap between them, and the longest delivery delay.
 *
 * Words used in the lines:
 *  - `gap`: milliseconds since the reading before this one arrived.
 *  - `lag`: milliseconds between Android stamping the reading and this app receiving it. A big lag
 *    means the delay is inside the tablet (Android or this app). A long gap with a small lag means
 *    the reading itself came late (the controller or its connection).
 *
 * Free of Android classes so it can be unit-tested. Times are `SystemClock.uptimeMillis()` values.
 */
object StickTestLog {

    const val MAX_LINES = 800
    const val GAP_MS = 150L
    const val MIN_CHANGE = 0.10f

    private val lines = ArrayDeque<String>()

    private var hasLast = false
    private var lastLoggedX = 0f
    private var lastLoggedY = 0f
    private var lastWasPushed = false
    private var lastArrivedAt = 0L
    private var skipped = 0
    private var skippedMaxGap = 0L
    private var skippedMaxLag = 0L

    /**
     * One stick reading for the mouse's stick.
     *
     * @param now when the app received it.
     * @param eventTime when Android stamped it.
     * @param batched how many older readings arrived bundled in the same message.
     * @param deadZone the mouse's Dead zone setting as a fraction.
     */
    @Synchronized
    fun stick(now: Long, eventTime: Long, x: Float, y: Float, batched: Int, deadZone: Float) {
        val magnitude = sqrt(x * x + y * y)
        val pushed = magnitude > deadZone
        val gap = if (hasLast) now - lastArrivedAt else 0L
        val lag = now - eventTime
        val write = !hasLast || gap >= GAP_MS || pushed != lastWasPushed ||
            abs(x - lastLoggedX) >= MIN_CHANGE || abs(y - lastLoggedY) >= MIN_CHANGE
        lastArrivedAt = now
        if (!write) {
            skipped++
            if (gap > skippedMaxGap) skippedMaxGap = gap
            if (lag > skippedMaxLag) skippedMaxLag = lag
            return
        }
        val text = StringBuilder()
        text.append(if (pushed) "stick " else "stick center ")
        text.append((magnitude * 100).roundToInt()).append("% x=").append(two(x)).append(" y=").append(two(y))
        text.append(" gap=").append(gap).append(" lag=").append(lag)
        if (batched > 0) text.append(" batched=").append(batched)
        if (skipped > 0) {
            text.append(" (left out ").append(skipped).append(", longest gap ").append(skippedMaxGap)
                .append(", longest lag ").append(skippedMaxLag).append(")")
        }
        add(now, text.toString())
        hasLast = true
        lastLoggedX = x
        lastLoggedY = y
        lastWasPushed = pushed
        skipped = 0
        skippedMaxGap = 0L
        skippedMaxLag = 0L
    }

    /** Any other moment worth writing down (a click, the pointer starting or stopping, and so on). */
    @Synchronized
    fun note(now: Long, text: String) {
        add(now, text)
    }

    /** How many lines are waiting to be copied. */
    @Synchronized
    fun size(): Int = lines.size

    /** The whole record as text under [header], then cleared so the next copy starts fresh. */
    @Synchronized
    fun copyAndClear(now: Long, header: String): String {
        val out = StringBuilder()
        out.append(header.trimEnd()).append('\n')
        out.append("copied at ").append(stamp(now)).append(", ").append(lines.size).append(" lines\n")
        if (lines.isEmpty()) out.append("(nothing recorded: use the stick mouse first)\n")
        for (line in lines) out.append(line).append('\n')
        clear()
        return out.toString()
    }

    @Synchronized
    fun clear() {
        lines.clear()
        hasLast = false
        skipped = 0
        skippedMaxGap = 0L
        skippedMaxLag = 0L
    }

    private fun add(now: Long, text: String) {
        if (lines.size >= MAX_LINES) lines.removeFirst()
        lines.addLast(stamp(now) + " " + text)
    }

    /** Seconds with milliseconds, kept short: only the last 4 digits of the seconds. */
    private fun stamp(ms: Long): String =
        String.format(Locale.US, "%04d.%03d", (ms / 1000) % 10_000, ms % 1000)

    private fun two(v: Float): String = String.format(Locale.US, "%.2f", v)
}
