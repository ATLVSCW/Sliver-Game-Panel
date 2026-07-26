package com.peteybytes.sliver.data.model

/**
 * Pure logic for deleting a profile (feedback-round-2's profile-delete UI), pulled out of Compose
 * so it's plain-JVM-testable — matching this project's established pattern of extracting pure logic
 * into small standalone objects (e.g. [ProfileNaming], `TempAlertMath`, `SliverDragMath`).
 *
 * The only deletion rule is that the LAST remaining profile is never deletable — there must always
 * be at least one profile. The built-in "Default" profile is NOT special-cased: once other profiles
 * exist it is as deletable as any other (an earlier design made Default permanently undeletable,
 * which was confusing after a user renamed it and then couldn't delete it). The "at least one
 * profile always exists" invariant that used to rest on Default being un-removable is now enforced
 * at the load boundary by [ProfilesState.ensureNonEmpty], which re-seeds a fresh Default if the list
 * is ever empty. Because deletion always leaves ≥1 profile, a valid [ProfilesState.activeProfileId]
 * reassignment target always survives any successful delete.
 */
object ProfileDeletion {
    /**
     * `true` if the profile with [profileId] may be deleted from [state]: it must not be the only
     * profile. Note this returns `true` for a non-existent id when other profiles exist — [delete]
     * is a safe no-op in that case regardless.
     */
    fun canDelete(state: ProfilesState, profileId: String): Boolean {
        return state.profiles.size > 1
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
