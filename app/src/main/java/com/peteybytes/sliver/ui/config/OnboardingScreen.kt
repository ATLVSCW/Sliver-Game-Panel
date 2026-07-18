package com.peteybytes.sliver.ui.config

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.peteybytes.sliver.R
import com.peteybytes.sliver.service.ManualShowNotifier
import com.peteybytes.sliver.ui.theme.FrostedSurface
import com.peteybytes.sliver.ui.theme.Ink
import com.peteybytes.sliver.ui.theme.InkFaint
import com.peteybytes.sliver.ui.theme.InkSoft
import com.peteybytes.sliver.ui.theme.SansBody
import com.peteybytes.sliver.ui.theme.SansHeading
import com.peteybytes.sliver.ui.theme.SansSmall
import com.peteybytes.sliver.ui.theme.SilverHi
import com.peteybytes.sliver.ui.theme.Spectral
import com.peteybytes.sliver.ui.theme.StageBackground

/**
 * Snapshot of every grant/state this screen cares about, re-derived each time it's (re)computed —
 * see [rememberGrantState] for how this is kept fresh across a trip to system Settings and back.
 */
private data class GrantState(
    val overlayGranted: Boolean,
    val accessibilityGranted: Boolean,
    val usageAccessGranted: Boolean,
)

/**
 * Re-checks all three grants right now. Cheap synchronous system calls
 * ([Settings.canDrawOverlays], two [Settings.Secure] reads, one [android.app.AppOpsManager] call)
 * — safe to call from the composition thread on every resume.
 */
private fun currentGrantState(context: android.content.Context): GrantState = GrantState(
    overlayGranted = Settings.canDrawOverlays(context),
    accessibilityGranted = isSliverAccessibilityServiceEnabled(context),
    usageAccessGranted = isUsageAccessGranted(context),
)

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
 * that deep-links to the relevant system settings screen, plus the offline statement and a
 * "clear my own cache" housekeeping action. Reflects current grant state on every composition and
 * re-checks on `ON_RESUME` via [rememberGrantState] so returning from system Settings updates the
 * UI without a manual restart.
 *
 * Intentionally not a blocking wizard — every card, including the two required ones, is just
 * informational + a button; nothing here prevents the user from leaving this screen regardless of
 * grant state (AC7 explicitly requires the app to keep functioning, in a reduced form, with
 * Accessibility denied).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val grants = rememberGrantState()

    // Task 16 (AC7): keep the "show Sliver manually" notification's presence in sync with the
    // accessibility grant state every time this screen (re)computes with a fresh GrantState — see
    // ManualShowNotifier's own doc comment for why this app-open-driven trigger point is the only
    // honest option (no always-on background component exists while accessibility is denied).
    // Keyed on the observed boolean (not Unit) so this only actually posts/cancels when the value
    // changes, not on every unrelated recomposition.
    LaunchedEffect(grants.accessibilityGranted) {
        ManualShowNotifier.updateAccessibilityDeniedNotification(context, grants.accessibilityGranted)
    }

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
                PermissionCard(
                    title = stringResource(R.string.onboarding_usage_title),
                    rationale = stringResource(R.string.onboarding_usage_rationale),
                    granted = grants.usageAccessGranted,
                    grantedLabel = stringResource(R.string.onboarding_usage_granted),
                    buttonLabel = stringResource(R.string.onboarding_usage_grant_button),
                    optionalBadge = stringResource(R.string.onboarding_usage_optional_badge),
                    onGrantClick = {
                        val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                        context.startActivity(intent)
                    },
                )
            }

            item {
                OfflineStatementCard()
            }

            item {
                ClearCacheCard()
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
    optionalBadge: String? = null,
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
                if (optionalBadge != null) {
                    Text(
                        text = optionalBadge,
                        style = SansSmall,
                        color = InkFaint,
                    )
                }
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

@Composable
private fun OfflineStatementCard() {
    FrostedSurface(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.onboarding_offline_title),
                style = SansHeading,
                color = Ink,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.onboarding_offline_body),
                style = SansBody,
                color = InkSoft,
            )
        }
    }
}

@Composable
private fun ClearCacheCard() {
    val context = LocalContext.current
    val clearedMessage = stringResource(R.string.onboarding_cache_cleared_toast)

    FrostedSurface(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.onboarding_cache_title),
                style = SansHeading,
                color = Ink,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.onboarding_cache_body),
                style = SansBody,
                color = InkSoft,
            )
            Spacer(modifier = Modifier.height(12.dp))
            GrantButton(
                label = stringResource(R.string.onboarding_cache_button),
                onClick = {
                    clearSliverOwnCache(context)
                    Toast.makeText(context, clearedMessage, Toast.LENGTH_SHORT).show()
                },
            )
        }
    }
}

/**
 * Deletes Sliver's own on-device cache directories (never another app's — that's the separate
 * "cache assist" feature, task 15, which targets the foreground emulator via
 * `StorageStatsManager`/App Info deep-link). Simple best-effort housekeeping: failures are
 * swallowed since this is a low-stakes convenience action, not a critical operation, and the
 * cache dirs will simply be recreated by the OS/app as needed regardless of outcome.
 */
private fun clearSliverOwnCache(context: android.content.Context) {
    runCatching { context.cacheDir?.deleteRecursively() }
    runCatching { context.externalCacheDir?.deleteRecursively() }
}
