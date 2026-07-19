package com.peteybytes.sliver.data.model

/**
 * Pure validation/normalization logic for profile names (task P2's "+ New profile"/rename UI),
 * pulled out of Compose so it's plain-JVM-testable — matching this project's established pattern
 * of extracting pure logic from Compose/service code into small standalone objects (e.g.
 * `TempAlertMath`, `SliverDragMath`, `ShelfDragMath`).
 *
 * P1's `SettingsRepository` doc comment explicitly deferred "duplicate-checking" to whichever
 * task needs it; P2 is that task. The check chosen is deliberately minimal per that same
 * deferral's spirit: a case-insensitive exact-match-after-trim comparison against existing profile
 * names, nothing fancier (no fuzzy matching, no reserved-name list beyond what's already in
 * [profiles]). This is a UX nicety (avoid two profiles both literally named "Default"), not a
 * uniqueness invariant enforced anywhere else in the data model — [Profile.id], not [Profile.name],
 * is the actual stable identity ([ProfilesState]'s own doc comment), so nothing downstream breaks
 * if this check were ever bypassed.
 */
object ProfileNaming {
    /** Trims leading/trailing whitespace — the only normalization applied before persisting a name. */
    fun normalize(rawName: String): String = rawName.trim()

    /**
     * `true` if [normalize]d [rawName] is non-empty and does not case-insensitively match any
     * existing name in [profiles] (used for both "+ New profile" and rename validation — for
     * rename, the caller should exclude the profile being renamed from [profiles] first, e.g. via
     * `profiles.filterNot { it.id == activeProfileId }`, so renaming a profile to the name it
     * already has, or leaving it unchanged, isn't rejected as a false-positive duplicate).
     */
    fun isValidNewName(profiles: List<Profile>, rawName: String): Boolean {
        val trimmed = normalize(rawName)
        if (trimmed.isEmpty()) return false
        return profiles.none { it.name.equals(trimmed, ignoreCase = true) }
    }
}
