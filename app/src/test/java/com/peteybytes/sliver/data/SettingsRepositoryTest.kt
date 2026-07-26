package com.peteybytes.sliver.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import com.peteybytes.sliver.data.model.DockSide
import com.peteybytes.sliver.data.model.Settings
import com.peteybytes.sliver.data.model.SettingsSerializer
import com.peteybytes.sliver.data.model.ShelfSizingMode
import com.peteybytes.sliver.data.model.ShelfTab
import com.peteybytes.sliver.data.model.SliverStyle
import com.peteybytes.sliver.data.model.TemperatureUnit
import com.peteybytes.sliver.data.model.ThermalZoneSelection
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

/**
 * JVM unit tests exercising the DataStore [SettingsSerializer] wiring directly against a real
 * file-backed DataStore in a temp directory - no Robolectric/instrumented test needed since
 * DataStore's core (`DataStoreFactory.create` + JVM `Serializer`) is plain JVM code.
 * `SettingsRepository` itself is not exercised here because it requires an Android `Context` (via
 * the `Context.dataStore` delegate); these tests validate the same underlying read/write behavior
 * the repository wraps.
 */
class SettingsRepositoryTest {

    private fun newSettingsStore(dir: File): DataStore<Settings> =
        DataStoreFactory.create(
            serializer = SettingsSerializer,
            produceFile = { File(dir, "settings.json") },
        )

    @Test
    fun `settings round-trip through DataStore`() = runTest {
        val dir = createTempDirectory("sliver-settings-test").toFile()
        val store = newSettingsStore(dir)

        val modified = Settings(
            dockSide = DockSide.LEFT,
            sliverStyle = SliverStyle.INFO_STYLE,
            opacityWhenIdle = 0.3f,
            shelfSizingMode = ShelfSizingMode.CONTENT_HEIGHT,
            lastTab = ShelfTab.MAPPING,
            tempAlertEnabled = true,
            tempAlertThresholdCelsius = 55.5f,
            thermalZoneSelection = ThermalZoneSelection(
                cpuZone = "/sys/class/thermal/thermal_zone5",
                gpuZone = "/sys/class/thermal/thermal_zone9",
            ),
            temperatureUnit = TemperatureUnit.FAHRENHEIT,
        )

        store.updateData { modified }

        val readBack = store.data.first()
        assertEquals(modified, readBack)

        dir.deleteRecursively()
    }
}
