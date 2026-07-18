package com.peteybytes.sliver.ui.config

import android.content.Intent
import android.content.pm.PackageManager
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.peteybytes.sliver.R
import com.peteybytes.sliver.data.SettingsRepository
import com.peteybytes.sliver.data.model.WatchedApps
import com.peteybytes.sliver.ui.theme.FrostedSurface
import com.peteybytes.sliver.ui.theme.Ink
import com.peteybytes.sliver.ui.theme.InkFaint
import com.peteybytes.sliver.ui.theme.InkSoft
import com.peteybytes.sliver.ui.theme.SansBody
import com.peteybytes.sliver.ui.theme.SansHeading
import com.peteybytes.sliver.ui.theme.SansSmall
import com.peteybytes.sliver.ui.theme.Seam
import com.peteybytes.sliver.ui.theme.Silver
import com.peteybytes.sliver.ui.theme.SilverHi
import com.peteybytes.sliver.ui.theme.Spectral
import com.peteybytes.sliver.ui.theme.StageBackground
import kotlinx.coroutines.launch

/**
 * One row's worth of display data for the watched-apps checklist: a package name, whether it's
 * currently on the watched list, and a resolved human-readable label (falls back to the raw
 * package name when the app isn't installed on-device, which is expected for most of the seeded
 * default emulator list — these are seeds for apps the user *may* install, not apps guaranteed
 * to already be present).
 */
private data class WatchedAppRow(
    val packageName: String,
    val label: String,
    val isInstalled: Boolean,
    val isWatched: Boolean,
)

/** One row's worth of display data for the "add installed app" picker list. */
private data class InstalledAppRow(
    val packageName: String,
    val label: String,
)

/**
 * Resolves a human-readable app label for [packageName] via [PackageManager], or `null` if the
 * package isn't installed/resolvable on this device. Requires the `<queries>` launcher-intent
 * declaration in the manifest to see most third-party apps on API 30+ (package visibility).
 */
private fun resolveLabel(pm: PackageManager, packageName: String): String? =
    try {
        val appInfo = pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
        pm.getApplicationLabel(appInfo).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

/**
 * Enumerates installed, launchable apps (i.e. apps with a `MAIN`/`LAUNCHER` activity) via a
 * `queryIntentActivities` scan rather than `getInstalledApplications`. This is a deliberate
 * choice: `getInstalledApplications` returns background/library/system-service packages that
 * have no UI a user would ever "watch" as a foreground emulator, which would make the picker
 * noisy. Restricting to launchable apps is exactly what the `<queries>` manifest block above was
 * declared for, and is a reasonable judgment call for "pick an app you can play in foreground" —
 * it also structurally excludes most system-only packages (system apps that _do_ have a launcher
 * icon, e.g. Settings/Camera, are still included by design; the user can simply choose not to
 * watch them).
 */
private fun queryLaunchableApps(pm: PackageManager): List<InstalledAppRow> {
    val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val resolved = pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0))
    return resolved
        .mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            val label = try {
                info.loadLabel(pm).toString()
            } catch (_: Exception) {
                pkg
            }
            InstalledAppRow(packageName = pkg, label = label)
        }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
}

/**
 * Watched-apps config screen: the checklist of pre-seeded emulator packages (task 4) plus an
 * "add any installed app" picker. This is currently the entirety of [com.peteybytes.sliver.MainActivity]'s
 * content — no navigation/scaffold beyond a single top bar, per task 4's explicit scope (settings,
 * permissions walkthrough, and cache-assist are separate later tasks).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchedAppsScreen(
    watchedApps: WatchedApps,
    repository: SettingsRepository,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val pm = remember { context.packageManager }
    val scope = rememberCoroutineScope()
    val controller = remember(repository) { WatchedAppsController(repository) }

    var showPicker by rememberSaveable { mutableStateOf(false) }

    val seededRows = remember(watchedApps.packages) {
        WatchedApps.DEFAULT_PACKAGES.map { pkg ->
            val label = resolveLabel(pm, pkg)
            WatchedAppRow(
                packageName = pkg,
                label = label ?: pkg,
                isInstalled = label != null,
                isWatched = pkg in watchedApps.packages,
            )
        }
    }

    // Manually-added watched packages that aren't part of the seeded default list get their own
    // section so they aren't silently invisible after being added via the picker.
    val manualRows = remember(watchedApps.packages) {
        (watchedApps.packages - WatchedApps.DEFAULT_PACKAGES)
            .sorted()
            .map { pkg ->
                val label = resolveLabel(pm, pkg)
                WatchedAppRow(
                    packageName = pkg,
                    label = label ?: pkg,
                    isInstalled = label != null,
                    isWatched = true,
                )
            }
    }

    Scaffold(
        modifier = modifier,
        containerColor = StageBackground,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.watched_apps_title),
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
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            Text(
                text = stringResource(R.string.watched_apps_subtitle),
                style = SansSmall,
                color = SilverHi.copy(alpha = 0.7f),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    SectionLabel(stringResource(R.string.watched_apps_section_seeded))
                }
                items(seededRows, key = { it.packageName }) { row ->
                    WatchedAppRowItem(
                        row = row,
                        onToggle = {
                            scope.launch { controller.toggleApp(row.packageName) }
                        },
                    )
                }

                if (manualRows.isNotEmpty()) {
                    item {
                        SectionLabel(stringResource(R.string.watched_apps_section_added))
                    }
                    items(manualRows, key = { it.packageName }) { row ->
                        WatchedAppRowItem(
                            row = row,
                            onToggle = {
                                scope.launch { controller.toggleApp(row.packageName) }
                            },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                AddAppButton(onClick = { showPicker = true })
            }
        }
    }

    if (showPicker) {
        InstalledAppPickerDialog(
            pm = pm,
            alreadyWatched = watchedApps.packages,
            onDismiss = { showPicker = false },
            onPick = { pkg ->
                scope.launch { controller.addApp(pkg) }
                showPicker = false
            },
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = SansBody,
        color = SilverHi,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
    )
}

@Composable
private fun WatchedAppRowItem(row: WatchedAppRow, onToggle: () -> Unit) {
    FrostedSurface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle() },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = row.label, style = SansBody, color = Ink)
                if (row.isInstalled) {
                    Text(text = row.packageName, style = SansSmall, color = InkFaint)
                } else {
                    Text(
                        text = stringResource(R.string.watched_apps_not_installed, row.packageName),
                        style = SansSmall,
                        color = InkFaint,
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Checkbox(
                checked = row.isWatched,
                onCheckedChange = { onToggle() },
                colors = CheckboxDefaults.colors(
                    checkedColor = Spectral,
                    uncheckedColor = Seam,
                    checkmarkColor = Color.White,
                ),
            )
        }
    }
}

@Composable
private fun AddAppButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .background(color = Spectral, shape = RoundedCornerShape(24.dp))
            .clickable { onClick() }
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text(
            text = stringResource(R.string.watched_apps_add_button),
            style = SansBody.copy(fontWeight = FontWeight.Bold),
            color = Color.White,
        )
    }
}

/**
 * Full-screen-ish dialog listing installed launchable apps (via [queryLaunchableApps]) for the
 * user to pick one to add to the watched set. Kept as a plain scrollable list (no search/filter)
 * per task 4's "thin vertical slice" allowance.
 */
@Composable
private fun InstalledAppPickerDialog(
    pm: PackageManager,
    alreadyWatched: Set<String>,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    val apps = remember { queryLaunchableApps(pm) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Silver,
        title = {
            Text(
                text = stringResource(R.string.watched_apps_picker_title),
                style = SansHeading,
                color = Ink,
            )
        },
        text = {
            LazyColumn(
                modifier = Modifier.height(360.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(apps, key = { it.packageName }) { app ->
                    val alreadyAdded = app.packageName in alreadyWatched
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !alreadyAdded) { onPick(app.packageName) }
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = app.label, style = SansBody, color = Ink)
                            Text(text = app.packageName, style = SansSmall, color = InkFaint)
                        }
                        if (alreadyAdded) {
                            Text(
                                text = stringResource(R.string.watched_apps_already_added),
                                style = SansSmall,
                                color = InkSoft,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.watched_apps_picker_close), color = Ink)
            }
        },
    )
}
