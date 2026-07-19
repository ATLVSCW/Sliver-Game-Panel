package com.peteybytes.sliver

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.peteybytes.sliver.data.SettingsRepository
import com.peteybytes.sliver.data.model.WatchedApps
import com.peteybytes.sliver.ui.config.OnboardingScreen
import com.peteybytes.sliver.ui.config.WatchedAppsScreen
import com.peteybytes.sliver.ui.theme.SansBody
import com.peteybytes.sliver.ui.theme.Spectral
import com.peteybytes.sliver.ui.theme.StageBackground
import com.peteybytes.sliver.ui.theme.SilverHi
import com.peteybytes.sliver.ui.theme.SilverLo
import com.peteybytes.sliver.ui.theme.SliverTheme

/**
 * Rarely-opened config/onboarding surface.
 *
 * As of task 5, this hosts two reachable screens behind a minimal top-level tab switch: the
 * permissions/offline-statement/cache-clear walkthrough ([OnboardingScreen], task 5) and the
 * watched-apps checklist + "add installed app" picker ([WatchedAppsScreen], task 4). This is
 * deliberately the simplest reasonable navigation — a two-tab [TabRow] switching which screen's
 * content is shown — rather than a full navigation-library setup, per task 5's explicit scope
 * ("don't over-build navigation infrastructure"). A dedicated general "Settings" tab (dock side,
 * sliver style, etc.) is NOT part of this task and is not added here; those are implied by later
 * tasks that will extend this activity's content further.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val repository = SettingsRepository(applicationContext)

        setContent {
            SliverTheme {
                var selectedTab by rememberSaveable { mutableIntStateOf(0) }
                val tabTitles = listOf(
                    stringResource(R.string.onboarding_tab_setup),
                    stringResource(R.string.onboarding_tab_watched_apps),
                )

                Column(modifier = Modifier.fillMaxSize()) {
                    // Material3's TopAppBar (used inside OnboardingScreen/WatchedAppsScreen) pads
                    // itself below the status bar by default; TabRow doesn't, so with
                    // enableEdgeToEdge() it renders invisibly underneath the status bar unless
                    // padded explicitly here.
                    TabRow(
                        modifier = Modifier.statusBarsPadding(),
                        selectedTabIndex = selectedTab,
                        containerColor = StageBackground,
                        contentColor = SilverHi,
                        indicator = { tabPositions ->
                            // Without tabIndicatorOffset, the indicator is "forced to fill up the
                            // entire tab row" (per TabRow's own kdoc) — a solid block covering both
                            // tab labels — instead of a thin underline beneath the selected tab.
                            TabRowDefaults.SecondaryIndicator(
                                modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                                color = Spectral,
                            )
                        },
                    ) {
                        tabTitles.forEachIndexed { index, title ->
                            Tab(
                                selected = selectedTab == index,
                                onClick = { selectedTab = index },
                                text = {
                                    Text(
                                        text = title,
                                        style = SansBody,
                                        color = if (selectedTab == index) SilverHi else SilverLo,
                                    )
                                },
                            )
                        }
                    }

                    Column(modifier = Modifier.fillMaxSize().weight(1f)) {
                        when (selectedTab) {
                            0 -> OnboardingScreen()
                            else -> {
                                val watchedApps by repository.watchedApps.collectAsState(initial = WatchedApps())
                                WatchedAppsScreen(
                                    watchedApps = watchedApps,
                                    repository = repository,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
