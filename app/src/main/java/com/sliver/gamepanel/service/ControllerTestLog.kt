package com.sliver.gamepanel.service

import java.util.Locale

/**
 * A short running record of what a controller sends (button presses and stick or D-pad movement)
 * and what Sliver made of it, for finding out why a controller mode maps wrongly. The "Controller
 * test" card at the bottom of the drawer's Stats tab copies it to the clipboard and clears it.
 *
 * It only keeps the newest [MAX_LINES] lines, in memory. Nothing is saved or sent anywhere.
 *
 * Test builds only: the card is shown and the record is kept only when [enabled] is true, which
 * the app sets from its build name ([isTestBuild]). Official releases do not have it.
 *
 * Free of Android classes so it can be unit-tested. Times are `SystemClock.uptimeMillis()` values.
 */
object ControllerTestLog {

    const val MAX_LINES = 400

    private val lines = ArrayDeque<String>()

    /** True in test builds ("Build N"). While false, nothing is recorded. */
    @Volatile
    var enabled: Boolean = false

    /** True if [versionName] is a test build's name ("build-12"), not an official release's. */
    fun isTestBuild(versionName: String?): Boolean = versionName?.startsWith("build-") == true

    /** What each button of the active profile is set to, written by the accessibility service. */
    @Volatile
    var bindings: String = "(no profile read yet)"

    /** One line: a press, a movement, or what Sliver turned it into. */
    @Synchronized
    fun note(now: Long, text: String) {
        if (!enabled) return
        if (lines.size >= MAX_LINES) lines.removeFirst()
        lines.addLast(stamp(now) + " " + text)
    }

    /** How many lines are waiting to be copied. */
    @Synchronized
    fun size(): Int = lines.size

    /** The whole record as text under [header], then cleared so the next copy starts fresh. */
    @Synchronized
    fun copyAndClear(now: Long, header: String): String {
        val out = StringBuilder()
        out.append(header.trimEnd()).append('\n')
        out.append("buttons set in the active profile:\n").append(bindings.trimEnd()).append('\n')
        out.append("copied at ").append(stamp(now)).append(", ").append(lines.size).append(" lines\n")
        if (lines.isEmpty()) out.append("(nothing recorded: press the controller's buttons first)\n")
        for (line in lines) out.append(line).append('\n')
        lines.clear()
        return out.toString()
    }

    @Synchronized
    fun clear() {
        lines.clear()
    }

    /** Seconds with milliseconds, kept short: only the last 4 digits of the seconds. */
    private fun stamp(ms: Long): String =
        String.format(Locale.US, "%04d.%03d", (ms / 1000) % 10_000, ms % 1000)
}
