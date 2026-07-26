package com.peteybytes.sliver

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.lifecycleScope
import com.peteybytes.sliver.data.SettingsRepository
import com.peteybytes.sliver.data.model.Settings
import com.peteybytes.sliver.ui.config.OnboardingScreen
import com.peteybytes.sliver.ui.theme.SliverTheme
import kotlinx.coroutines.launch

/**
 * Rarely-opened config/onboarding surface.
 *
 * Sole content is [OnboardingScreen] (the permissions/offline-statement walkthrough). Watched-apps
 * (task 3 of the toggle revamp) was a dead feature — nothing consumed the watched-apps list once
 * the QS tile became the sole starter — so its tab and all supporting UI/data were deleted rather
 * than kept around unused.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Same constructor/DI as OverlayService / SliverAccessibilityService: an application-context
        // SettingsRepository over the shared DataStore. OnboardingScreen was purely presentational
        // until task 10 — now it reads/writes the one setting it owns (Settings.temperatureUnit) via
        // this repo. Celsius stays the canonical stored value; the °C/°F pick only affects display.
        val settingsRepository = SettingsRepository(applicationContext)

        setContent {
            SliverTheme {
                // Live read: collectAsState so flipping the segmented control (which writes back
                // through updateSettings below) recomposes the active segment. Mirrors the
                // collectAsState-at-the-call-site pattern OverlayService uses for live settings.
                val settings by settingsRepository.settings.collectAsState(initial = Settings())
                OnboardingScreen(
                    temperatureUnit = settings.temperatureUnit,
                    onTemperatureUnitChange = { unit ->
                        lifecycleScope.launch {
                            settingsRepository.updateSettings { it.copy(temperatureUnit = unit) }
                        }
                    },
                )
            }
        }
    }
}
