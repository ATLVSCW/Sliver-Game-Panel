package com.sliver.gamepanel.overlay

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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sliver.gamepanel.data.model.Profile
import com.sliver.gamepanel.data.model.ProfileDeletion
import com.sliver.gamepanel.data.model.ProfileNaming
import com.sliver.gamepanel.data.model.ProfilesState
import com.sliver.gamepanel.data.model.Target
import com.sliver.gamepanel.service.TapDispatchResolver
import com.sliver.gamepanel.ui.theme.Amber
import com.sliver.gamepanel.ui.theme.DrawerDivider
import com.sliver.gamepanel.ui.theme.Ink
import com.sliver.gamepanel.ui.theme.InkFaint
import com.sliver.gamepanel.ui.theme.MonoCaption
import com.sliver.gamepanel.ui.theme.MonoLabel
import com.sliver.gamepanel.ui.theme.SansBody
import com.sliver.gamepanel.ui.theme.SansSmall
import com.sliver.gamepanel.ui.theme.Seam
import com.sliver.gamepanel.ui.theme.Spectral
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import com.sliver.gamepanel.ui.theme.VioletRich
import kotlinx.coroutines.delay

// Text sizes for this tab, larger than the drawer's compact styles so text is easy to read and
// buttons are easy to hit.
private val TabLabel = MonoLabel.copy(fontSize = 11.sp, lineHeight = 14.sp)
private val TabBody = SansBody.copy(fontSize = 14.sp, lineHeight = 19.sp)
private val TabSmall = SansSmall.copy(fontSize = 11.5.sp, lineHeight = 15.sp)
private val TabCaption = MonoCaption.copy(fontSize = 10.5.sp, lineHeight = 14.sp)
private val TabButtonText = SansBody.copy(fontSize = 14.sp, lineHeight = 18.sp)

/** Fill for plain buttons in this tab, a little lighter than the card behind them. */
private val ShelfButtonFill = Color(0xFFD6D8E2)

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
 * @param profilesState live `ProfilesState` (task P1), collected by the caller
 *   ([com.sliver.gamepanel.service.OverlayService]) the same way `tempAlertEnabled`/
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
 * @param onDeleteActiveProfile invoked when the user confirms deleting the active profile in the
 *   [ShelfModal] confirmation; the caller persists via `SettingsRepository.deleteProfile` against
 *   whichever profile is active at write time. The Delete action is shown only when
 *   [ProfileDeletion.canDelete] is true for the active profile (hidden for the last remaining
 *   profile), so this is never invoked for a non-deletable profile.
 * @param onTextInputVisibilityChange invoked `true` while [NamePromptDialog] (create/rename) is
 *   showing its text field, `false` when it's dismissed. The shelf window is normally
 *   `FLAG_NOT_FOCUSABLE` (it must never steal input focus from the game — see
 *   `OverlayService.buildShelfLayoutParams`), which also means the IME never appears for any
 *   `TextField` inside it (a window that can't take focus can't take keyboard focus either). The
 *   caller ([com.sliver.gamepanel.service.OverlayService]) uses this signal to briefly clear
 *   `FLAG_NOT_FOCUSABLE` on the shelf window for exactly the lifetime of the name-prompt modal, so
 *   the field can actually be typed into (ADR-0004's "IME/focus handling... intentionally not
 *   reproduced" gap).
 * @param isLandscape task P6 (AC13): the device's current orientation, read once by the caller
 *   ([com.sliver.gamepanel.service.OverlayService]) at shelf-open time — see [ShelfPanel]'s
 *   matching parameter doc comment for the full "why read-once, not live" reasoning. Drives
 *   [TargetsListCard]'s per-target "suspended" marking below.
 */
@Composable
fun ShelfMappingTab(
    profilesState: ProfilesState,
    modifier: Modifier = Modifier,
    mappingEnabled: Boolean = false,
    onMappingEnabledChange: (Boolean) -> Unit = {},
    tapFlashEnabled: Boolean = false,
    onTapFlashEnabledChange: (Boolean) -> Unit = {},
    onKeyAdapterClick: () -> Unit = {},
    onSwitchProfile: (String) -> Unit = {},
    onCreateProfile: (String) -> Unit = {},
    onRenameActiveProfile: (String) -> Unit = {},
    onDeleteActiveProfile: () -> Unit = {},
    onTextInputVisibilityChange: (Boolean) -> Unit = {},
    isLandscape: Boolean = false,
) {
    val activeProfile = profilesState.profiles.firstOrNull { it.id == profilesState.activeProfileId }
        ?: profilesState.profiles.firstOrNull()
    val canDeleteActive = ProfileDeletion.canDelete(profilesState, profilesState.activeProfileId)

    var showSwitchDialog by remember { mutableStateOf(false) }
    var showNewProfileDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 6.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        MappingToggleRow(enabled = mappingEnabled, onEnabledChange = onMappingEnabledChange)

        TapFlashToggleRow(enabled = tapFlashEnabled, onEnabledChange = onTapFlashEnabledChange)

        KeyAdapterButton(onClick = onKeyAdapterClick)

        ProfileSelectorCard(
            activeProfileName = activeProfile?.name ?: "—",
            canDelete = canDeleteActive,
            onSwitchClick = { showSwitchDialog = true },
            onRenameClick = { showRenameDialog = true },
            onNewProfileClick = { showNewProfileDialog = true },
            onDeleteClick = { showDeleteDialog = true },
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
            onTextInputVisibilityChange = onTextInputVisibilityChange,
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
            onTextInputVisibilityChange = onTextInputVisibilityChange,
        )
    }

    // Guard on canDeleteActive as well as activeProfile: if the state changes underneath (e.g. the
    // profile count drops to 1) while this dialog is open, the confirm becomes inert rather than
    // deleting the last remaining profile — canDelete is the same gate that hid the Delete action.
    if (showDeleteDialog && activeProfile != null && canDeleteActive) {
        DeleteProfileDialog(
            profileName = activeProfile.name,
            onDismiss = { showDeleteDialog = false },
            onConfirm = {
                onDeleteActiveProfile()
                showDeleteDialog = false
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
                Text(text = "Mapping", style = TabLabel, color = Ink, fontWeight = FontWeight.Bold)
                Text(
                    text = "Turn the profile's buttons on",
                    style = TabSmall,
                    color = Ink,
                )
            }
            ShelfSwitch(checked = enabled, onCheckedChange = onEnabledChange)
        }
    }
}

/**
 * "Tap flash" switch (`Settings.confirmationFlashEnabled`): a quick flash, sized like the circle,
 * where a tap button touches the screen. Only tap buttons flash; scroll buttons do not.
 */
@Composable
private fun TapFlashToggleRow(enabled: Boolean, onEnabledChange: (Boolean) -> Unit) {
    ShelfCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "Tap flash", style = TabLabel, color = Ink, fontWeight = FontWeight.Bold)
                Text(
                    text = "Show a flash where a button taps",
                    style = TabSmall,
                    color = Ink,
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
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 40.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(text = "Key adapter", style = TabBody, color = Ink, fontWeight = FontWeight.Bold)
                Text(text = "Place buttons on screen", style = TabSmall, color = Ink)
            }
            Text(text = "›", style = TabBody.copy(fontSize = 22.sp, lineHeight = 24.sp), color = Spectral)
        }
    }
}

/**
 * In-drawer profile selector: active profile name (tap to open [SwitchProfileDialog]) plus
 * "Rename" and "+ New profile" text actions. Per this task's brief, a small drawer panel calls for
 * a simple list/menu rather than a full picker screen — a [ShelfModal] with a scrollable list
 * (see [SwitchProfileDialog] below), not a separate navigation destination.
 */
@Composable
private fun ProfileSelectorCard(
    activeProfileName: String,
    canDelete: Boolean,
    onSwitchClick: () -> Unit,
    onRenameClick: () -> Unit,
    onNewProfileClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    ShelfCard {
        Column {
            Text(text = "Profile", style = TabLabel, color = Ink, fontWeight = FontWeight.Bold)
            // Full-width picker: tap to switch profiles.
            Row(
                modifier = Modifier
                    .padding(top = 8.dp)
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    // No fill: same gray as the card, with just the outline.
                    .border(1.dp, DrawerDivider, RoundedCornerShape(10.dp))
                    .shelfTappable { onSwitchClick() }
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = activeProfileName, style = TabBody, color = Ink, modifier = Modifier.weight(1f))
                Text(text = "▾", style = TabBody, color = Ink)
            }
            Row(
                modifier = Modifier
                    .padding(top = 10.dp)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // No fill: same gray as the card, with just the outline.
                ShelfButton(text = "Rename", onClick = onRenameClick, modifier = Modifier.weight(1f), filled = false)
                ShelfButton(text = "+ New", onClick = onNewProfileClick, modifier = Modifier.weight(1f), filled = false)
            }
            // Delete sits on its own line, set apart and in a quiet grey, so it is hard to hit by
            // accident. It still asks before deleting (DeleteProfileDialog).
            if (canDelete) {
                Box(
                    modifier = Modifier
                        .padding(vertical = 12.dp)
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(DrawerDivider.copy(alpha = 0.5f)),
                )
                ShelfButton(
                    text = "Delete profile",
                    onClick = onDeleteClick,
                    modifier = Modifier.fillMaxWidth(),
                    textColor = InkFaint,
                    filled = false,
                )
            }
        }
    }
}

/**
 * In-drawer confirmation for deleting the active profile, hosted via [ShelfModal] (ADR-0004), not a
 * platform dialog — same host as [SwitchProfileDialog]/[NamePromptDialog]. Confirm invokes
 * [onConfirm] (the caller's `onDeleteActiveProfile`) and dismisses; Cancel/tap-outside just
 * dismisses. No text input, so it needs no `onTextInputVisibilityChange`/IME-focus handling.
 */
@Composable
private fun DeleteProfileDialog(
    profileName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    ShelfModal(onDismiss = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(text = "Delete profile?", style = TabBody, color = Ink)
            Text(
                text = "\"$profileName\" and its buttons will be deleted. This can't be undone.",
                style = TabSmall,
                color = Ink,
            )
            Row(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ShelfButton(text = "Cancel", onClick = onDismiss, modifier = Modifier.weight(1f))
                ShelfButton(
                    text = "Delete",
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f),
                    textColor = InkFaint,
                )
            }
        }
    }
}

/**
 * A plain, full-size button (at least 44 dp tall) for this tab and its pop-ups. [filled] false
 * leaves just the outline, used for the quiet "Delete profile" button. [enabled] false greys the
 * text and ignores taps (for example Create while the name is blank).
 */
@Composable
private fun ShelfButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    textColor: Color = VioletRich,
    filled: Boolean = true,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(10.dp))
            .then(if (filled) Modifier.background(ShelfButtonFill) else Modifier)
            .border(1.dp, DrawerDivider, RoundedCornerShape(10.dp))
            .shelfTappable(enabled = enabled) { onClick() }
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        // One line only: in a narrow pop-up the word must never break across lines.
        Text(
            text = text,
            style = TabButtonText,
            color = if (enabled) textColor else InkFaint,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * Read-only list of the active profile's [Target]s (task P2 scope — no edit/delete UI; see this
 * file's top doc comment). Each target shows its [Target.label], or the literal placeholder
 * "(unlabeled)" per this task's brief.
 *
 * ## Suspended-target hint (task P6, AC13)
 *
 * A target with no placement for the device's *current* orientation ([isLandscape]) is never
 * mis-tapped — [com.sliver.gamepanel.service.SliverAccessibilityService] already skips the
 * dispatch entirely (task P5's `TapDispatchResolver.placementForOrientation` null-check). This
 * card surfaces that same null-check as a visible "remap for this orientation" hint so the user
 * understands *why* a mapped button they pressed did nothing: the label is dimmed to [InkFaint]
 * (this project's existing muted/inactive treatment) and a small [Amber] caption line names the missing orientation — [Amber] is this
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
            Text(text = "Targets", style = TabLabel, color = Ink, fontWeight = FontWeight.Bold)
            if (targets.isEmpty()) {
                Text(
                    text = "No targets yet. Use Key adapter to add one.",
                    style = TabSmall,
                    color = Ink,
                )
            } else {
                targets.forEachIndexed { index, target ->
                    if (index > 0) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 1.dp)
                                .height(1.dp)
                                .background(DrawerDivider.copy(alpha = 0.5f)),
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
            style = TabBody,
            color = if (isSuspended) InkFaint else Ink,
        )
        if (isSuspended) {
            Text(
                text = if (isLandscape) {
                    "Suspended — needs a landscape placement. Remap for this orientation."
                } else {
                    "Suspended — needs a portrait placement. Remap for this orientation."
                },
                style = TabCaption,
                color = Amber,
            )
        }
    }
}

/**
 * Switch-profile dialog: a plain scrollable list of every profile (the active one marked, tapping
 * a *different* one switches and dismisses immediately — see [ShelfMappingTab]'s [onSwitchProfile]
 * doc comment for the AC11 "instant swap" contract).
 *
 * Hosted via [ShelfModal] (ADR-0004), not `androidx.compose.material3.AlertDialog`, which crashes
 * the instant it shows from the `Service`-hosted overlay window. The behavior is unchanged: the
 * same scrollable profile list, the same active marker, the same instant tap-to-switch, and the
 * same tap-outside/Close to dismiss (previously `AlertDialog`'s outside-tap + Close button).
 */
@Composable
private fun SwitchProfileDialog(
    profiles: List<Profile>,
    activeProfileId: String,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    ShelfModal(onDismiss = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = "Switch profile", style = TabBody, color = Ink)
            LazyColumn(
                modifier = Modifier.height(240.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(profiles, key = { it.id }) { profile ->
                    val isActive = profile.id == activeProfileId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .then(if (isActive) Modifier.background(ShelfButtonFill) else Modifier)
                            .shelfTappable(enabled = !isActive) { onPick(profile.id) }
                            .padding(horizontal = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(text = profile.name, style = TabBody, color = Ink)
                        if (isActive) {
                            Text(text = "active", style = TabSmall, color = Ink)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Shared text-input dialog for both "+ New profile" and "Rename profile" (task P2): a single
 * [OutlinedTextField] prefilled with [initialName] (empty for create, the current name for
 * rename), validated live via [ProfileNaming.isValidNewName] against [existingProfiles] — the
 * confirm button is disabled and an inline error line shown while the current input is invalid
 * (blank, or a case-insensitive duplicate of an existing profile name), per this task's "minimal
 * validation — non-empty; don't over-engineer duplicate-name handling beyond a reasonable minimal
 * check" brief.
 *
 * IME visibility fix: the shelf window this dialog is hosted in is `FLAG_NOT_FOCUSABLE`, so the
 * keyboard never appeared for [OutlinedTextField] even though the field itself rendered fine (see
 * [onTextInputVisibilityChange]'s doc comment on [ShelfMappingTab]). A [DisposableEffect] reports
 * this dialog's shown/hidden lifecycle through that callback so the caller can make the window
 * focusable for exactly as long as this composable is in the tree, and a short-delayed
 * [LaunchedEffect] then requests focus on the field and explicitly asks the IME to show — the
 * delay gives the window manager time to actually hand keyboard focus to the now-focusable window
 * before Compose asks it to show the keyboard (requesting immediately after the flag change is
 * flaky: the window hasn't finished gaining focus yet).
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
    onTextInputVisibilityChange: (Boolean) -> Unit = {},
) {
    var text by remember { mutableStateOf(initialName) }
    val isValid = ProfileNaming.isValidNewName(existingProfiles, text)
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    DisposableEffect(Unit) {
        onTextInputVisibilityChange(true)
        onDispose { onTextInputVisibilityChange(false) }
    }

    LaunchedEffect(Unit) {
        // See this composable's doc comment: the shelf window needs a moment to actually become
        // focusable before requesting field focus / showing the IME does anything.
        delay(150)
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    // Hosted via ShelfModal (ADR-0004), not AlertDialog. Behavior preserved exactly: the same
    // prefilled single-line field, the same live [ProfileNaming.isValidNewName] validation, the
    // same disabled confirm (the confirm label is dimmed and inert while invalid) and the same
    // inline error line while the current input is non-empty but invalid.
    ShelfModal(onDismiss = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(text = title, style = TabBody, color = Ink)
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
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
                    style = TabSmall,
                    color = Ink,
                )
            }
            Row(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ShelfButton(
                    text = confirmLabel,
                    onClick = { onConfirm(text) },
                    modifier = Modifier.weight(1f),
                    enabled = isValid,
                )
                ShelfButton(
                    text = "Cancel",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    textColor = InkFaint,
                )
            }
        }
    }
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
