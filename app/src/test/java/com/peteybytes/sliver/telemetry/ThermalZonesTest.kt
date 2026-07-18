package com.peteybytes.sliver.telemetry

import com.peteybytes.sliver.data.model.Settings
import com.peteybytes.sliver.data.model.ThermalZoneSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Plain-JVM tests for [ThermalZones]'s pure matching/resolution logic (task 11) — deliberately
 * exercised against plain [ThermalZoneInfo] lists, not real `/sys/class/thermal` files (see
 * [ThermalZones]'s class doc comment on why enumeration and matching are split for exactly this
 * reason).
 */
class ThermalZonesTest {

    private fun zone(id: Int, type: String) = ThermalZoneInfo(zoneId = id, type = type, path = "/sys/class/thermal/thermal_zone$id")

    // ---- autoPickCpuZone ----

    @Test
    fun `autoPickCpuZone matches an mtk-style cpu zone name`() {
        val zones = listOf(
            zone(0, "battery"),
            zone(1, "mtktscpu"),
            zone(2, "gpuappliedpower"),
        )
        val picked = ThermalZones.autoPickCpuZone(zones)
        assertEquals(zones[1], picked)
    }

    @Test
    fun `autoPickCpuZone matches a qualcomm tsens-style zone name`() {
        val zones = listOf(
            zone(0, "tsens_tz_sensor0"),
            zone(1, "battery"),
        )
        assertEquals(zones[0], ThermalZones.autoPickCpuZone(zones))
    }

    @Test
    fun `autoPickCpuZone matches a plain cpu-numbered zone name`() {
        val zones = listOf(
            zone(0, "cpu0-thermal"),
            zone(1, "cpu1-thermal"),
        )
        // First match wins (lowest zoneId, per the documented tie-break rule).
        assertEquals(zones[0], ThermalZones.autoPickCpuZone(zones))
    }

    @Test
    fun `autoPickCpuZone is case-insensitive`() {
        val zones = listOf(zone(0, "CPU-BIG-USR"))
        assertEquals(zones[0], ThermalZones.autoPickCpuZone(zones))
    }

    @Test
    fun `autoPickCpuZone returns null when no zone matches`() {
        val zones = listOf(
            zone(0, "battery"),
            zone(1, "skin"),
            zone(2, "charger"),
        )
        assertNull(ThermalZones.autoPickCpuZone(zones))
    }

    @Test
    fun `autoPickCpuZone returns null for an empty zone list`() {
        assertNull(ThermalZones.autoPickCpuZone(emptyList()))
    }

    // ---- autoPickGpuZone ----

    @Test
    fun `autoPickGpuZone matches a mali-style zone name`() {
        val zones = listOf(
            zone(0, "cpu0-thermal"),
            zone(1, "gpu-mali"),
        )
        assertEquals(zones[1], ThermalZones.autoPickGpuZone(zones))
    }

    @Test
    fun `autoPickGpuZone matches the real-world gpuappliedpower zone name`() {
        val zones = listOf(
            zone(0, "battery"),
            zone(1, "gpuappliedpower"),
        )
        assertEquals(zones[1], ThermalZones.autoPickGpuZone(zones))
    }

    @Test
    fun `autoPickGpuZone matches an adreno-style zone name`() {
        val zones = listOf(zone(0, "gpu-adreno-usr"))
        assertEquals(zones[0], ThermalZones.autoPickGpuZone(zones))
    }

    @Test
    fun `autoPickGpuZone returns null when no zone matches`() {
        val zones = listOf(zone(0, "battery"), zone(1, "cpu0-thermal"))
        assertNull(ThermalZones.autoPickGpuZone(zones))
    }

    @Test
    fun `cpu and gpu auto-pick do not collide on an ambiguous real-world zone list`() {
        val zones = listOf(
            zone(0, "battery"),
            zone(1, "mtktscpu"),
            zone(2, "gpuappliedpower"),
            zone(3, "skin"),
        )
        assertEquals(zones[1], ThermalZones.autoPickCpuZone(zones))
        assertEquals(zones[2], ThermalZones.autoPickGpuZone(zones))
    }

    // ---- millidegreesOrDegreesToCelsius heuristic ----

    @Test
    fun `millidegree heuristic divides large raw values by 1000`() {
        assertEquals(45.0f, ThermalZones.millidegreesOrDegreesToCelsius(45000f), 0.001f)
    }

    @Test
    fun `millidegree heuristic leaves small raw values unchanged`() {
        assertEquals(45.0f, ThermalZones.millidegreesOrDegreesToCelsius(45f), 0.001f)
    }

    @Test
    fun `millidegree heuristic boundary at exactly 1000 is treated as already-degrees`() {
        // raw > 1000 => milli; raw <= 1000 => already degrees. 1000f is a boundary case: treated
        // as already-degrees (1000f itself is not `> 1000f`), i.e. reported as 1000C, not 1.0C -
        // a physically absurd temperature either way, but documents the exact boundary behavior.
        assertEquals(1000f, ThermalZones.millidegreesOrDegreesToCelsius(1000f), 0.001f)
    }

    @Test
    fun `millidegree heuristic just above boundary is treated as milli-degrees`() {
        assertEquals(1.001f, ThermalZones.millidegreesOrDegreesToCelsius(1001f), 0.001f)
    }

    // ---- resolveCpuZonePath / resolveGpuZonePath: manual override precedence ----

    @Test
    fun `manual cpu override takes precedence over auto-pick`() {
        val zones = listOf(zone(0, "mtktscpu"), zone(1, "some-other-cpu-zone"))
        val selection = ThermalZoneSelection(cpuZone = "/sys/class/thermal/thermal_zone1", gpuZone = null)
        assertEquals("/sys/class/thermal/thermal_zone1", ThermalZones.resolveCpuZonePath(selection, zones))
    }

    @Test
    fun `manual gpu override takes precedence over auto-pick`() {
        val zones = listOf(zone(0, "gpuappliedpower"), zone(1, "gpu-secondary"))
        val selection = ThermalZoneSelection(cpuZone = null, gpuZone = "/sys/class/thermal/thermal_zone1")
        assertEquals("/sys/class/thermal/thermal_zone1", ThermalZones.resolveGpuZonePath(selection, zones))
    }

    @Test
    fun `blank manual override falls through to auto-pick, not treated as a real override`() {
        val zones = listOf(zone(0, "mtktscpu"))
        val selection = ThermalZoneSelection(cpuZone = "", gpuZone = null)
        assertEquals(zones[0].path, ThermalZones.resolveCpuZonePath(selection, zones))
    }

    @Test
    fun `no manual override falls back to auto-pick`() {
        val zones = listOf(zone(0, "mtktscpu"), zone(1, "gpuappliedpower"))
        val selection = ThermalZoneSelection()
        assertEquals(zones[0].path, ThermalZones.resolveCpuZonePath(selection, zones))
        assertEquals(zones[1].path, ThermalZones.resolveGpuZonePath(selection, zones))
    }

    @Test
    fun `no manual override and no auto-pick match resolves to null`() {
        val zones = listOf(zone(0, "battery"))
        val selection = ThermalZoneSelection()
        assertNull(ThermalZones.resolveCpuZonePath(selection, zones))
        assertNull(ThermalZones.resolveGpuZonePath(selection, zones))
    }

    // ---- withAutoPickPersisted: first-run persistence ----

    @Test
    fun `withAutoPickPersisted fills in unset zones from auto-pick`() {
        val zones = listOf(zone(0, "mtktscpu"), zone(1, "gpuappliedpower"))
        val settings = Settings() // fresh defaults: ThermalZoneSelection(null, null)
        val updated = ThermalZones.withAutoPickPersisted(settings, zones)
        assertEquals(zones[0].path, updated.thermalZoneSelection.cpuZone)
        assertEquals(zones[1].path, updated.thermalZoneSelection.gpuZone)
    }

    @Test
    fun `withAutoPickPersisted does not overwrite an existing manual selection`() {
        val zones = listOf(zone(0, "mtktscpu"), zone(1, "gpuappliedpower"))
        val settings = Settings(
            thermalZoneSelection = ThermalZoneSelection(cpuZone = "/sys/class/thermal/thermal_zone9", gpuZone = null),
        )
        val updated = ThermalZones.withAutoPickPersisted(settings, zones)
        assertEquals("/sys/class/thermal/thermal_zone9", updated.thermalZoneSelection.cpuZone)
        assertEquals(zones[1].path, updated.thermalZoneSelection.gpuZone)
    }

    @Test
    fun `withAutoPickPersisted returns the same settings instance when nothing new to persist`() {
        val settings = Settings(
            thermalZoneSelection = ThermalZoneSelection(cpuZone = "/a", gpuZone = "/b"),
        )
        val updated = ThermalZones.withAutoPickPersisted(settings, emptyList())
        assertEquals(settings, updated)
    }

    @Test
    fun `withAutoPickPersisted leaves fields null when auto-pick also finds nothing`() {
        val settings = Settings()
        val updated = ThermalZones.withAutoPickPersisted(settings, listOf(zone(0, "battery")))
        assertNull(updated.thermalZoneSelection.cpuZone)
        assertNull(updated.thermalZoneSelection.gpuZone)
    }
}
