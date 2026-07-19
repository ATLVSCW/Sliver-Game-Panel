package com.peteybytes.sliver.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileNamingTest {

    private val existing = listOf(
        Profile(id = "1", name = "Default"),
        Profile(id = "2", name = "Racing"),
    )

    @Test
    fun `blank name is invalid`() {
        assertFalse(ProfileNaming.isValidNewName(existing, ""))
    }

    @Test
    fun `whitespace-only name is invalid`() {
        assertFalse(ProfileNaming.isValidNewName(existing, "   "))
    }

    @Test
    fun `name matching an existing profile case-insensitively is invalid`() {
        assertFalse(ProfileNaming.isValidNewName(existing, "default"))
        assertFalse(ProfileNaming.isValidNewName(existing, "RACING"))
    }

    @Test
    fun `novel name is valid`() {
        assertTrue(ProfileNaming.isValidNewName(existing, "Shooter"))
    }

    @Test
    fun `leading and trailing whitespace is trimmed before comparison`() {
        assertFalse(ProfileNaming.isValidNewName(existing, "  Default  "))
        assertTrue(ProfileNaming.isValidNewName(existing, "  Shooter  "))
    }

    @Test
    fun `normalize trims whitespace only`() {
        assertEquals("Shooter", ProfileNaming.normalize("  Shooter  "))
    }

    @Test
    fun `renaming a profile to its own current name is not rejected when excluded by the caller`() {
        val others = existing.filterNot { it.id == "2" }
        assertTrue(ProfileNaming.isValidNewName(others, "Racing"))
    }
}
