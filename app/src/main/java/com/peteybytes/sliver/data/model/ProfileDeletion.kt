package com.peteybytes.sliver.data.model

import com.peteybytes.sliver.data.model.ProfilesState.Companion.DEFAULT_PROFILE_ID

/**
 * Pure logic for deleting a profile (feedback-round-2's profile-delete UI), pulled out of Compose
 * so it's plain-JVM-testable — matching this project's established pattern of extracting pure logic
 * into small standalone objects (e.g. [ProfileNaming], `TempAlertMath`, `SliverDragMath`).
 *
 * The built-in "Default" profile ([DEFAULT_PROFILE_ID]) is PROTECTED and never deletable, and the
 * last remaining profile is never deletable either. Because [DEFAULT_PROFILE_ID] can never be
 * removed, at least one profile (Default) always survives as a valid [ProfilesState.activeProfileId]
 * reassignment target after any successful delete.
 */
object ProfileDeletion {
    /**
     * `true` if the profile with [profileId] may be deleted from [state]: it must not be the
     * protected [DEFAULT_PROFILE_ID], and it must not be the only profile. Note this returns `true`
     * for a non-existent, non-default id when other profiles exist — [delete] is a safe no-op in
     * that case regardless.
     */
    fun canDelete(state: ProfilesState, profileId: String): Boolean {
        if (profileId == DEFAULT_PROFILE_ID) return false
        if (state.profiles.size <= 1) return false
        return true
    }

    /**
     * Removes the profile with [profileId] from [state]. If it was the active profile,
     * [ProfilesState.activeProfileId] is reassigned to the first remaining profile. A no-op (returns
     * [state] unchanged) when `!canDelete`, which also covers deleting a non-existent id when it's
     * the sole profile; deleting a non-existent id that passes [canDelete] simply leaves the profile
     * list unchanged.
     */
    fun delete(state: ProfilesState, profileId: String): ProfilesState {
        if (!canDelete(state, profileId)) return state
        val remaining = state.profiles.filterNot { it.id == profileId }
        val newActiveId = if (state.activeProfileId == profileId) {
            remaining.first().id
        } else {
            state.activeProfileId
        }
        return state.copy(profiles = remaining, activeProfileId = newActiveId)
    }
}
