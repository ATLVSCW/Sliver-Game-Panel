package com.peteybytes.sliver.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.dataStore
import com.peteybytes.sliver.data.model.Settings
import com.peteybytes.sliver.data.model.SettingsSerializer
import com.peteybytes.sliver.data.model.WatchedApps
import com.peteybytes.sliver.data.model.WatchedAppsSerializer
import com.peteybytes.sliver.ui.config.WatchedAppsPersistence
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/**
 * Two separate DataStore-backed files (`settings.json`, `watched_apps.json`) rather than one
 * combined store. They have different write cadences and different owners (Settings changes from
 * the config screen's various toggles; WatchedApps changes from the app checklist/picker in task
 * 4), so keeping them independent avoids one write path clobbering unrelated state and keeps each
 * file small and easy to reason about. Both use the DataStore `Serializer<T>` extension point with
 * hand-written kotlinx.serialization JSON encoding (see `data/model/SliverSerializers.kt` for the
 * wire-format rationale) - this is the "Proto DataStore backed by kotlinx.serialization" approach
 * from the plan, not Room/SQLite and not Google's protoc-based Proto DataStore codegen.
 */
private val Context.settingsDataStore: DataStore<Settings> by dataStore(
    fileName = "settings.json",
    serializer = SettingsSerializer,
)

private val Context.watchedAppsDataStore: DataStore<WatchedApps> by dataStore(
    fileName = "watched_apps.json",
    serializer = WatchedAppsSerializer,
)

/**
 * Repository facade over the Settings and WatchedApps DataStores. Exposes read [Flow]s plus
 * suspend update functions; all writes go through DataStore's atomic `updateData`.
 */
class SettingsRepository(private val context: Context) : WatchedAppsPersistence {

    val settings: Flow<Settings> = context.settingsDataStore.data

    val watchedApps: Flow<WatchedApps> = context.watchedAppsDataStore.data

    suspend fun currentSettings(): Settings = settings.first()

    suspend fun currentWatchedApps(): WatchedApps = watchedApps.first()

    suspend fun updateSettings(transform: (Settings) -> Settings) {
        context.settingsDataStore.updateData(transform)
    }

    suspend fun updateWatchedApps(transform: (WatchedApps) -> WatchedApps) {
        context.watchedAppsDataStore.updateData(transform)
    }

    override suspend fun addWatchedApp(packageName: String) {
        updateWatchedApps { current ->
            current.copy(packages = current.packages + packageName)
        }
    }

    suspend fun removeWatchedApp(packageName: String) {
        updateWatchedApps { current ->
            current.copy(packages = current.packages - packageName)
        }
    }

    override suspend fun toggleWatchedApp(packageName: String) {
        updateWatchedApps { current ->
            if (packageName in current.packages) {
                current.copy(packages = current.packages - packageName)
            } else {
                current.copy(packages = current.packages + packageName)
            }
        }
    }
}
