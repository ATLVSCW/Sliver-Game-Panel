package com.peteybytes.sliver.telemetry

import com.peteybytes.sliver.data.model.Settings
import com.peteybytes.sliver.data.model.ThermalZoneSelection
import java.io.File

/**
 * One enumerated `/sys/class/thermal/thermal_zoneN` entry: its numeric id (the `N` in
 * `thermal_zoneN`, not load-bearing beyond logging/debugging), the zone's own `type` string (a
 * short device/vendor-defined name like `"cpu-0-0-usr"`, `"mtktscpu"`, `"gpu"`, `"battery"` — the
 * only signal this file has to guess "is this the CPU/GPU zone" from, see [autoPickCpuZone]/
 * [autoPickGpuZone]), and the zone directory's absolute path (the value persisted into
 * [ThermalZoneSelection] and later re-opened to read `temp` on every poll).
 */
data class ThermalZoneInfo(
    val zoneId: Int,
    val type: String,
    val path: String,
)

/**
 * Thermal-zone enumeration, auto-pick, and manual-override resolution (task 11).
 *
 * ## Split: pure matching logic vs. file I/O
 *
 * [autoPickCpuZone]/[autoPickGpuZone] are deliberately pure functions over a plain
 * `List<ThermalZoneInfo>` — no [File] access inside them — so they're unit-testable on the plain
 * JVM without a real device or a fake filesystem. All the actual `/sys/class/thermal` reading
 * lives in [enumerateThermalZones], a thin function that only does I/O and produces the same
 * plain data class, kept deliberately dumb (no matching logic) so it doesn't need its own tests
 * beyond "did I read the right files" (unverifiable here anyway - see below).
 *
 * ## Known risk: milli-°C vs. °C is a heuristic, not a certainty
 *
 * The Linux thermal sysfs framework's `temp` file is *documented* to report milli-degrees Celsius
 * (e.g. `45000` = 45.0°C), and that is what most real Android devices do. However, it is a known,
 * widely-reported real-world quirk that **some OEM thermal drivers report raw whole-degree
 * Celsius instead** (e.g. `45` = 45.0°C, not 0.045°C) — a driver bug/deviation from the documented
 * contract that nonetheless shows up on real shipped devices. Without a real device to probe in
 * this sandbox, [ThermalZoneInfo]'s temp-parsing (in [TelemetrySampler], not here - reading `temp`
 * happens per-poll, not at enumeration time) uses the heuristic: **raw value > 1000 => assume
 * milli-°C, divide by 1000; raw value <= 1000 => assume already whole-°C, use as-is**. This
 * threshold is a judgment call (a zone reporting a plausible-but-large whole-degree value like
 * 1200°C is physically absurd and would be misread as 1.2°C under this heuristic, but a sensor
 * reporting literal garbage isn't something a scale heuristic can fix anyway). **This is the
 * single highest-uncertainty piece of this task and needs real-device confirmation** (the task's
 * own "verify: values track the CPU Info app within sensor tolerance" acceptance criterion is
 * exactly the check that would validate or refute this heuristic, and it could not be performed
 * here - no emulator/device is available in this sandbox).
 */
object ThermalZones {

    /** Substrings (matched case-insensitively) that suggest a zone is the CPU/SoC sensor. */
    private val CPU_TYPE_HINTS = listOf(
        "cpu", "soc", "tsens", "msm", "exynos", "mtktscpu", "apu", "krait", "kryo",
    )

    /** Substrings (matched case-insensitively) that suggest a zone is the GPU sensor. */
    private val GPU_TYPE_HINTS = listOf(
        "gpu", "mali", "adreno", "gpufreq", "gpuappliedpower",
    )

    /**
     * Reads the `type` file inside every `/sys/class/thermal/thermal_zoneN` directory present, pairing
     * each with its own path. Deliberately does **not** read `temp` here (that's per-poll, in
     * [TelemetrySampler]) - enumeration only needs `type` to run auto-pick once at startup.
     * Zones whose `type` file is missing/unreadable are silently skipped (a zone this file can't
     * even name can't be auto-picked or usefully offered in a manual picker either); any broader
     * I/O failure (the whole `/sys/class/thermal` directory being absent/unreadable, which is
     * plausible on an emulator or a locked-down OEM build) results in an empty list rather than a
     * crash, via [runCatching].
     */
    fun enumerateThermalZones(): List<ThermalZoneInfo> = runCatching {
        val baseDir = File(THERMAL_BASE_PATH)
        val zoneDirs = baseDir.listFiles { file -> file.isDirectory && file.name.startsWith("thermal_zone") }
            ?: return@runCatching emptyList()

        zoneDirs.mapNotNull { dir ->
            val zoneId = dir.name.removePrefix("thermal_zone").toIntOrNull() ?: return@mapNotNull null
            val typeFile = File(dir, "type")
            val type = runCatching { typeFile.readText().trim() }.getOrNull()
            if (type.isNullOrEmpty()) return@mapNotNull null
            ThermalZoneInfo(zoneId = zoneId, type = type, path = dir.absolutePath)
        }.sortedBy { it.zoneId }
    }.getOrElse { emptyList() }

    /**
     * Best-effort CPU/SoC zone auto-pick: the first zone (in ascending `zoneId` order, i.e. the
     * order `enumerateThermalZones` returns) whose `type` contains any of [CPU_TYPE_HINTS] as a
     * case-insensitive substring. Tie-break rule: **first match wins** — there is no reliable
     * signal to rank multiple CPU-ish zones against each other (e.g. a big.LITTLE device might
     * expose both `"cpu0"` and `"cpu-little-usr"`/`"cpu-big-usr"` zones), so the lowest zone id is
     * used as a stable, deterministic (if arbitrary) choice, matching how most devices number
     * their primary/aggregate CPU thermal zone first. Returns null if no zone's type matches any
     * hint at all — this is an expected, non-error outcome on an unrecognized device (per the
     * plan's "device-agnostic telemetry stays manual-picker-backed so it degrades gracefully");
     * callers should treat null as "fall through to the manual picker / show no CPU temp", not a
     * bug.
     */
    fun autoPickCpuZone(zones: List<ThermalZoneInfo>): ThermalZoneInfo? =
        zones.firstOrNull { zone -> CPU_TYPE_HINTS.any { hint -> zone.type.contains(hint, ignoreCase = true) } }

    /** Same matching/tie-break rules as [autoPickCpuZone], against [GPU_TYPE_HINTS] instead. */
    fun autoPickGpuZone(zones: List<ThermalZoneInfo>): ThermalZoneInfo? =
        zones.firstOrNull { zone -> GPU_TYPE_HINTS.any { hint -> zone.type.contains(hint, ignoreCase = true) } }

    /**
     * Resolves the CPU zone path to actually use: [ThermalZoneSelection.cpuZone] (a persisted
     * manual override or a previously-persisted auto-pick result, see [TelemetrySampler]'s
     * first-run persistence) takes precedence when non-null/non-blank; otherwise falls back to
     * [autoPickCpuZone] over [zones] and returns *that* zone's path. Returns null if neither a
     * manual selection nor an auto-pick match is available.
     */
    fun resolveCpuZonePath(selection: ThermalZoneSelection, zones: List<ThermalZoneInfo>): String? =
        selection.cpuZone?.takeIf { it.isNotBlank() } ?: autoPickCpuZone(zones)?.path

    /** GPU counterpart of [resolveCpuZonePath]. */
    fun resolveGpuZonePath(selection: ThermalZoneSelection, zones: List<ThermalZoneInfo>): String? =
        selection.gpuZone?.takeIf { it.isNotBlank() } ?: autoPickGpuZone(zones)?.path

    /**
     * Reads a thermal zone's `temp` file and applies the milli-°C-vs-°C heuristic documented on
     * this object's class doc comment. Returns null if [path] is unreadable/missing (zone
     * disappeared, permission denied, etc.) or the file's content isn't parseable as a number,
     * rather than throwing - a single bad read should degrade to "no reading this poll", not crash
     * the sampler.
     */
    fun readZoneTempCelsius(path: String): Float? {
        val raw = runCatching { File(path, "temp").readText().trim().toFloat() }.getOrNull() ?: return null
        return millidegreesOrDegreesToCelsius(raw)
    }

    /**
     * Pure heuristic (extracted so it's unit-testable without a real file): values whose
     * magnitude is > 1000 are assumed to be milli-°C (divide by 1000); values <= 1000 are assumed
     * to already be whole-degree °C. See this object's class doc comment for why this is a
     * judgment call, not a certainty. `abs()` is used so the (physically implausible but
     * defensively handled) negative case scales the same way as its positive counterpart.
     */
    fun millidegreesOrDegreesToCelsius(raw: Float): Float =
        if (kotlin.math.abs(raw) > 1000f) raw / 1000f else raw

    /**
     * First-run persistence helper: if [current] settings has no manual selection recorded yet
     * for a given zone (cpu/gpu independently — a device might only have a confident GPU match,
     * for instance) but auto-pick found one, this returns the [Settings] update to apply so the
     * pick is **stable across restarts** (per the plan: "persist the picks"). Already-set fields
     * are left untouched (a user's or a prior run's manual override is never silently overwritten
     * by a fresh auto-pick). Returns [current] unchanged if there's nothing new to persist.
     *
     * This only computes the *new* [Settings] value; the caller (`TelemetrySampler`) is
     * responsible for actually calling `SettingsRepository.updateSettings { ... }` with it - kept
     * separate so this stays a pure, testable function too.
     */
    fun withAutoPickPersisted(current: Settings, zones: List<ThermalZoneInfo>): Settings {
        val selection = current.thermalZoneSelection
        val newCpu = selection.cpuZone ?: autoPickCpuZone(zones)?.path
        val newGpu = selection.gpuZone ?: autoPickGpuZone(zones)?.path
        if (newCpu == selection.cpuZone && newGpu == selection.gpuZone) return current
        return current.copy(thermalZoneSelection = ThermalZoneSelection(cpuZone = newCpu, gpuZone = newGpu))
    }

    private const val THERMAL_BASE_PATH = "/sys/class/thermal"
}
