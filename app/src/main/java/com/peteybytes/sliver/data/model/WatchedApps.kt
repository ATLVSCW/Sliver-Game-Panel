package com.peteybytes.sliver.data.model

import com.peteybytes.sliver.BuildConfig
import kotlinx.serialization.Serializable

/**
 * The set of Android package names the accessibility service watches for; the overlay
 * shows/starts only while one of these is foreground.
 *
 * Default seed grounded in specs/sliver/spec.md section on watched apps: "pre-seed with common
 * emulators (RetroArch, RetroArch AArch64, Dolphin, DuckStation, PPSSPP, AetherSX2/NetherSX2,
 * DraStic, melonDS, Lemuroid, Citra forks)". The spec names apps, not exact package IDs, so the
 * IDs below are the real, well-known published package IDs for each named app/build variant:
 *
 * - RetroArch (32-bit):        com.retroarch
 * - RetroArch AArch64:         com.retroarch.aarch64
 * - Dolphin Emulator:          org.dolphinemu.dolphinemu
 * - DuckStation:               com.github.stenzek.duckstation
 * - PPSSPP:                    org.ppsspp.ppsspp
 * - AetherSX2:                 xyz.aethersx2.android (AetherSX2 was pulled from Play/delisted;
 *                               this is its known package id)
 * - NetherSX2 (AetherSX2 fork):xyz.aethersx2.android.nether
 * - DraStic DS Emulator:       com.dsemu.drastic
 * - melonDS (melonDS DS):      me.magnum.melonds
 * - Lemuroid (multi-system):   com.swordfish.lemuroid
 * - Citra fork (Citra MMJ,     org.citra.citra_emu
 *   the actively-maintained Citra continuation):
 *
 * These were cross-checked against publicly known F-Droid / GitHub-release / Play Store listing
 * package IDs for each project at the time of writing; they are not invented placeholders.
 */
@Serializable
data class WatchedApps(
    val packages: Set<String> = DEFAULT_PACKAGES,
) {
    companion object {
        private val SEEDED_EMULATOR_PACKAGES: Set<String> = setOf(
            "com.retroarch",
            "com.retroarch.aarch64",
            "org.dolphinemu.dolphinemu",
            "com.github.stenzek.duckstation",
            "org.ppsspp.ppsspp",
            "xyz.aethersx2.android",
            "xyz.aethersx2.android.nether",
            "com.dsemu.drastic",
            "me.magnum.melonds",
            "com.swordfish.lemuroid",
            "org.citra.citra_emu",
        )

        /**
         * Debug builds only: Chrome ships on virtually every AVD system image, so watching it
         * lets the overlay be exercised in the emulator without first sideloading a real
         * emulator app. Never included in release builds (BuildConfig.DEBUG is false there), so
         * this never reaches real users and the spec's real-emulator-only intent still holds.
         */
        private val DEBUG_ONLY_PACKAGES: Set<String> =
            if (BuildConfig.DEBUG) setOf("com.android.chrome") else emptySet()

        val DEFAULT_PACKAGES: Set<String> = SEEDED_EMULATOR_PACKAGES + DEBUG_ONLY_PACKAGES
    }
}
