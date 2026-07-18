package com.peteybytes.sliver.cache

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Plain-JVM tests for [CacheAssist]'s pure pieces only — [CacheAssist.appInfoIntent] and
 * [CacheAssist.queryCacheBytes] construct real `android.content.Intent`/`android.net.Uri`/
 * `android.app.usage.StorageStatsManager` instances and are not exercised here; see
 * `CacheAssist`'s own class doc comment for why (no Robolectric/instrumentation dependency in this
 * project, same precedent as `PermissionState.kt`'s intents and `OverlayService.resolveEmulatorLabel`).
 */
class CacheAssistTest {

    // ---- packageUriString ----

    @Test
    fun `packageUriString prefixes package colon`() {
        assertEquals("package:com.retroarch", CacheAssist.packageUriString("com.retroarch"))
    }

    @Test
    fun `packageUriString handles package names with dots and digits`() {
        assertEquals(
            "package:org.dolphinemu.dolphinemu2",
            CacheAssist.packageUriString("org.dolphinemu.dolphinemu2"),
        )
    }

    // ---- formatCacheSize ----

    @Test
    fun `formatCacheSize null renders as size unknown`() {
        assertEquals("Cache size unknown", CacheAssist.formatCacheSize(null))
    }

    @Test
    fun `formatCacheSize negative renders as size unknown`() {
        assertEquals("Cache size unknown", CacheAssist.formatCacheSize(-1L))
    }

    @Test
    fun `formatCacheSize zero renders in bytes`() {
        assertEquals("Cache: 0 B", CacheAssist.formatCacheSize(0L))
    }

    @Test
    fun `formatCacheSize small value renders in bytes`() {
        assertEquals("Cache: 512 B", CacheAssist.formatCacheSize(512L))
    }

    @Test
    fun `formatCacheSize just under 1KB renders in bytes`() {
        assertEquals("Cache: 1023 B", CacheAssist.formatCacheSize(1023L))
    }

    @Test
    fun `formatCacheSize renders in kilobytes once at or above 1024 bytes`() {
        assertEquals("Cache: 1 KB", CacheAssist.formatCacheSize(1024L))
    }

    @Test
    fun `formatCacheSize kilobytes rounds to whole number`() {
        assertEquals("Cache: 2 KB", CacheAssist.formatCacheSize(1536L))
    }

    @Test
    fun `formatCacheSize renders in megabytes once at or above 1024 kilobytes`() {
        assertEquals("Cache: 1.0 MB", CacheAssist.formatCacheSize(1024L * 1024))
    }

    @Test
    fun `formatCacheSize megabytes keeps one decimal`() {
        assertEquals("Cache: 12.5 MB", CacheAssist.formatCacheSize((12.5 * 1024 * 1024).toLong()))
    }

    @Test
    fun `formatCacheSize renders in gigabytes once at or above 1024 megabytes`() {
        assertEquals("Cache: 1.00 GB", CacheAssist.formatCacheSize(1024L * 1024 * 1024))
    }

    @Test
    fun `formatCacheSize gigabytes keeps two decimals`() {
        assertEquals(
            "Cache: 2.50 GB",
            CacheAssist.formatCacheSize((2.5 * 1024 * 1024 * 1024).toLong()),
        )
    }
}
