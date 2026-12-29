package com.sliver.gamepanel.ui.config

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sliver.gamepanel.R
import com.sliver.gamepanel.tile.AccessibilityAutoSwitch
import com.sliver.gamepanel.ui.theme.FrostedCornerRadius
import com.sliver.gamepanel.ui.theme.FrostedSurface
import com.sliver.gamepanel.ui.theme.Ink
import com.sliver.gamepanel.ui.theme.InkFaint
import com.sliver.gamepanel.ui.theme.InkSoft
import com.sliver.gamepanel.ui.theme.SansBody
import com.sliver.gamepanel.ui.theme.SansHeading
import com.sliver.gamepanel.ui.theme.SansSmall
import com.sliver.gamepanel.ui.theme.SilverHi
import com.sliver.gamepanel.ui.theme.SilverLo
import com.sliver.gamepanel.ui.theme.Spectral
import com.sliver.gamepanel.ui.theme.StageBackground
import com.sliver.gamepanel.ui.theme.VioletRich
import com.sliver.gamepanel.data.model.TemperatureUnit

/**
 * Snapshot of every grant/state this screen cares about, re-derived each time it's (re)computed —
 * see [rememberGrantState] for how this is kept fresh across a trip to system Settings and back.
 */
private data class GrantState(
    val overlayGranted: Boolean,
    val accessibilityGranted: Boolean,
    val notificationsGranted: Boolean,
    /** The hand-granted permission behind "Fully off when off" (see [AccessibilityAutoSwitch]). */
    val autoSwitchAllowed: Boolean,
)

/**
 * Re-checks every grant right now. Cheap synchronous system calls ([Settings.canDrawOverlays], two
 * [Settings.Secure] reads, a permission/notification-manager check) — safe to call from the
 * composition thread on every resume.
 *
 * The notification check is API-aware: on API 33+ (`TIRAMISU`) the runtime `POST_NOTIFICATIONS`
 * permission exists, so we check it via [ContextCompat.checkSelfPermission]; below 33 that
 * permission doesn't exist, so we degrade to whether notifications are enabled for the app at all
 * ([NotificationManagerCompat.areNotificationsEnabled]).
 */
private fun currentGrantState(context: android.content.Context): GrantState = GrantState(
    overlayGranted = Settings.canDrawOverlays(context),
    accessibilityGranted = isSliverAccessibilityServiceEnabled(context),
    notificationsGranted = areNotificationsGranted(context),
    autoSwitchAllowed = AccessibilityAutoSwitch.isAllowed(context),
)

private fun areNotificationsGranted(context: android.content.Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    } else {
        NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

/**
 * Deep-links to this app's system notification settings — the fallback when the runtime
 * `POST_NOTIFICATIONS` dialog won't reshow (permanently denied) or doesn't exist (pre-33).
 */
private fun openAppNotificationSettings(context: android.content.Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    context.startActivity(intent)
}

/** Unwraps the [Activity] backing a Compose [Context] (needed for `shouldShowRequestPermissionRationale`). */
private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/**
 * Tracks [GrantState], re-reading it whenever the lifecycle receives `ON_RESUME`. This is what
 * makes "granted state updates on return [from system Settings]" work without a manual app
 * restart: the user backgrounds Sliver to flip a permission in Settings, then returns — `onResume`
 * fires, this re-reads the three grant checks, and the composables below recompose with fresh
 * state. Deep-linking to system Settings and observing that flow end-to-end could not be verified
 * on-device in this sandbox (no emulator/device available) — see task 5's note for details.
 */
@Composable
private fun rememberGrantState(): GrantState {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var state by remember { mutableStateOf(currentGrantState(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                state = currentGrantState(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    return state
}

/**
 * Permissions onboarding walkthrough (task 5, AC7): one card per grant with rationale + a button
 * that deep-links to the relevant system settings screen, plus the offline statement. Reflects
 * current grant state on every composition and re-checks on `ON_RESUME` via [rememberGrantState]
 * so returning from system Settings updates the UI without a manual restart.
 *
 * Intentionally not a blocking wizard — every card, including the two required ones, is just
 * informational + a button; nothing here prevents the user from leaving this screen regardless of
 * grant state (AC7 explicitly requires the app to keep functioning, in a reduced form, with
 * Accessibility denied).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(
    modifier: Modifier = Modifier,
    sliverOn: Boolean = false,
    onSliverOnChange: (Boolean) -> Unit = {},
    temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
    onTemperatureUnitChange: (TemperatureUnit) -> Unit = {},
) {
    val context = LocalContext.current
    val grants = rememberGrantState()

    // Real runtime request for POST_NOTIFICATIONS — OnboardingScreen is hosted by MainActivity, a
    // genuine ComponentActivity, so a system permission dialog is available (unlike the overlay/
    // accessibility grants, which have no runtime-permission dialog and must deep-link to Settings).
    // The result callback is a no-op: the permission dialog pauses/resumes the host activity, so the
    // existing ON_RESUME re-read in rememberGrantState refreshes the card's granted state on return.
    // shouldShowRequestPermissionRationale returns false both before the first-ever ask AND once a
    // permission is permanently denied; this flag disambiguates so we only treat "false" as
    // "won't reshow" after we've actually fired at least one request.
    var notificationRequested by remember { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* state refreshes via ON_RESUME in rememberGrantState */ }

    Scaffold(
        modifier = modifier,
        containerColor = StageBackground,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.onboarding_title),
                        style = SansHeading,
                        color = SilverHi,
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = StageBackground,
                    titleContentColor = SilverHi,
                ),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.onboarding_subtitle),
                    style = SansSmall,
                    color = SilverHi.copy(alpha = 0.7f),
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }

            item {
                SliverPowerCard(on = sliverOn, onChange = onSliverOnChange)
            }

            item {
                QuickTileAlertCard()
            }

            item {
                PermissionCard(
                    title = stringResource(R.string.onboarding_overlay_title),
                    rationale = stringResource(R.string.onboarding_overlay_rationale),
                    granted = grants.overlayGranted,
                    grantedLabel = stringResource(R.string.onboarding_overlay_granted),
                    buttonLabel = stringResource(R.string.onboarding_overlay_grant_button),
                    onGrantClick = {
                        // Settings.canDrawOverlays(context) is checked above (grants.overlayGranted);
                        // this deep-links to the exact system screen for toggling it for this app.
                        val intent = Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + context.packageName),
                        )
                        context.startActivity(intent)
                    },
                )
            }

            item {
                PermissionCard(
                    title = stringResource(R.string.onboarding_accessibility_title),
                    rationale = stringResource(R.string.onboarding_accessibility_rationale),
                    granted = grants.accessibilityGranted,
                    grantedLabel = stringResource(R.string.onboarding_accessibility_granted),
                    buttonLabel = stringResource(R.string.onboarding_accessibility_grant_button),
                    onGrantClick = {
                        // There is no reliable public API to deep-link directly into this specific
                        // service's toggle across all OEM skins/API levels pre-fragment-args
                        // support; ACTION_ACCESSIBILITY_SETTINGS (the general accessibility list,
                        // where the user finds and enables "Sliver") is the standard, documented,
                        // reliable pattern used across the ecosystem. Not over-engineering this
                        // with a fragment-args-key extra, which is undocumented OEM behavior and
                        // not guaranteed to land the user on the right row.
                        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        context.startActivity(intent)
                    },
                )
            }

            item {
                FullyOffCard(granted = grants.autoSwitchAllowed)
            }

            item {
                PermissionCard(
                    title = stringResource(R.string.onboarding_notifications_title),
                    rationale = stringResource(R.string.onboarding_notifications_rationale),
                    granted = grants.notificationsGranted,
                    grantedLabel = stringResource(R.string.onboarding_notifications_granted),
                    buttonLabel = stringResource(R.string.onboarding_notifications_grant_button),
                    onGrantClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            val activity = context.findActivity()
                            // If the system won't reshow its dialog (permanently denied: the user
                            // already declined and shouldShowRationale is now false), the launcher
                            // would silently no-op, so deep-link to this app's notification settings
                            // instead. Otherwise fire the real runtime request.
                            val wontReshow = activity != null &&
                                !ActivityCompat.shouldShowRequestPermissionRationale(
                                    activity,
                                    Manifest.permission.POST_NOTIFICATIONS,
                                ) &&
                                ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.POST_NOTIFICATIONS,
                                ) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
                                notificationRequested
                            if (wontReshow) {
                                openAppNotificationSettings(context)
                            } else {
                                notificationRequested = true
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        } else {
                            // No runtime POST_NOTIFICATIONS below API 33 — take the user to the
                            // app's notification settings to (re)enable notifications directly.
                            openAppNotificationSettings(context)
                        }
                    },
                )
            }

            item {
                TemperatureUnitCard(
                    selected = temperatureUnit,
                    onSelect = onTemperatureUnitChange,
                )
            }

            item {
                DisclaimerCard(
                    title = stringResource(R.string.onboarding_device_support_title),
                    body = stringResource(R.string.onboarding_device_support_body),
                )
            }

            item {
                DisclaimerCard(
                    title = stringResource(R.string.onboarding_purpose_title),
                    body = stringResource(R.string.onboarding_purpose_body),
                )
            }

            item {
                ContributorsCard()
            }
        }
    }
}

@Composable
private fun PermissionCard(
    title: String,
    rationale: String,
    granted: Boolean,
    grantedLabel: String,
    buttonLabel: String,
    onGrantClick: () -> Unit,
) {
    FrostedSurface(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = SansHeading,
                    color = Ink,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = rationale,
                style = SansBody,
                color = InkSoft,
            )
            Spacer(modifier = Modifier.height(12.dp))
            if (granted) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "✓",
                        style = SansHeading,
                        color = Spectral,
                        modifier = Modifier.padding(end = 6.dp),
                    )
                    Text(text = grantedLabel, style = SansBody, color = Spectral)
                }
            } else {
                GrantButton(label = buttonLabel, onClick = onGrantClick)
            }
        }
    }
}

/**
 * "Fully off when off": optional. The title row shows whether the hand-granted permission is in
 * place. Under the text are the command that grants it, for a Shizuku terminal and for ADB from a
 * computer, each with a Copy button. The app cannot ask for this permission itself, so there is no
 * grant button; the status updates the next time this screen is opened or returned to.
 */
@Composable
private fun FullyOffCard(granted: Boolean) {
    val context = LocalContext.current
    val shellCommand = "pm grant " + context.packageName + " android.permission.WRITE_SECURE_SETTINGS"
    FrostedSurface(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.onboarding_fully_off_title),
                    style = SansHeading,
                    color = Ink,
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = if (granted) "✓" else "✕",
                    style = SansHeading,
                    color = if (granted) Spectral else InkFaint,
                    modifier = Modifier.padding(end = 6.dp),
                )
                Text(
                    text = stringResource(
                        if (granted) {
                            R.string.onboarding_fully_off_granted
                        } else {
                            R.string.onboarding_fully_off_not_granted
                        },
                    ),
                    style = SansBody,
                    color = if (granted) Spectral else InkFaint,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.onboarding_fully_off_body),
                style = SansBody,
                color = InkSoft,
            )
            Spacer(modifier = Modifier.height(12.dp))
            CommandBox(
                label = stringResource(R.string.onboarding_fully_off_shizuku_label),
                command = shellCommand,
            )
            Spacer(modifier = Modifier.height(10.dp))
            CommandBox(
                label = stringResource(R.string.onboarding_fully_off_adb_label),
                command = "adb shell $shellCommand",
            )
        }
    }
}

/** A labelled command in a darker inset box, with a Copy button beside it. */
@Composable
private fun CommandBox(label: String, command: String) {
    val context = LocalContext.current
    Text(text = label, style = SansBody, color = InkFaint)
    Spacer(modifier = Modifier.height(6.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(color = SilverLo, shape = RoundedCornerShape(8.dp))
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = command,
            style = SansBody.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Normal),
            color = Ink,
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(10.dp))
        GrantButton(
            label = stringResource(R.string.onboarding_fully_off_copy),
            onClick = { copyCommand(context, command) },
        )
    }
}

/** Copies [command] to the clipboard. Android 13 and up show their own "copied" notice. */
private fun copyCommand(context: Context, command: String) {
    val clipboard = context.getSystemService(android.content.ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("command", command))
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        android.widget.Toast.makeText(
            context,
            context.getString(R.string.onboarding_fully_off_copied),
            android.widget.Toast.LENGTH_SHORT,
        ).show()
    }
}

@Composable
private fun GrantButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .background(color = Spectral, shape = RoundedCornerShape(20.dp))
            .clickable { onClick() }
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        Text(
            text = label,
            style = SansBody.copy(fontWeight = FontWeight.Bold),
            color = Color.White,
        )
    }
}

/**
 * Quick-tile alert callout (task 11, AC6): a deliberately distinct informational card explaining
 * that Sliver is switched on/off from its quick-settings tile in the notification pull-down. Built
 * on the shared [FrostedSurface] like the plain cards, but set apart by a spectral-violet
 * left-accent stripe running the full height of the leading edge — an on-theme "active /
 * informational" treatment reusing [Spectral], NOT a new color. The [IntrinsicSize.Min] row height
 * lets the stripe's `fillMaxHeight` match the text column; clipping to [FrostedCornerRadius] keeps
 * the square-edged stripe inside the surface's rounded corners.
 */
/**
 * Sliver on/off, the same switch as the quick settings tile. Off means fully off: no sliver, no
 * mapped buttons, no stick mouse.
 */
@Composable
private fun SliverPowerCard(on: Boolean, onChange: (Boolean) -> Unit) {
    FrostedSurface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(FrostedCornerRadius)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "Sliver", style = SansHeading, color = Spectral)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (on) {
                        "On. The sliver and mapped buttons are working."
                    } else {
                        "Off. Nothing is shown and no buttons are mapped."
                    },
                    style = SansBody,
                    color = InkSoft,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            com.sliver.gamepanel.overlay.ShelfSwitch(checked = on, onCheckedChange = onChange)
        }
    }
}

@Composable
private fun QuickTileAlertCard() {
    FrostedSurface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(FrostedCornerRadius)),
    ) {
        Row(modifier = Modifier.height(IntrinsicSize.Min)) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(Spectral),
            )
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = stringResource(R.string.onboarding_quicktile_title),
                    style = SansHeading,
                    color = Spectral,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.onboarding_quicktile_body),
                    style = SansBody,
                    color = InkSoft,
                )
            }
        }
    }
}

/**
 * Temperature-unit preference card (task 10): a segmented `°C | °F` control writing
 * `Settings.temperatureUnit`. Deliberately a segmented selector, not a bare "Show °F" switch — both
 * units get an explicit, equally-weighted segment. Celsius stays the canonical stored value; this
 * only governs display (conversion happens at each render site via `overlay/TemperatureFormat.kt`).
 * Tab-chip visual pattern mirrors the shelf's `ShelfTabBar`/`ShelfTabChip`: the active segment uses
 * the spectral-violet gradient (`VioletRich`→`Spectral`) on white text, matching CONTEXT.md's
 * "idle = silver, alive = violet" rule for selected chrome.
 */
@Composable
private fun TemperatureUnitCard(
    selected: TemperatureUnit,
    onSelect: (TemperatureUnit) -> Unit,
) {
    FrostedSurface(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.onboarding_temp_unit_title),
                style = SansHeading,
                color = Ink,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.onboarding_temp_unit_rationale),
                style = SansBody,
                color = InkSoft,
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(InkFaint.copy(alpha = 0.15f))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TemperatureUnitSegment(
                    label = stringResource(R.string.onboarding_temp_unit_celsius),
                    isSelected = selected == TemperatureUnit.CELSIUS,
                    onClick = { onSelect(TemperatureUnit.CELSIUS) },
                    modifier = Modifier.weight(1f),
                )
                TemperatureUnitSegment(
                    label = stringResource(R.string.onboarding_temp_unit_fahrenheit),
                    isSelected = selected == TemperatureUnit.FAHRENHEIT,
                    onClick = { onSelect(TemperatureUnit.FAHRENHEIT) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun TemperatureUnitSegment(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val background = if (isSelected) {
        Modifier.background(
            Brush.linearGradient(colors = listOf(VioletRich, Spectral)),
            RoundedCornerShape(7.dp),
        )
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(7.dp))
            .then(background)
            .clickable { onClick() }
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = SansBody.copy(fontWeight = FontWeight.Bold),
            color = if (isSelected) Color.White else InkFaint,
        )
    }
}

/**
 * Plain informational disclaimer card (task 12, AC7): a title + body on the shared [FrostedSurface].
 * Used for the device-support and app-purpose disclaimers; copy lives in
 * `strings.xml` under `onboarding_device_support_*` / `onboarding_purpose_*` and is user-refinable.
 */
@Composable
private fun DisclaimerCard(title: String, body: String) {
    FrostedSurface(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = SansHeading,
                color = Ink,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = body,
                style = SansBody,
                color = InkSoft,
            )
        }
    }
}

/**
 * Credits card: a title over a short list of the people behind Sliver, each as a name + role pair.
 * Built on the shared [FrostedSurface] like the other plain cards (no accent stripe — reserved for
 * the quick-tile alert). Copy lives in `strings.xml` under `onboarding_contributors_*`.
 */
@Composable
private fun ContributorsCard() {
    FrostedSurface(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.onboarding_contributors_title),
                style = SansHeading,
                color = Ink,
            )
            Spacer(modifier = Modifier.height(12.dp))
            ContributorRow(
                name = stringResource(R.string.onboarding_contributors_atlvscw_name),
                role = stringResource(R.string.onboarding_contributors_atlvscw_role),
            )
            Spacer(modifier = Modifier.height(8.dp))
            ContributorRow(
                name = stringResource(R.string.onboarding_contributors_peteybytes_name),
                role = stringResource(R.string.onboarding_contributors_peteybytes_role),
            )
        }
    }
}

@Composable
private fun ContributorRow(name: String, role: String) {
    Column {
        Text(
            text = name,
            style = SansBody.copy(fontWeight = FontWeight.Bold),
            color = Ink,
        )
        Text(
            text = role,
            style = SansSmall,
            color = InkSoft,
        )
    }
}
