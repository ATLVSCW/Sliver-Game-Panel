package com.peteybytes.sliver.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.dataStore
import com.peteybytes.sliver.data.model.Profile
import com.peteybytes.sliver.data.model.ProfilesState
import com.peteybytes.sliver.data.model.ProfilesStateSerializer
import com.peteybytes.sliver.data.model.Settings
import com.peteybytes.sliver.data.model.SettingsSerializer
import com.peteybytes.sliver.data.model.Target
import com.peteybytes.sliver.data.model.WatchedApps
import com.peteybytes.sliver.data.model.WatchedAppsSerializer
import com.peteybytes.sliver.ui.config.WatchedAppsPersistence
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/**
 * Three separate DataStore-backed files (`settings.json`, `watched_apps.json`, `profiles.json`)
 * rather than one combined store. They have different write cadences and different owners
 * (Settings changes from the config screen's various toggles; WatchedApps changes from the app
 * checklist/picker in task 4; ProfilesState changes from the Mapping tab/placement editor in tasks
 * P2/P3), so keeping them independent avoids one write path clobbering unrelated state and keeps
 * each file small and easy to reason about. All three use the DataStore `Serializer<T>` extension
 * point with hand-written kotlinx.serialization JSON encoding (see `data/model/SliverSerializers.kt`
 * for the wire-format rationale) - this is the "Proto DataStore backed by kotlinx.serialization"
 * approach from the plan, not Room/SQLite and not Google's protoc-based Proto DataStore codegen.
 */
private val Context.settingsDataStore: DataStore<Settings> by dataStore(
    fileName = "settings.json",
    serializer = SettingsSerializer,
)

private val Context.watchedAppsDataStore: DataStore<WatchedApps> by dataStore(
    fileName = "watched_apps.json",
    serializer = WatchedAppsSerializer,
)

private val Context.profilesStateDataStore: DataStore<ProfilesState> by dataStore(
    fileName = "profiles.json",
    serializer = ProfilesStateSerializer,
)

/**
 * Repository facade over the Settings, WatchedApps, and ProfilesState DataStores. Exposes read
 * [Flow]s plus suspend update functions; all writes go through DataStore's atomic `updateData`.
 */
class SettingsRepository(private val context: Context) : WatchedAppsPersistence {

    val settings: Flow<Settings> = context.settingsDataStore.data

    val watchedApps: Flow<WatchedApps> = context.watchedAppsDataStore.data

    val profilesState: Flow<ProfilesState> = context.profilesStateDataStore.data

    suspend fun currentSettings(): Settings = settings.first()

    suspend fun currentWatchedApps(): WatchedApps = watchedApps.first()

    suspend fun currentProfilesState(): ProfilesState = profilesState.first()

    suspend fun updateSettings(transform: (Settings) -> Settings) {
        context.settingsDataStore.updateData(transform)
    }

    suspend fun updateWatchedApps(transform: (WatchedApps) -> WatchedApps) {
        context.watchedAppsDataStore.updateData(transform)
    }

    suspend fun updateProfilesState(transform: (ProfilesState) -> ProfilesState) {
        context.profilesStateDataStore.updateData(transform)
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

    // --- ProfilesState mutation helpers -------------------------------------------------------
    // Deliberately narrow: only what this task's own round-trip verify step needs
    // (profiles/targets/active-id round-trip + restart survival). P2/P3 will add more
    // UI-driven mutation methods (reorder, duplicate, per-orientation placement editing, etc.)
    // as their own tasks need them.

    /** Appends a new profile with the given [name] (no targets yet) and returns its generated id. */
    suspend fun addProfile(name: String): String {
        val profile = Profile(name = name)
        updateProfilesState { current ->
            current.copy(profiles = current.profiles + profile)
        }
        return profile.id
    }

    /** Renames the profile with [profileId], if present; a no-op otherwise. */
    suspend fun renameProfile(profileId: String, newName: String) {
        updateProfilesState { current ->
            current.copy(
                profiles = current.profiles.map { profile ->
                    if (profile.id == profileId) profile.copy(name = newName) else profile
                },
            )
        }
    }

    /**
     * Sets [profileId] as the active profile. Does not validate that [profileId] refers to an
     * existing profile - P2's profile selector UI only ever passes ids it already knows are valid
     * (drawn from [profilesState] itself), so that guard is deferred to the UI layer rather than
     * duplicated here.
     */
    suspend fun setActiveProfile(profileId: String) {
        updateProfilesState { current -> current.copy(activeProfileId = profileId) }
    }

    /** Appends [target] to the profile with [profileId]; a no-op if no such profile exists. */
    suspend fun addTarget(profileId: String, target: Target) {
        updateProfilesState { current ->
            current.copy(profiles = current.mapProfileTargets(profileId) { targets -> targets + target })
        }
    }

    /**
     * Replaces the target within [profileId] matching [updated]'s [Target.id]; a no-op if either
     * the profile or the target id is not found.
     */
    suspend fun updateTarget(profileId: String, updated: Target) {
        updateProfilesState { current ->
            current.copy(
                profiles = current.mapProfileTargets(profileId) { targets ->
                    targets.map { if (it.id == updated.id) updated else it }
                },
            )
        }
    }

    /** Removes the target identified by [targetId] from the profile with [profileId]. */
    suspend fun removeTarget(profileId: String, targetId: String) {
        updateProfilesState { current ->
            current.copy(
                profiles = current.mapProfileTargets(profileId) { targets ->
                    targets.filterNot { it.id == targetId }
                },
            )
        }
    }

    /** Applies [transform] to the target list of the profile with [profileId], leaving others untouched. */
    private fun ProfilesState.mapProfileTargets(
        profileId: String,
        transform: (List<Target>) -> List<Target>,
    ): List<Profile> = profiles.map { profile ->
        if (profile.id == profileId) profile.copy(targets = transform(profile.targets)) else profile
    }
}
