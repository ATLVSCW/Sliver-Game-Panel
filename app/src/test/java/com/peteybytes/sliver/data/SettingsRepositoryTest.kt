package com.peteybytes.sliver.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import com.peteybytes.sliver.data.model.DockSide
import com.peteybytes.sliver.data.model.Settings
import com.peteybytes.sliver.data.model.SettingsSerializer
import com.peteybytes.sliver.data.model.ShelfSizingMode
import com.peteybytes.sliver.data.model.ShelfTab
import com.peteybytes.sliver.data.model.SliverStyle
import com.peteybytes.sliver.data.model.ThermalZoneSelection
import com.peteybytes.sliver.data.model.WatchedApps
import com.peteybytes.sliver.data.model.WatchedAppsSerializer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

/**
 * JVM unit tests exercising the DataStore [SettingsSerializer]/[WatchedAppsSerializer] wiring
 * directly against a real file-backed DataStore in a temp directory - no Robolectric/instrumented
 * test needed since DataStore's core (`DataStoreFactory.create` + JVM `Serializer`) is plain JVM
 * code. `SettingsRepository` itself is not exercised here because it requires an Android
 * `Context` (via the `Context.dataStore` delegate); these tests validate the same underlying
 * read/write/default-seeding behavior the repository wraps.
 */
class SettingsRepositoryTest {

    private fun newSettingsStore(dir: File): DataStore<Settings> =
        DataStoreFactory.create(
            serializer = SettingsSerializer,
            produceFile = { File(dir, "settings.json") },
        )

    private fun newWatchedAppsStore(dir: File): DataStore<WatchedApps> =
        DataStoreFactory.create(
            serializer = WatchedAppsSerializer,
            produceFile = { File(dir, "watched_apps.json") },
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
        )

        store.updateData { modified }

        val readBack = store.data.first()
        assertEquals(modified, readBack)

        dir.deleteRecursively()
    }

    @Test
    fun `watched apps default seed present on first read`() = runTest {
        val dir = createTempDirectory("sliver-watched-apps-test").toFile()
        val store = newWatchedAppsStore(dir)

        // Fresh DataStore, backing file does not exist yet - defaultValue should be returned,
        // which must already contain the seeded emulator package list.
        val firstRead = store.data.first()

        assertEquals(WatchedApps.DEFAULT_PACKAGES, firstRead.packages)
        assertTrue("com.retroarch" in firstRead.packages)
        assertTrue("org.dolphinemu.dolphinemu" in firstRead.packages)
        assertTrue("org.ppsspp.ppsspp" in firstRead.packages)

        dir.deleteRecursively()
    }

    @Test
    fun `watched apps add and remove persist`() = runTest {
        val dir = createTempDirectory("sliver-watched-apps-mutate-test").toFile()
        val store = newWatchedAppsStore(dir)

        store.updateData { current -> current.copy(packages = current.packages + "com.example.newemu") }
        assertTrue("com.example.newemu" in store.data.first().packages)

        store.updateData { current -> current.copy(packages = current.packages - "com.retroarch") }
        assertTrue("com.retroarch" !in store.data.first().packages)

        dir.deleteRecursively()
    }
}
