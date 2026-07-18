package com.peteybytes.sliver.ui.config

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Fake [WatchedAppsPersistence] recording calls instead of touching DataStore. Verifies that
 * [WatchedAppsController] - the plain-Kotlin state-holder backing `WatchedAppsScreen` - correctly
 * calls through to the persistence layer's toggle/add functions with the right package name,
 * exactly once per invocation. The actual DataStore round-trip behavior of these same
 * `SettingsRepository` functions is covered separately by `SettingsRepositoryTest` (task 3); this
 * test is scoped to confirming the UI-facing controller wiring itself, not re-proving DataStore
 * persistence.
 */
private class FakeWatchedAppsPersistence : WatchedAppsPersistence {
    val toggledPackages = mutableListOf<String>()
    val addedPackages = mutableListOf<String>()

    override suspend fun toggleWatchedApp(packageName: String) {
        toggledPackages += packageName
    }

    override suspend fun addWatchedApp(packageName: String) {
        addedPackages += packageName
    }
}

class WatchedAppsControllerTest {

    @Test
    fun `toggleApp calls through to persistence toggleWatchedApp`() = runTest {
        val fake = FakeWatchedAppsPersistence()
        val controller = WatchedAppsController(fake)

        controller.toggleApp("com.retroarch")

        assertEquals(listOf("com.retroarch"), fake.toggledPackages)
        assertEquals(emptyList<String>(), fake.addedPackages)
    }

    @Test
    fun `addApp calls through to persistence addWatchedApp`() = runTest {
        val fake = FakeWatchedAppsPersistence()
        val controller = WatchedAppsController(fake)

        controller.addApp("com.example.newemu")

        assertEquals(listOf("com.example.newemu"), fake.addedPackages)
        assertEquals(emptyList<String>(), fake.toggledPackages)
    }

    @Test
    fun `multiple toggles are all forwarded in order`() = runTest {
        val fake = FakeWatchedAppsPersistence()
        val controller = WatchedAppsController(fake)

        controller.toggleApp("com.retroarch")
        controller.toggleApp("org.dolphinemu.dolphinemu")
        controller.toggleApp("com.retroarch")

        assertEquals(
            listOf("com.retroarch", "org.dolphinemu.dolphinemu", "com.retroarch"),
            fake.toggledPackages,
        )
    }
}
