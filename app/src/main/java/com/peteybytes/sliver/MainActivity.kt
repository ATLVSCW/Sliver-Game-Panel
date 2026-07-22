package com.peteybytes.sliver

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.peteybytes.sliver.ui.config.OnboardingScreen
import com.peteybytes.sliver.ui.theme.SliverTheme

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

        setContent {
            SliverTheme {
                OnboardingScreen()
            }
        }
    }
}
