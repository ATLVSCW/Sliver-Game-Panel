package com.peteybytes.sliver.data.model

import com.peteybytes.sliver.data.model.ProfilesState.Companion.DEFAULT_PROFILE_ID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileDeletionTest {

    private val default = Profile(id = DEFAULT_PROFILE_ID, name = "Default")
    private val racing = Profile(id = "racing", name = "Racing")
    private val shooter = Profile(id = "shooter", name = "Shooter")

    private val state = ProfilesState(
        profiles = listOf(default, racing, shooter),
        activeProfileId = DEFAULT_PROFILE_ID,
    )

    @Test
    fun `Default profile is deletable when other profiles exist`() {
        assertTrue(ProfileDeletion.canDelete(state, DEFAULT_PROFILE_ID))
        val result = ProfileDeletion.delete(state, DEFAULT_PROFILE_ID)
        assertEquals(listOf(racing, shooter), result.profiles)
        // Active was Default; it gets reassigned to the first remaining profile.
        assertEquals(racing.id, result.activeProfileId)
    }

    @Test
    fun `the only profile is never deletable even if it is the Default`() {
        val single = ProfilesState(profiles = listOf(default), activeProfileId = DEFAULT_PROFILE_ID)
        assertFalse(ProfileDeletion.canDelete(single, DEFAULT_PROFILE_ID))
        assertEquals(single, ProfileDeletion.delete(single, DEFAULT_PROFILE_ID))
    }

    @Test
    fun `the only profile is never deletable even after it has been renamed`() {
        val renamed = ProfilesState(
            profiles = listOf(default.copy(name = "My setup")),
            activeProfileId = DEFAULT_PROFILE_ID,
        )
        assertFalse(ProfileDeletion.canDelete(renamed, DEFAULT_PROFILE_ID))
        assertEquals(renamed, ProfileDeletion.delete(renamed, DEFAULT_PROFILE_ID))
    }

    @Test
    fun `the only profile is never deletable`() {
        val single = ProfilesState(profiles = listOf(racing), activeProfileId = racing.id)
        assertFalse(ProfileDeletion.canDelete(single, racing.id))
        assertEquals(single, ProfileDeletion.delete(single, racing.id))
    }

    @Test
    fun `deleting the active profile reassigns active to the first remaining profile`() {
        val active = state.copy(activeProfileId = racing.id)
        assertTrue(ProfileDeletion.canDelete(active, racing.id))
        val result = ProfileDeletion.delete(active, racing.id)
        assertEquals(listOf(default, shooter), result.profiles)
        assertEquals(DEFAULT_PROFILE_ID, result.activeProfileId)
    }

    @Test
    fun `deleting a non-active profile leaves active untouched`() {
        assertTrue(ProfileDeletion.canDelete(state, shooter.id))
        val result = ProfileDeletion.delete(state, shooter.id)
        assertEquals(listOf(default, racing), result.profiles)
        assertEquals(DEFAULT_PROFILE_ID, result.activeProfileId)
    }

    @Test
    fun `deleting a non-existent id is a no-op leaving state unchanged`() {
        val result = ProfileDeletion.delete(state, "does-not-exist")
        assertEquals(state, result)
    }
}
