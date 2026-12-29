package com.sliver.gamepanel.ui.config

import android.content.Context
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
 *      `com.sliver.gamepanel.service.SliverAccessibilityService` so this constant continues to
 *      match, or
 *   2. Update [ACCESSIBILITY_SERVICE_COMPONENT] below to match whatever name/package they choose.
 *
 * The value intentionally uses the same "package/RelativeClass" shorthand Android itself uses in
 * `ENABLED_ACCESSIBILITY_SERVICES` (equivalent to `android.content.ComponentName.flattenToString()`)
 * as a plain string literal, since we don't have the actual service class to reference yet.
 */
const val ACCESSIBILITY_SERVICE_COMPONENT: String =
    "com.sliver.gamepanel/com.sliver.gamepanel.service.SliverAccessibilityService"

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
 * True when [entry] and [componentName] name the same component. Android writes a component either
 * in full (`pkg/pkg.Class`) or short (`pkg/.Class`); both forms count as the same one.
 */
private fun sameAccessibilityComponent(entry: String, componentName: String): Boolean {
    fun full(value: String): String {
        val trimmed = value.trim()
        val slash = trimmed.indexOf('/')
        if (slash < 0) return trimmed
        val pkg = trimmed.substring(0, slash)
        val cls = trimmed.substring(slash + 1)
        return pkg + "/" + if (cls.startsWith(".")) pkg + cls else cls
    }
    return full(entry).equals(full(componentName), ignoreCase = true)
}

/**
 * Returns the `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES` value with [componentName] added.
 *
 * Add only: every entry already in [enabledServicesSetting] is kept exactly as written, in the same
 * order, so no other app's accessibility service is ever switched off by this. If [componentName]
 * is already there (in either the full or the short form), the value comes back unchanged.
 */
fun withAccessibilityServiceAdded(enabledServicesSetting: String?, componentName: String): String {
    val current = enabledServicesSetting.orEmpty()
    if (current.split(':').any { it.isNotBlank() && sameAccessibilityComponent(it, componentName) }) {
        return current
    }
    val kept = current.trim().trimEnd(':')
    return if (kept.isEmpty()) componentName else "$kept:$componentName"
}
