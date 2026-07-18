package com.peteybytes.sliver.ui.config

import android.app.AppOpsManager
import android.content.Context
import android.os.Process
import android.provider.Settings

/**
 * Fully-qualified `ComponentName`-style string identifying [SliverAccessibilityService], in the
 * `package/.ClassName`-relative form Android uses inside the colon-separated
 * `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES` string.
 *
 * IMPORTANT — cross-task contract: `SliverAccessibilityService` itself does not exist yet as of
 * task 5 (this task only builds the onboarding walkthrough that *checks* whether it's enabled).
 * It is built in task 6. Whoever implements task 6 MUST either:
 *   1. Declare the service in `AndroidManifest.xml` and name the class exactly
 *      `com.peteybytes.sliver.service.SliverAccessibilityService` so this constant continues to
 *      match, or
 *   2. Update [ACCESSIBILITY_SERVICE_COMPONENT] below to match whatever name/package they choose.
 *
 * The value intentionally uses the same "package/RelativeClass" shorthand Android itself uses in
 * `ENABLED_ACCESSIBILITY_SERVICES` (equivalent to `android.content.ComponentName.flattenToString()`)
 * as a plain string literal, since we don't have the actual service class to reference yet.
 */
const val ACCESSIBILITY_SERVICE_COMPONENT: String =
    "com.peteybytes.sliver/com.peteybytes.sliver.service.SliverAccessibilityService"

/**
 * Parses Android's colon-separated `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES` value and
 * checks whether [componentName] (an exact `package/Class` string) is present.
 *
 * Extracted as a standalone pure function (rather than inlined into the Compose check) because
 * this list format is easy to get subtly wrong: entries are colon-separated
 * (`"pkg1/Class1:pkg2/Class2"`), the string can be null/empty when no services are enabled, and
 * entries can have incidental whitespace. This function is unit-tested in isolation in
 * `PermissionStateTest` — see task note for task 5.
 */
fun parseEnabledAccessibilityServices(enabledServicesSetting: String?, componentName: String): Boolean {
    if (enabledServicesSetting.isNullOrEmpty()) return false
    return enabledServicesSetting
        .split(':')
        .any { it.trim().equals(componentName, ignoreCase = true) }
}

/**
 * Whether [ACCESSIBILITY_SERVICE_COMPONENT] is currently enabled, per the system's
 * `Settings.Secure` accessibility state. Requires both `ACCESSIBILITY_ENABLED == 1` (accessibility
 * subsystem is on at all) and the service's component to be present in
 * `ENABLED_ACCESSIBILITY_SERVICES` (a user can have accessibility "on" globally with zero services
 * enabled, or with only unrelated services enabled).
 */
fun isSliverAccessibilityServiceEnabled(context: Context): Boolean {
    val accessibilityEnabled = Settings.Secure.getInt(
        context.contentResolver,
        Settings.Secure.ACCESSIBILITY_ENABLED,
        0,
    ) == 1
    if (!accessibilityEnabled) return false

    val enabledServices = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
    )
    return parseEnabledAccessibilityServices(enabledServices, ACCESSIBILITY_SERVICE_COMPONENT)
}

/**
 * Whether Usage Access is granted to this app, via the standard `AppOpsManager` check — there is
 * no dedicated boolean API for this permission (unlike `Settings.canDrawOverlays`), so checking
 * `OPSTR_GET_USAGE_STATS` against this app's own uid/package is the conventional technique used
 * across the ecosystem for this exact check.
 *
 * [AppOpsManager.unsafeCheckOpNoThrow] is annotated `@Deprecated` by the platform (in favor of
 * `noteOp`/`noteOpNoThrow`, which additionally *record* a usage event for op-monitoring purposes —
 * semantics we don't want for a passive read-only capability check). It remains the standard,
 * functionally-correct call for exactly this "is this op currently allowed" query and is used
 * unconditionally since minSdk 31 is already `>= Build.VERSION_CODES.Q`, making any pre-Q
 * `checkOpNoThrow` fallback dead code.
 */
@Suppress("DEPRECATION")
fun isUsageAccessGranted(context: Context): Boolean {
    val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
    val mode = appOps.unsafeCheckOpNoThrow(
        AppOpsManager.OPSTR_GET_USAGE_STATS,
        Process.myUid(),
        context.packageName,
    )
    return mode == AppOpsManager.MODE_ALLOWED
}
