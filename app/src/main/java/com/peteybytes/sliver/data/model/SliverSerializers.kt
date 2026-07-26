package com.peteybytes.sliver.data.model

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

/**
 * DataStore [Serializer] for [Settings], wiring kotlinx.serialization JSON encoding into
 * DataStore's typed-file persistence. See package-level note in [ProfilesStateSerializer] for the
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
 * DataStore [Serializer] for [ProfilesState] (Mapping / Phase 2, task P1). Same wire-format
 * rationale as [SettingsSerializer] (kotlinx.serialization JSON, not Proto DataStore codegen /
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
                // Guarantee the "always at least one profile" invariant for any loaded/migrated
                // state, even one hand-edited or written before Default became deletable.
                .ensureNonEmpty()
        } catch (e: SerializationException) {
            throw CorruptionException("Unable to parse ProfilesState JSON", e)
        }
    }

    override suspend fun writeTo(t: ProfilesState, output: OutputStream) {
        output.write(Json.encodeToString(ProfilesState.serializer(), t).encodeToByteArray())
    }
}
