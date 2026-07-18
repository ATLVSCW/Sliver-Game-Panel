package com.peteybytes.sliver.ui.config

import com.peteybytes.sliver.data.SettingsRepository

/**
 * The slice of [SettingsRepository]'s API that the watched-apps screen needs. Extracted as an
 * interface (implemented by [SettingsRepository] itself) purely so [WatchedAppsController] is
 * unit-testable on the plain JVM against a fake, without pulling in Robolectric/instrumentation
 * just to construct a real `Context`-backed `SettingsRepository`.
 */
interface WatchedAppsPersistence {
    suspend fun toggleWatchedApp(packageName: String)
    suspend fun addWatchedApp(packageName: String)
}

/**
 * Thin, plain-Kotlin (non-Android-`ViewModel`) state-holder for the watched-apps config screen.
 *
 * Deliberately not an `androidx.lifecycle.ViewModel` — the project has no
 * `lifecycle-viewmodel-compose`/`lifecycle-viewmodel-ktx` dependency yet (checked
 * `gradle/libs.versions.toml`), and pulling one in for a single thin-slice screen would be more
 * than this task needs. This class is plain JVM code with a single [WatchedAppsPersistence]
 * dependency, so it is directly unit-testable (see `WatchedAppsControllerTest`) without
 * Robolectric/instrumentation, and is created via `remember { }` in the Compose screen.
 *
 * Both [toggleApp] and [addApp] call straight through to [SettingsRepository]'s existing
 * DataStore-backed suspend functions (`toggleWatchedApp`/`addWatchedApp`), which are the same
 * functions already unit-tested end-to-end (round-trip through a real file-backed DataStore) in
 * `SettingsRepositoryTest` (task 3). This controller adds no extra persistence logic of its own —
 * it is a pass-through — so its own unit tests focus on confirming the pass-through actually
 * happens against a fake repository, i.e. the UI-facing call sites are wired correctly.
 */
class WatchedAppsController(private val repository: WatchedAppsPersistence) {

    /** Toggles [packageName]'s watched membership; persists via [SettingsRepository.toggleWatchedApp]. */
    suspend fun toggleApp(packageName: String) {
        repository.toggleWatchedApp(packageName)
    }

    /** Adds [packageName] to the watched set; persists via [SettingsRepository.addWatchedApp]. */
    suspend fun addApp(packageName: String) {
        repository.addWatchedApp(packageName)
    }
}
