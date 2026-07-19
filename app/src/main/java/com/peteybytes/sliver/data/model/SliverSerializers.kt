package com.peteybytes.sliver.data.model

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

/**
 * DataStore [Serializer] for [Settings], wiring kotlinx.serialization JSON encoding into
 * DataStore's typed-file persistence. See package-level note in [WatchedAppsSerializer] for the
 * wire-format rationale (shared by both serializers).
 *
 * [defaultValue] is what DataStore returns when the backing file doesn't exist yet (first read) -
 * a fresh [Settings] with all-default fields is already valid, so no seeding is needed here.
 */
object SettingsSerializer : Serializer<Settings> {
    override val defaultValue: Settings = Settings()

    override suspend fun readFrom(input: InputStream): Settings {
        return try {
            Json.decodeFromString(Settings.serializer(), input.readBytes().decodeToString())
        } catch (e: SerializationException) {
            throw CorruptionException("Unable to parse Settings JSON", e)
        }
    }

    override suspend fun writeTo(t: Settings, output: OutputStream) {
        output.write(Json.encodeToString(Settings.serializer(), t).encodeToByteArray())
    }
}

/**
 * DataStore [Serializer] for [WatchedApps].
 *
 * Wire-format choice: kotlinx.serialization JSON (via the already-present
 * `kotlinx-serialization-json` dependency), not Google's protoc/`.proto`-schema "Proto DataStore"
 * codegen artifact, and not Preferences DataStore or Room. This satisfies the plan's binding
 * constraint ("Proto DataStore backed by kotlinx.serialization", "no SQLite/Room") using the
 * DataStore `Serializer<T>` extension point directly: `@Serializable` data classes encoded to
 * bytes and written atomically by DataStore's file-based `DataStoreFactory`. JSON was chosen over
 * ProtoBuf because it needs no extra dependency, is trivial to inspect/debug (plain text on disk),
 * and the data volume here (a handful of settings fields + a small package-name set) has no
 * performance profile where a binary format would matter.
 *
 * [defaultValue] is what DataStore returns on first read when the backing file doesn't exist yet
 * - this is the seeding mechanism for the default emulator package list (see
 * [WatchedApps.DEFAULT_PACKAGES]), per the task's instruction to seed via `defaultValue` rather
 * than a one-time migration hack.
 */
object WatchedAppsSerializer : Serializer<WatchedApps> {
    override val defaultValue: WatchedApps = WatchedApps()

    override suspend fun readFrom(input: InputStream): WatchedApps {
        return try {
            Json.decodeFromString(WatchedApps.serializer(), input.readBytes().decodeToString())
        } catch (e: SerializationException) {
            throw CorruptionException("Unable to parse WatchedApps JSON", e)
        }
    }

    override suspend fun writeTo(t: WatchedApps, output: OutputStream) {
        output.write(Json.encodeToString(WatchedApps.serializer(), t).encodeToByteArray())
    }
}

/**
 * DataStore [Serializer] for [ProfilesState] (Mapping / Phase 2, task P1). Same wire-format
 * rationale as [WatchedAppsSerializer] (kotlinx.serialization JSON, not Proto DataStore codegen /
 * Room / SQLite).
 *
 * [defaultValue] is what DataStore returns on first read when `profiles.json` doesn't exist yet -
 * a fresh [ProfilesState] with all-default fields already seeds the single empty "Default" profile
 * as active (see [ProfilesState.DEFAULT_PROFILE]), so, per this task's spec, there is never a
 * "no active profile" first-run state.
 */
object ProfilesStateSerializer : Serializer<ProfilesState> {
    override val defaultValue: ProfilesState = ProfilesState()

    override suspend fun readFrom(input: InputStream): ProfilesState {
        return try {
            Json.decodeFromString(ProfilesState.serializer(), input.readBytes().decodeToString())
        } catch (e: SerializationException) {
            throw CorruptionException("Unable to parse ProfilesState JSON", e)
        }
    }

    override suspend fun writeTo(t: ProfilesState, output: OutputStream) {
        output.write(Json.encodeToString(ProfilesState.serializer(), t).encodeToByteArray())
    }
}
