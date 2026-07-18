package com.peteybytes.sliver.cache

import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Process
import android.os.storage.StorageManager
import android.provider.Settings
import android.util.Log
import com.peteybytes.sliver.ui.config.isUsageAccessGranted

/**
 * Task 15 (AC6): "Clear cache" shelf-button support. Owns exactly two things per the plan's
 * files/modules table (`cache/CacheAssist.kt` — "App Info deep-link + StorageStatsManager size"):
 *
 *  1. Building the `ACTION_APPLICATION_DETAILS_SETTINGS` deep-link [Intent] for a given package —
 *     the tap target's *core* function, which must work with or without Usage Access.
 *  2. Best-effort cache-size lookup via [StorageStatsManager], gated on Usage Access (the special
 *     access `PACKAGE_USAGE_STATS` permission `queryStatsForPackage` requires) — used only to
 *     *decorate* the button with a size string; never a precondition for the button itself.
 *
 * ## What's pure/testable here vs. what isn't
 *
 * [packageUriString] and [formatCacheSize] are plain Kotlin with no Android framework types in
 * their signatures or bodies, so both are covered by plain-JVM unit tests in `CacheAssistTest`.
 * [appInfoIntent] and [queryCacheBytes] necessarily construct real `android.content.Intent`/
 * `android.net.Uri`/`android.app.usage.StorageStatsManager` instances — this project's unit-test
 * source set has no Robolectric/instrumentation dependency (confirmed: `grep -n
 * "robolectric\|androidx.test\|espresso"` over `app/build.gradle.kts`/`libs.versions.toml` finds
 * nothing, same as every prior task's verification), and the stock `android.jar` unit-test stub
 * throws `RuntimeException("Stub!")` from every framework method body, so constructing a real
 * `Intent`/calling a real `StorageStatsManager` method inside a plain JVM test isn't possible
 * without adding a new test framework. This matches this codebase's own established precedent
 * (`ui/config/PermissionState.kt`'s onboarding `Intent(Settings.ACTION_..., Uri.parse(...))`
 * construction, task 5, and `OverlayService.resolveEmulatorLabel`'s `PackageManager` call, task 10
 * — both framework-bound and verified only by code inspection, not unit tests) — "don't force a
 * test around genuine framework glue." [appInfoIntent] delegates its URI-string construction to
 * [packageUriString] specifically so the one genuinely error-prone, pure piece of the intent
 * ("package:" + pkg, not e.g. "pkg:" or a bare package name) is still covered by a real test.
 */
object CacheAssist {
    private const val TAG = "CacheAssist"

    /**
     * Pure: the `"package:" + packageName` URI string `ACTION_APPLICATION_DETAILS_SETTINGS`
     * requires (per the task's literal AC6 wording). Extracted standalone — not inlined into
     * [appInfoIntent] — specifically so this exact string-construction detail is unit-testable
     * without needing a real `android.net.Uri`.
     */
    fun packageUriString(packageName: String): String = "package:$packageName"

    /**
     * Builds the `ACTION_APPLICATION_DETAILS_SETTINGS` deep-link intent for [packageName], exactly
     * per the task's literal contract: `Intent(ACTION_APPLICATION_DETAILS_SETTINGS,
     * Uri.parse("package:" + pkg))`. `FLAG_ACTIVITY_NEW_TASK` is required because this fires from
     * [com.peteybytes.sliver.service.OverlayService] (a `Service` context, not an `Activity`) —
     * `Context.startActivity` throws `AndroidRuntimeException` without it when the starting context
     * isn't already an activity task.
     */
    fun appInfoIntent(packageName: String): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse(packageUriString(packageName)))
            .apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }

    /**
     * Best-effort cache-size lookup for [packageName] in bytes, or `null` ("size unknown") if
     * Usage Access isn't granted (checked via [isUsageAccessGranted], the same
     * `AppOpsManager`/`OPSTR_GET_USAGE_STATS` check `ui/config/PermissionState.kt` already
     * established in task 5 — reused here, not reimplemented) or if the query itself fails for any
     * reason.
     *
     * `StorageStatsManager.queryStatsForPackage` requires either the `PACKAGE_USAGE_STATS` special
     * access permission (exactly what Usage Access grants) or profile-owner status; this app only
     * ever has the former available. Even after the [isUsageAccessGranted] gate, the query can
     * still throw (`PackageManager.NameNotFoundException` if the package was uninstalled between
     * the gate check and this call, `SecurityException` if access isn't actually sufficient at call
     * time despite the earlier check — e.g. revoked in the moment) — wrapped in [runCatching] so
     * any such failure degrades to "size unknown" rather than crashing the service.
     */
    fun queryCacheBytes(context: Context, packageName: String): Long? {
        if (!isUsageAccessGranted(context)) return null
        return runCatching {
            val storageStatsManager =
                context.getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager
            storageStatsManager
                .queryStatsForPackage(StorageManager.UUID_DEFAULT, packageName, Process.myUserHandle())
                .cacheBytes
        }.onFailure { Log.w(TAG, "queryCacheBytes failed for $packageName", it) }.getOrNull()
    }

    /**
     * Pure: formats a byte count for the shelf button's subtitle. `null` (or a negative,
     * defensively — a real size is never negative) renders as "Cache size unknown" rather than a
     * bogus "0 B", so a failed/ungranted lookup never reads as "the cache actually is empty".
     * Picks the largest unit that reads as >= 1 (B/KB/MB/GB) so small and large caches both show a
     * sensibly-precise number instead of e.g. "0.0001 GB" or "104857600 B".
     */
    fun formatCacheSize(bytes: Long?): String {
        if (bytes == null || bytes < 0) return "Cache size unknown"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> "Cache: %.2f GB".format(gb)
            mb >= 1.0 -> "Cache: %.1f MB".format(mb)
            kb >= 1.0 -> "Cache: %.0f KB".format(kb)
            else -> "Cache: $bytes B"
        }
    }
}
