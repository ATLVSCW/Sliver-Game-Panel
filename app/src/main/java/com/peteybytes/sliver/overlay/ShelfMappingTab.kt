package com.peteybytes.sliver.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.peteybytes.sliver.data.model.Profile
import com.peteybytes.sliver.data.model.ProfileNaming
import com.peteybytes.sliver.data.model.ProfilesState
import com.peteybytes.sliver.data.model.Target
import com.peteybytes.sliver.service.TapDispatchResolver
import com.peteybytes.sliver.ui.theme.Amber
import com.peteybytes.sliver.ui.theme.Ink
import com.peteybytes.sliver.ui.theme.InkFaint
import com.peteybytes.sliver.ui.theme.MonoCaption
import com.peteybytes.sliver.ui.theme.MonoLabel
import com.peteybytes.sliver.ui.theme.SansBody
import com.peteybytes.sliver.ui.theme.SansSmall
import com.peteybytes.sliver.ui.theme.Seam
import com.peteybytes.sliver.ui.theme.Spectral

/**
 * The Mapping tab's real body (task P2), replacing task 10's `ShelfMappingPlaceholder` (which was
 * deliberately just a "gated behind the P0 spike" text label — that spike, task P0, has since run
 * and P1 built the persistence layer this tab reads/writes). Per spec.md's Mapping functional
 * section, this tab has exactly two primary controls — the **Key adapter** button and the
 * **mapping on/off toggle** — plus the **in-drawer profile selector** (switch / "+ New profile" /
 * rename) and the **active-profile targets list**, all called out by name in CONTEXT.md's Mapping
 * vocabulary.
 *
 * ## What this task does NOT build (scope boundary for P3)
 *
 * [onKeyAdapterClick] is a **stub hook point only**. Tapping "Key adapter" does not open any
 * placement editor — there isn't one yet. Task P3 ("Placement editor flow") is what turns this
 * button into "drawer closes -> movable floating mapping toolbar -> add-button prompts a physical
 * button -> translucent labeled circle -> finger-place/pinch+stepper". P3's subagent should replace
 * whatever the [onKeyAdapterClick] caller currently does (see `OverlayService.onKeyAdapterClicked`,
 * a toast + log stub) with that real flow; this composable itself needs no change for P3 to land —
 * it already calls the callback unconditionally on tap.
 *
 * Similarly, the mapping on/off toggle here ([mappingEnabled]/[onMappingEnabledChange]) only
 * persists a boolean (`Settings.mappingEnabled`, added by this task). It does not gate any real
 * key-consuming behavior: neither the capture layer (P4, `SliverAccessibilityService`) nor tap
 * dispatch (P5) exist yet, so there is no actual behavior for the toggle to gate. The
 * active-profile targets list is read-only display (label or "(unlabeled)") — no edit/delete UI,
 * since editing a target's placement is P3's placement editor's job, not this tab's.
 *
 * ## manualMode (task 16 addendum, AC7 — preserved from `ShelfMappingPlaceholder`)
 *
 * When [manualMode] is true (this session was force-shown via the QS tile or notification action
 * rather than a normal accessibility-triggered watched-app entry), an explainer card is shown at
 * the top of this tab with the same substance as the original placeholder's AC7 copy: mapping's
 * eventual capture/dispatch design depends on `SliverAccessibilityService.dispatchGesture`, so a
 * manually-forced session — which may exist precisely *because* accessibility is denied — has no
 * guarantee that path will ever be available here. The rest of the tab (toggle, Key adapter,
 * profile selector, targets list) still renders normally beneath it: none of those controls
 * actually depend on accessibility being granted *yet* (they're pure Settings/ProfilesState reads
 * and writes), so there's no functional reason to hide them — only the explainer's own honesty
 * that mapping can't *actually* work in this mode once P4/P5 exist.
 *
 * @param profilesState live `ProfilesState` (task P1), collected by the caller
 *   ([com.peteybytes.sliver.service.OverlayService]) the same way `tempAlertEnabled`/
 *   `tempAlertThresholdCelsius` are — see [ShelfPanel]'s matching parameter doc comments. The
 *   active profile ([ProfilesState.activeProfileId]) and its [Profile.targets] drive the profile
 *   selector and targets list below.
 * @param mappingEnabled current `Settings.mappingEnabled`.
 * @param onMappingEnabledChange invoked once per toggle tap; the caller persists via
 *   `SettingsRepository.updateSettings`.
 * @param onKeyAdapterClick invoked on "Key adapter" tap — see this doc comment's scope-boundary
 *   section above.
 * @param onSwitchProfile invoked with the tapped profile's [Profile.id] when the user picks a
 *   different profile from the switch dialog; the caller persists via
 *   `SettingsRepository.setActiveProfile`. Per AC11, the caller's live [profilesState] collection
 *   means the newly active profile's targets become visible here immediately, with no separate
 *   "confirm switch" step.
 * @param onCreateProfile invoked with an already-[ProfileNaming]-validated, trimmed name when the
 *   user confirms "+ New profile"; the caller persists via `SettingsRepository.addProfile`.
 * @param onRenameActiveProfile invoked with an already-validated, trimmed new name when the user
 *   confirms renaming the active profile; the caller persists via
 *   `SettingsRepository.renameProfile` against whichever profile is active at write time.
 * @param manualMode task 16 (AC7) — see this doc comment's "manualMode" section above.
 * @param isLandscape task P6 (AC13): the device's current orientation, read once by the caller
 *   ([com.peteybytes.sliver.service.OverlayService]) at shelf-open time — see [ShelfPanel]'s
 *   matching parameter doc comment for the full "why read-once, not live" reasoning. Drives
 *   [TargetsListCard]'s per-target "suspended" marking below.
 */
@Composable
fun ShelfMappingTab(
    profilesState: ProfilesState,
    modifier: Modifier = Modifier,
    mappingEnabled: Boolean = false,
    onMappingEnabledChange: (Boolean) -> Unit = {},
    onKeyAdapterClick: () -> Unit = {},
    onSwitchProfile: (String) -> Unit = {},
    onCreateProfile: (String) -> Unit = {},
    onRenameActiveProfile: (String) -> Unit = {},
    manualMode: Boolean = false,
    isLandscape: Boolean = false,
) {
    val activeProfile = profilesState.profiles.firstOrNull { it.id == profilesState.activeProfileId }
        ?: profilesState.profiles.firstOrNull()

    var showSwitchDialog by remember { mutableStateOf(false) }
    var showNewProfileDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 13.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        if (manualMode) {
            ShelfCard {
                Text(
                    text = "Manual-show mode: Accessibility is off, so mapping is unavailable " +
                        "here. Enable Accessibility in Sliver's setup screen to unlock mapping " +
                        "once it ships.",
                    style = SansSmall,
                    color = InkFaint,
                )
            }
        }

        MappingToggleRow(enabled = mappingEnabled, onEnabledChange = onMappingEnabledChange)

        KeyAdapterButton(onClick = onKeyAdapterClick)

        ProfileSelectorCard(
            activeProfileName = activeProfile?.name ?: "—",
            onSwitchClick = { showSwitchDialog = true },
            onRenameClick = { showRenameDialog = true },
            onNewProfileClick = { showNewProfileDialog = true },
        )

        TargetsListCard(targets = activeProfile?.targets.orEmpty(), isLandscape = isLandscape)
    }

    if (showSwitchDialog) {
        SwitchProfileDialog(
            profiles = profilesState.profiles,
            activeProfileId = profilesState.activeProfileId,
            onDismiss = { showSwitchDialog = false },
            onPick = { profileId ->
                onSwitchProfile(profileId)
                showSwitchDialog = false
            },
        )
    }

    if (showNewProfileDialog) {
        NamePromptDialog(
            title = "New profile",
            initialName = "",
            confirmLabel = "Create",
            existingProfiles = profilesState.profiles,
            onDismiss = { showNewProfileDialog = false },
            onConfirm = { name ->
                onCreateProfile(ProfileNaming.normalize(name))
                showNewProfileDialog = false
            },
        )
    }

    if (showRenameDialog && activeProfile != null) {
        NamePromptDialog(
            title = "Rename profile",
            initialName = activeProfile.name,
            confirmLabel = "Rename",
            // Exclude the profile being renamed from the duplicate check (see ProfileNaming's
            // doc comment) so renaming it to the name it already has isn't rejected.
            existingProfiles = profilesState.profiles.filterNot { it.id == activeProfile.id },
            onDismiss = { showRenameDialog = false },
            onConfirm = { name ->
                onRenameActiveProfile(ProfileNaming.normalize(name))
                showRenameDialog = false
            },
        )
    }
}

/** Mapping on/off toggle row — one of the tab's exactly-two primary controls per spec.md. */
@Composable
private fun MappingToggleRow(enabled: Boolean, onEnabledChange: (Boolean) -> Unit) {
    ShelfCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "Mapping", style = MonoLabel, color = Ink)
                Text(
                    text = "Enable the active profile's mappings",
                    style = SansSmall,
                    color = InkFaint,
                )
            }
            ShelfSwitch(checked = enabled, onCheckedChange = onEnabledChange)
        }
    }
}

/**
 * "Key adapter" button — the other of the tab's exactly-two primary controls per spec.md. Per this
 * file's top doc comment, this is a **stub hook point for task P3**: tapping it only invokes
 * [onClick] (wired by `OverlayService` to a log line + toast reading "coming in P3"), no navigation
 * or placement-editor UI happens here.
 */
@Composable
private fun KeyAdapterButton(onClick: () -> Unit) {
    ShelfCard(modifier = Modifier.shelfTappable { onClick() }) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(text = "Key adapter", style = SansBody, color = Ink)
                Text(text = "Place mapped targets on screen", style = SansSmall, color = InkFaint)
            }
            Text(text = "›", style = SansBody, color = Spectral)
        }
    }
}

/**
 * In-drawer profile selector: active profile name (tap to open [SwitchProfileDialog]) plus
 * "Rename" and "+ New profile" text actions. Per this task's brief, a small drawer panel calls for
 * a simple list/menu rather than a full picker screen — modeled on `WatchedAppsScreen`'s
 * `InstalledAppPickerDialog` (an [AlertDialog] with a scrollable list), not a separate navigation
 * destination.
 */
@Composable
private fun ProfileSelectorCard(
    activeProfileName: String,
    onSwitchClick: () -> Unit,
    onRenameClick: () -> Unit,
    onNewProfileClick: () -> Unit,
) {
    ShelfCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = "Profile", style = MonoLabel, color = InkFaint)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .shelfTappable { onSwitchClick() },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = activeProfileName, style = SansBody, color = Ink)
                Text(text = "▾", style = SansBody, color = InkFaint)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                TextActionLabel(text = "Rename", onClick = onRenameClick)
                TextActionLabel(text = "+ New profile", onClick = onNewProfileClick)
            }
        }
    }
}

@Composable
private fun TextActionLabel(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        style = SansSmall,
        color = Spectral,
        modifier = Modifier.shelfTappable { onClick() },
    )
}

/**
 * Read-only list of the active profile's [Target]s (task P2 scope — no edit/delete UI; see this
 * file's top doc comment). Each target shows its [Target.label], or the literal placeholder
 * "(unlabeled)" per this task's brief.
 *
 * ## Suspended-target hint (task P6, AC13)
 *
 * A target with no placement for the device's *current* orientation ([isLandscape]) is never
 * mis-tapped — [com.peteybytes.sliver.service.SliverAccessibilityService] already skips the
 * dispatch entirely (task P5's `TapDispatchResolver.placementForOrientation` null-check). This
 * card surfaces that same null-check as a visible "remap for this orientation" hint so the user
 * understands *why* a mapped button they pressed did nothing: the label is dimmed to [InkFaint]
 * (this project's existing muted/inactive treatment, e.g. [ShelfMappingTab]'s manualMode
 * explainer) and a small [Amber] caption line names the missing orientation — [Amber] is this
 * project's existing "needs attention" warning token (`MetricBand.Elevated`, see
 * `ui/theme/MetricBand.kt`), reused here rather than inventing a new color, matching AC13's
 * "suspended... with the hint shown" wording without being as alarming as [Rose]'s
 * critical/destructive treatment (see `PlacementEditor.kt`'s "MOVE HERE TO DELETE" for that
 * contrast). Deliberately no button or nav here — the actual "remap" action is just opening the
 * Key adapter while the device is in the orientation that's missing (P3's editor already supports
 * this); this card only needs to communicate that it's needed.
 */
@Composable
private fun TargetsListCard(targets: List<Target>, isLandscape: Boolean) {
    ShelfCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(text = "Targets", style = MonoLabel, color = InkFaint)
            if (targets.isEmpty()) {
                Text(
                    text = "No targets yet. Use Key adapter to add one.",
                    style = SansSmall,
                    color = InkFaint,
                )
            } else {
                targets.forEachIndexed { index, target ->
                    if (index > 0) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 1.dp)
                                .height(1.dp)
                                .background(Seam.copy(alpha = 0.5f)),
                        )
                    }
                    TargetRow(target = target, isLandscape = isLandscape)
                }
            }
        }
    }
}

/**
 * One row of [TargetsListCard]: the target's label plus, when suspended for the current
 * orientation, the P6 "remap for this orientation" hint — see [TargetsListCard]'s doc comment for
 * the full rationale. `TapDispatchResolver.placementForOrientation` returning `null` is a
 * one-line, already-tested pure check (task P5's `TapDispatchResolverTest`) with nothing further
 * worth extracting into its own pure-logic file for a single ternary string choice, so it's called
 * directly here rather than through a new wrapper.
 */
@Composable
private fun TargetRow(target: Target, isLandscape: Boolean) {
    val isSuspended = TapDispatchResolver.placementForOrientation(target, isLandscape) == null
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = target.label?.takeIf { it.isNotBlank() } ?: "(unlabeled)",
            style = SansSmall,
            color = if (isSuspended) InkFaint else Ink,
        )
        if (isSuspended) {
            Text(
                text = if (isLandscape) {
                    "Suspended — needs a landscape placement. Remap for this orientation."
                } else {
                    "Suspended — needs a portrait placement. Remap for this orientation."
                },
                style = MonoCaption,
                color = Amber,
            )
        }
    }
}

/**
 * Switch-profile dialog: a plain scrollable list of every profile (the active one marked, tapping
 * a *different* one switches and dismisses immediately — see [ShelfMappingTab]'s [onSwitchProfile]
 * doc comment for the AC11 "instant swap" contract). Modeled directly on `WatchedAppsScreen`'s
 * `InstalledAppPickerDialog`.
 */
@Composable
private fun SwitchProfileDialog(
    profiles: List<Profile>,
    activeProfileId: String,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "Switch profile", style = SansBody, color = Ink) },
        text = {
            LazyColumn(
                modifier = Modifier.height(240.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(profiles, key = { it.id }) { profile ->
                    val isActive = profile.id == activeProfileId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .shelfTappable(enabled = !isActive) { onPick(profile.id) }
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(text = profile.name, style = SansBody, color = Ink)
                        if (isActive) {
                            Text(text = "active", style = SansSmall, color = InkFaint)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Close", color = Ink)
            }
        },
    )
}

/**
 * Shared text-input dialog for both "+ New profile" and "Rename profile" (task P2): a single
 * [OutlinedTextField] prefilled with [initialName] (empty for create, the current name for
 * rename), validated live via [ProfileNaming.isValidNewName] against [existingProfiles] — the
 * confirm button is disabled and an inline error line shown while the current input is invalid
 * (blank, or a case-insensitive duplicate of an existing profile name), per this task's "minimal
 * validation — non-empty; don't over-engineer duplicate-name handling beyond a reasonable minimal
 * check" brief.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NamePromptDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    existingProfiles: List<Profile>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initialName) }
    val isValid = ProfileNaming.isValidNewName(existingProfiles, text)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = title, style = SansBody, color = Ink) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Ink,
                        unfocusedTextColor = Ink,
                        focusedBorderColor = Spectral,
                        unfocusedBorderColor = Seam,
                    ),
                )
                if (!isValid && text.isNotEmpty()) {
                    Text(
                        text = "Enter a name that isn't blank or already in use.",
                        style = SansSmall,
                        color = InkFaint,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = isValid) {
                Text(text = confirmLabel, color = if (isValid) Spectral else InkFaint)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Cancel", color = Ink)
            }
        },
    )
}

/**
 * Minimal tap-only gesture modifier matching every other overlay-content composable's inline
 * `pointerInput { awaitEachGesture { ... } }` pattern (e.g. `ShelfPanel.kt`'s `ShelfTabChip`,
 * `ShelfStatsTab.kt`'s `ClearCacheButton`/`StepperButton`) rather than `Modifier.clickable` —
 * factored into one small extension here since this file has several plain-tap rows/labels, to
 * avoid repeating the same six-line gesture block that many times in one file. No ripple/indication
 * is added, matching the existing overlay-window composables' equally plain style.
 */
private fun Modifier.shelfTappable(enabled: Boolean = true, onClick: () -> Unit): Modifier =
    if (!enabled) {
        this
    } else {
        this.pointerInput(onClick) {
            shelfTapDetector(onClick)
        }
    }

private suspend fun PointerInputScope.shelfTapDetector(onClick: () -> Unit) {
    awaitEachGesture {
        awaitFirstDown()
        val up = waitForUpOrCancellation()
        if (up != null) onClick()
    }
}
