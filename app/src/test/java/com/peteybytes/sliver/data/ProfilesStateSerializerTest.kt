package com.peteybytes.sliver.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import com.peteybytes.sliver.data.model.Placement
import com.peteybytes.sliver.data.model.Profile
import com.peteybytes.sliver.data.model.ProfilesState
import com.peteybytes.sliver.data.model.ProfilesStateSerializer
import com.peteybytes.sliver.data.model.Target
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

/**
 * JVM unit tests exercising the DataStore [ProfilesStateSerializer] wiring directly against a
 * real file-backed DataStore in a temp directory, following the exact pattern established by
 * `SettingsRepositoryTest` (see its class doc comment for why this bypasses `SettingsRepository`
 * itself / a real Android `Context`).
 *
 * **Restart-survival proof, and why it isn't "open a second `DataStore` on the same file":**
 * `androidx.datastore.core.FileStorage` keeps a static, JVM-process-wide `activeFiles` set keyed by
 * canonical file path and throws `IllegalStateException` if a second `DataStoreFactory.create(...)`
 * against the *same path* is opened while the first is still alive in this process (verified
 * empirically - that's exactly what happens if you try it here). That guard exists to catch
 * accidental duplicate-singleton bugs *within one running app process*; it is not a proxy for a
 * real app restart, where the whole process (and that static set with it) is gone. So instead of
 * fighting that guard with a second live `DataStore` instance, each test here writes through one
 * `DataStore`, then independently re-decodes the file DataStore just wrote using
 * [ProfilesStateSerializer.readFrom] directly (the exact same decode path a freshly-started process
 * would use to open this file for the first time) via [readPersistedState]. This proves the bytes
 * on disk - not an in-memory cache - contain the exact expected state, which is the substance of
 * "survives restart".
 */
class ProfilesStateSerializerTest {

    private fun newProfilesStore(dir: File): DataStore<ProfilesState> =
        DataStoreFactory.create(
            serializer = ProfilesStateSerializer,
            produceFile = { File(dir, "profiles.json") },
        )

    /** Re-decodes `profiles.json` straight off disk, bypassing any live DataStore/in-memory cache. */
    private suspend fun readPersistedState(dir: File): ProfilesState =
        File(dir, "profiles.json").inputStream().use { ProfilesStateSerializer.readFrom(it) }

    @Test
    fun `default seed is a single active empty Default profile on first read`() = runTest {
        val dir = createTempDirectory("sliver-profiles-default-test").toFile()
        val store = newProfilesStore(dir)

        val firstRead = store.data.first()

        assertEquals(1, firstRead.profiles.size)
        val onlyProfile = firstRead.profiles.single()
        assertEquals(ProfilesState.DEFAULT_PROFILE_NAME, onlyProfile.name)
        assertEquals(ProfilesState.DEFAULT_PROFILE_ID, onlyProfile.id)
        assertTrue(onlyProfile.targets.isEmpty())
        assertEquals(onlyProfile.id, firstRead.activeProfileId)

        dir.deleteRecursively()
    }

    @Test
    fun `profiles, targets, and active id round-trip and survive restart`() = runTest {
        val dir = createTempDirectory("sliver-profiles-roundtrip-test").toFile()
        val store = newProfilesStore(dir)

        val targetA = Target(
            id = "target-a",
            portrait = Placement(centerX = 0.25f, centerY = 0.5f, radius = 0.05f),
            landscape = null,
            keycodes = setOf(96, 97), // KEYCODE_BUTTON_A, KEYCODE_BUTTON_B - combo binding
            label = "Jump",
        )
        val targetB = Target(
            id = "target-b",
            portrait = null,
            landscape = Placement(centerX = 0.8f, centerY = 0.2f, radius = 0.04f),
            keycodes = setOf(99), // KEYCODE_BUTTON_X
            label = null,
        )
        val profileOne = Profile(id = "profile-1", name = "RetroArch", targets = listOf(targetA, targetB))
        val profileTwo = Profile(id = "profile-2", name = "Dolphin", targets = emptyList())
        val written = ProfilesState(
            profiles = listOf(profileOne, profileTwo),
            activeProfileId = "profile-2",
        )

        store.updateData { written }

        // "Survives restart": re-decode the file DataStore just wrote from scratch (see class doc).
        val readBack = readPersistedState(dir)

        assertEquals(written, readBack)
        assertEquals("profile-2", readBack.activeProfileId)
        assertEquals(2, readBack.profiles.size)

        val readBackProfileOne = readBack.profiles.first { it.id == "profile-1" }
        assertEquals(2, readBackProfileOne.targets.size)
        val readBackTargetA = readBackProfileOne.targets.first { it.id == "target-a" }
        assertEquals(setOf(96, 97), readBackTargetA.keycodes)
        assertEquals("Jump", readBackTargetA.label)
        assertEquals(0.25f, readBackTargetA.portrait?.centerX)
        assertNull(readBackTargetA.landscape)

        val readBackTargetB = readBackProfileOne.targets.first { it.id == "target-b" }
        assertNull(readBackTargetB.portrait)
        assertEquals(0.8f, readBackTargetB.landscape?.centerX)

        dir.deleteRecursively()
    }

    @Test
    fun `add, rename, and set-active-profile persist across restart`() = runTest {
        val dir = createTempDirectory("sliver-profiles-mutate-test").toFile()
        val store = newProfilesStore(dir)

        val newProfile = Profile(id = "profile-new", name = "PPSSPP")

        store.updateData { current -> current.copy(profiles = current.profiles + newProfile) }
        store.updateData { current ->
            current.copy(
                profiles = current.profiles.map {
                    if (it.id == "profile-new") it.copy(name = "PPSSPP Renamed") else it
                },
            )
        }
        store.updateData { current -> current.copy(activeProfileId = "profile-new") }

        val readBack = readPersistedState(dir)

        assertEquals(2, readBack.profiles.size) // seeded Default + new profile
        assertEquals("PPSSPP Renamed", readBack.profiles.first { it.id == "profile-new" }.name)
        assertEquals("profile-new", readBack.activeProfileId)

        dir.deleteRecursively()
    }

    @Test
    fun `an empty persisted profile list is re-seeded with a Default on read`() = runTest {
        val dir = createTempDirectory("sliver-profiles-empty-test").toFile()
        // Simulate a hand-edited / migrated file whose profile list somehow became empty — the
        // "always at least one profile" invariant must be restored on read (ensureNonEmpty).
        File(dir, "profiles.json").writeText("""{"profiles":[],"activeProfileId":"stale-id"}""")

        val readBack = readPersistedState(dir)

        val onlyProfile = readBack.profiles.single()
        assertEquals(ProfilesState.DEFAULT_PROFILE_ID, onlyProfile.id)
        assertEquals(ProfilesState.DEFAULT_PROFILE_NAME, onlyProfile.name)
        assertEquals(ProfilesState.DEFAULT_PROFILE_ID, readBack.activeProfileId)

        dir.deleteRecursively()
    }

    @Test
    fun `target add, update, and remove persist across restart`() = runTest {
        val dir = createTempDirectory("sliver-profiles-target-mutate-test").toFile()
        val store = newProfilesStore(dir)

        val target = Target(
            id = "target-x",
            portrait = Placement(centerX = 0.5f, centerY = 0.5f, radius = 0.06f),
            keycodes = setOf(96),
            label = "Fire",
        )

        // Add to the seeded default profile.
        store.updateData { current ->
            current.copy(
                profiles = current.profiles.map { profile ->
                    if (profile.id == ProfilesState.DEFAULT_PROFILE_ID) {
                        profile.copy(targets = profile.targets + target)
                    } else {
                        profile
                    }
                },
            )
        }

        val afterAdd = readPersistedState(dir)
        assertEquals(1, afterAdd.profiles.single().targets.size)
        assertEquals("Fire", afterAdd.profiles.single().targets.single().label)

        val updatedTarget = target.copy(label = "Alt-Fire", keycodes = setOf(96, 97))
        store.updateData { current ->
            current.copy(
                profiles = current.profiles.map { profile ->
                    profile.copy(
                        targets = profile.targets.map {
                            if (it.id == "target-x") updatedTarget else it
                        },
                    )
                },
            )
        }

        val afterUpdate = readPersistedState(dir)
        val updatedReadBack = afterUpdate.profiles.single().targets.single()
        assertEquals("Alt-Fire", updatedReadBack.label)
        assertEquals(setOf(96, 97), updatedReadBack.keycodes)

        store.updateData { current ->
            current.copy(
                profiles = current.profiles.map { profile ->
                    profile.copy(targets = profile.targets.filterNot { it.id == "target-x" })
                },
            )
        }

        val afterRemove = readPersistedState(dir)
        assertTrue(afterRemove.profiles.single().targets.isEmpty())

        dir.deleteRecursively()
    }
}
