package com.sliver.gamepanel.telemetry

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import com.sliver.gamepanel.data.SettingsRepository
import com.sliver.gamepanel.data.model.ThermalZoneSelection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * One telemetry poll's worth of readings (task 11).
 *
 * ## FPS: deliberately absent from this data class
 *
 * FPS is a separate component, `FpsEstimator` (task 12 — `Choreographer` frame-callback based,
 * nothing to do with `/proc`/`/sys`/`BatteryManager`), and wiring *either* source into the
 * shelf/rail UI is task 13. Rather than adding a field here that this task always leaves
 * null/unset (which would misleadingly suggest `TelemetrySampler` is FPS-aware), FPS is left out
 * of [TelemetrySnapshot] entirely. Task 13 is expected to either extend this data class with an
 * `fpsEstimate: Float?` field once `FpsEstimator` exists, or combine the two `StateFlow`s
 * independently at the UI-wiring layer — either is a small, task-13-scoped change; not deciding
 * it now avoids this task guessing at task 12/13's actual shape.
 *
 * @property cpuTempCelsius CPU/SoC thermal-zone reading, or null if no zone could be resolved
 *   (manual override blank AND auto-pick found no match) or the resolved zone's `temp` file
 *   couldn't be read this poll.
 * @property gpuTempCelsius GPU thermal-zone reading, same nullability reasoning as [cpuTempCelsius].
 * @property batteryTempCelsius Battery temperature from `BatteryManager`'s `EXTRA_TEMPERATURE`.
 *   Not nullable: the sticky `ACTION_BATTERY_CHANGED` broadcast is present on every real Android
 *   device (there is always a battery subsystem, even on devices without a removable battery),
 *   so a missing reading is treated as `0f` rather than null — see [readBatteryTempCelsius]'s doc
 *   comment for why `0f` (not null) was chosen as the not-yet-available sentinel.
 * @property ramUsedBytes / [ramTotalBytes] / [ramPercent] RAM usage from `ActivityManager.MemoryInfo`.
 * @property heatPercent Android's thermal headroom as a percent (100 = heavy slowdown starts), or
 *   null when the tablet does not support it. See [HeatLevel].
 * @property heatLabel plain label for Android's thermal status (for example "Normal"), or null.
 * @property heatStartPercents the percent where each thermal status level 1..6 starts on this
 *   tablet (the tablet's own numbers where given, backup lines otherwise). See [HeatLevel.startPercents].
 * @property chipTempsBlocked true when neither the CPU nor the GPU temperature could be read this
 *   poll (for example on tablets that block the chip temperature files). The Heat row is shown
 *   only when this is true. False before the first poll, so it never flashes on tablets that work.
 */
data class TelemetrySnapshot(
    val cpuTempCelsius: Float?,
    val gpuTempCelsius: Float?,
    val batteryTempCelsius: Float,
    val ramUsedBytes: Long,
    val ramTotalBytes: Long,
    val ramPercent: Float,
    val heatPercent: Float? = null,
    val heatLabel: String? = null,
    val heatStartPercents: List<Float> = HeatLevel.BACKUP_START_PERCENT,
    val chipTempsBlocked: Boolean = false,
)

/**
 * Polls system telemetry sources on a fixed cadence and exposes the latest reading as a
 * [StateFlow]. Explicit [start]/[stop] (rather than an always-collecting flow) so a caller (this
 * task wires `OverlayService`, see that file's `onCreate`/`onDestroy`) can run it **only while the
 * sliver/shelf is visible**, per the plan.
 *
 * ## Polling cadence: 1.5 s
 *
 * The plan specifies "1-2 s"; 1.5 s was picked as the documented midpoint — frequent enough that
 * temp/CPU/RAM readings feel "live" in the shelf's Stats tab (task 13), infrequent enough to avoid
 * meaningfully taxing an emulator-hosting tablet with wakeups/file I/O every poll. Not made
 * user-configurable (no such setting exists in `Settings`, and the task brief doesn't ask for one).
 *
 * ## Battery temperature: sticky one-shot read per poll, not a persistent receiver
 *
 * `Context.registerReceiver(null, IntentFilter(ACTION_BATTERY_CHANGED))` returns the last sticky
 * broadcast synchronously without registering a live listener — chosen over a persistent
 * `BroadcastReceiver` kept registered for this sampler's lifetime because (a) it's simpler: no
 * receiver registration/unregistration to keep in sync with [start]/[stop], no risk of a leaked
 * receiver if `stop()` is ever skipped; (b) the read is already happening inside a polling loop
 * every 1.5 s, so there is no responsiveness win from a push-based receiver — the value would sit
 * unused between polls either way; (c) `ACTION_BATTERY_CHANGED` is one of the few sticky broadcasts
 * where this synchronous null-receiver pattern is explicitly documented/supported by the platform
 * for exactly this "read the current battery state without a persistent listener" use case.
 */
class TelemetrySampler(context: Context) {

    private val appContext = context.applicationContext
    private val activityManager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager

    /** This tablet's percent lines for each thermal status, read once at [start]. */
    private var heatStartPercents: List<Float> = HeatLevel.BACKUP_START_PERCENT

    private val _snapshots = MutableStateFlow(EMPTY_SNAPSHOT)
    val snapshots: StateFlow<TelemetrySnapshot> = _snapshots.asStateFlow()

    private var pollJob: Job? = null

    /** Resolved once at [start] time (thermal-zone enumeration + settings read); see [resolveZones]. */
    private var cpuZonePath: String? = null
    private var gpuZonePath: String? = null

    /**
     * Starts polling on [scope] if not already running. Resolves thermal-zone paths (manual
     * override or auto-pick, persisting a first-run auto-pick via [settingsRepository]) once at
     * start, then loops: sample all sources, emit, `delay(POLL_INTERVAL_MILLIS)`, repeat. Safe to
     * call repeatedly — a no-op if already started.
     */
    fun start(scope: CoroutineScope, settingsRepository: SettingsRepository) {
        if (pollJob != null) return
        pollJob = scope.launch {
            resolveZones(settingsRepository)
            heatStartPercents = HeatLevel.startPercents(readHeadroomThresholds())
            while (true) {
                _snapshots.value = sampleOnce()
                delay(POLL_INTERVAL_MILLIS)
            }
        }
    }

    /** Cancels the polling loop, if running. Idempotent. */
    fun stop() {
        pollJob?.cancel()
        pollJob = null
    }

    /**
     * Resolves [cpuZonePath]/[gpuZonePath] from `Settings.thermalZoneSelection` (manual override)
     * or auto-pick over a fresh [ThermalZones.enumerateThermalZones] read, and — per the plan's
     * "persist the picks" — writes any newly-auto-picked zone back to [SettingsRepository] so it's
     * stable across restarts (only fields that were previously unset are written; an existing
     * manual override or a prior run's persisted auto-pick is never overwritten, per
     * [ThermalZones.withAutoPickPersisted]'s contract).
     */
    private suspend fun resolveZones(settingsRepository: SettingsRepository) {
        val zones = ThermalZones.enumerateThermalZones()
        val currentSettings = runCatching { settingsRepository.currentSettings() }.getOrNull()
        val selection = currentSettings?.thermalZoneSelection ?: ThermalZoneSelection()

        cpuZonePath = ThermalZones.resolveCpuZonePath(selection, zones)
        gpuZonePath = ThermalZones.resolveGpuZonePath(selection, zones)

        if (currentSettings != null) {
            val updated = ThermalZones.withAutoPickPersisted(currentSettings, zones)
            if (updated != currentSettings) {
                runCatching { settingsRepository.updateSettings { ThermalZones.withAutoPickPersisted(it, zones) } }
                    .onFailure { Log.w(TAG, "Failed to persist auto-picked thermal zones", it) }
            }
        }
    }

    /** One full sample across all sources. Never throws — every source degrades gracefully. */
    private fun sampleOnce(): TelemetrySnapshot {
        val cpuTemp = cpuZonePath?.let { ThermalZones.readZoneTempCelsius(it) }
        val gpuTemp = gpuZonePath?.let { ThermalZones.readZoneTempCelsius(it) }
        val batteryTemp = readBatteryTempCelsius(appContext)
        val memInfo = ActivityManager.MemoryInfo().also { activityManager.getMemoryInfo(it) }
        val ramUsed = (memInfo.totalMem - memInfo.availMem).coerceAtLeast(0L)
        val ramPercent = ramPercentOf(ramUsed, memInfo.totalMem)
        // Polled every 1.5 s, slower than the once-per-second limit, so headroom does not return NaN
        // from being asked too often.
        val heatPercent = HeatLevel.headroomToPercent(
            runCatching { powerManager?.getThermalHeadroom(0) }.getOrNull(),
        )
        val heatStatus = runCatching { powerManager?.currentThermalStatus }.getOrNull()
        val heatLabel = HeatLevel.labelFor(heatStatus, heatPercent, heatStartPercents)

        return TelemetrySnapshot(
            cpuTempCelsius = cpuTemp,
            gpuTempCelsius = gpuTemp,
            batteryTempCelsius = batteryTemp,
            ramUsedBytes = ramUsed,
            ramTotalBytes = memInfo.totalMem,
            ramPercent = ramPercent,
            heatPercent = heatPercent,
            heatLabel = heatLabel,
            heatStartPercents = heatStartPercents,
            chipTempsBlocked = cpuTemp == null && gpuTemp == null,
        )
    }

    /** The tablet's own headroom value for each thermal status (Android 15 and up), or null. */
    private fun readHeadroomThresholds(): FloatArray? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return null
        val map = runCatching { powerManager?.thermalHeadroomThresholds }.getOrNull() ?: return null
        return FloatArray(7) { status -> map[status] ?: Float.NaN }
    }

    private companion object {
        const val TAG = "TelemetrySampler"
        const val POLL_INTERVAL_MILLIS = 1500L
        val EMPTY_SNAPSHOT = TelemetrySnapshot(
            cpuTempCelsius = null,
            gpuTempCelsius = null,
            batteryTempCelsius = 0f,
            ramUsedBytes = 0L,
            ramTotalBytes = 0L,
            ramPercent = 0f,
        )
    }
}

/**
 * Reads the current battery temperature via a one-shot sticky-broadcast read (see
 * [TelemetrySampler]'s class doc comment for why sticky-read-per-poll was chosen over a
 * persistent receiver). `EXTRA_TEMPERATURE` is documented as tenths of a degree Celsius (e.g.
 * `385` = 38.5°C), hence `/ 10f`.
 *
 * Returns `0f` (not null) if the sticky broadcast is unavailable (`registerReceiver` returned
 * null, which the platform docs note is possible very early in boot before the battery subsystem
 * has broadcast its first sticky intent) — `0f` was chosen over null so [TelemetrySnapshot] can
 * keep `batteryTempCelsius` as a plain non-nullable `Float` (every other consumer of this reading
 * needs a number for a `MetricBand`-style comparison; `0f` naturally reads as "cold/normal", the
 * safest default when the real value is genuinely unknown, matching this project's precedent of
 * degrading to a safe rather than alarming placeholder). This is a documented judgment call: an
 * alternative of making the field nullable was considered and rejected as unnecessary complexity
 * for a value that is realistically always available past early boot, unlike the thermal-zone
 * reads which have real, common-case failure modes on live devices.
 */
fun readBatteryTempCelsius(context: Context): Float {
    val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val tenthsOfDegree = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
    return tenthsOfDegree / 10f
}

/**
 * Pure percent-of helper for RAM (and reused nowhere else yet, but kept separate from
 * [TelemetrySampler.sampleOnce] for the same "isolate small easy-to-flub arithmetic" reasoning as
 * the rest of this file). Returns 0f if [totalBytes] is zero/negative (defensive — `MemoryInfo`
 * should never report a zero total on a real device, but this avoids a divide-by-zero if it ever
 * does, e.g. a mocked/test environment).
 */
fun ramPercentOf(usedBytes: Long, totalBytes: Long): Float {
    if (totalBytes <= 0L) return 0f
    return (usedBytes.toFloat() / totalBytes.toFloat() * 100f).coerceIn(0f, 100f)
}
