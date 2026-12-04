package com.sliver.gamepanel.telemetry

/**
 * Pure logic for the "Heat" reading: Android's own thermal status and thermal headroom, which
 * every app can read without root, Shizuku, or ADB.
 *
 * This is the fallback for tablets that block the chip temperature files (for example the
 * MediaTek Galaxy Tab S10), where the CPU and GPU temperatures cannot be read.
 *
 * ## What Android reports
 *
 * 1. Thermal status (`PowerManager.getCurrentThermalStatus`): one of seven fixed levels, 0 to 6.
 * 2. Thermal headroom (`PowerManager.getThermalHeadroom`): a smooth number where 1.0 is the point
 *    where heavy slowdown (Severe) starts. It can go above 1.0. 0.0 is a fixed distance below 1.0
 *    and is not a temperature. It mostly follows slow sensors such as the skin temperature. It
 *    returns NaN when not supported, or when asked much more often than once per second.
 * 3. Headroom thresholds (`PowerManager.getThermalHeadroomThresholds`, Android 15 and up): the
 *    headroom value where each status level starts on this device. NaN where unknown.
 *
 * Shown as a percent: headroom 0.42 shows as 42%.
 */
object HeatLevel {

    /** Plain labels for Android's seven thermal status levels, index = status value. */
    val LABELS = listOf(
        "Normal",             // 0 NONE: not slowing down
        "Light slowdown",     // 1 LIGHT: slowing a little, not noticeable
        "Some slowdown",      // 2 MODERATE: slowing more, barely noticeable
        "Heavy slowdown",     // 3 SEVERE: slowing a lot, noticeable
        "Max slowdown",       // 4 CRITICAL: doing everything it can to cut power
        "Shutting parts off", // 5 EMERGENCY: key parts shutting down
        "Shutting down",      // 6 SHUTDOWN: must turn off now
    )

    /**
     * Backup percent lines for when the tablet does not give its own: the percent where each
     * status level 1..6 starts. Only the Heavy slowdown line (100%) is fixed by Android.
     */
    val BACKUP_START_PERCENT = listOf(60f, 80f, 100f, 120f, 140f, 160f)

    /** Percent where Heavy slowdown starts. Fixed by Android. */
    const val SEVERE_PERCENT = 100f

    /** Headroom (0.42) to percent (42f). NaN, infinite, or negative gives null. */
    fun headroomToPercent(headroom: Float?): Float? {
        if (headroom == null || headroom.isNaN() || headroom.isInfinite() || headroom < 0f) return null
        return headroom * 100f
    }

    /**
     * The percent where each status level 1..6 starts, using the tablet's own thresholds where it
     * gave a usable value, and the backup lines everywhere else.
     *
     * @param deviceThresholds the raw `getThermalHeadroomThresholds` array (index = status, values
     *   in headroom units), or null when the tablet is older than Android 15 or the call failed.
     */
    fun startPercents(deviceThresholds: FloatArray?): List<Float> =
        (1..6).map { status ->
            val raw = deviceThresholds?.getOrNull(status)
            val fromDevice = headroomToPercent(raw)?.takeIf { it > 0f }
            fromDevice ?: BACKUP_START_PERCENT[status - 1]
        }

    /**
     * The label to show. Uses Android's own status when it is a valid level (0..6). If not, picks
     * the level from [percent] and the [startPercents] lines. Null when neither is available.
     */
    fun labelFor(status: Int?, percent: Float?, startPercents: List<Float>): String? {
        if (status != null && status in LABELS.indices) return LABELS[status]
        if (percent == null) return null
        val level = startPercents.count { percent >= it }
        return LABELS[level.coerceIn(0, LABELS.lastIndex)]
    }
}
