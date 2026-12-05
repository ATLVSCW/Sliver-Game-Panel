package com.sliver.gamepanel

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.lifecycleScope
import com.sliver.gamepanel.data.SettingsRepository
import com.sliver.gamepanel.service.OverlayServiceState
import com.sliver.gamepanel.tile.SliverPower
import com.sliver.gamepanel.data.model.Settings
import com.sliver.gamepanel.ui.config.OnboardingScreen
import com.sliver.gamepanel.ui.theme.SliverTheme
import kotlinx.coroutines.launch

/**
 * Rarely-opened config/onboarding surface.
 *
 * Sole content is [OnboardingScreen] (the permissions/offline-statement walkthrough).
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
                val sliverOn by OverlayServiceState.isRunning.collectAsState()
                OnboardingScreen(
                    sliverOn = sliverOn,
                    onSliverOnChange = { on ->
                        SliverPower.set(this, on)
                        lifecycleScope.launch { SliverPower.save(this@MainActivity, on) }
                    },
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
