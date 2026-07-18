package com.peteybytes.sliver.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

/**
 * THROWAWAY verification screen for task 2 (theme foundation). Not part of the real app UI —
 * renders every palette token, both type scales, a frosted-surface sample, and metric-band
 * swatches so the exact hex values can be visually/textually cross-checked against the mockups.
 * Safe to delete once this task is reviewed; a later task will build the real sliver/drawer UI.
 */
@Composable
fun ThemeSwatchPreview() {
    SliverTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(StageBackground),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Text("Sliver theme swatches", style = SansHeading, color = SilverHi)

                SwatchRow(
                    "Silver surfaces",
                    listOf(
                        "silver-hi #E8E7EA" to SilverHi,
                        "silver #D9D7DC" to Silver,
                        "silver-lo #C7C4CC" to SilverLo,
                        "seam #B3AFBA" to Seam,
                    ),
                )

                SwatchRow(
                    "Ink",
                    listOf(
                        "ink #210452" to Ink,
                        "ink-soft #3C2A6E" to InkSoft,
                        "ink-faint #6F639A" to InkFaint,
                    ),
                )

                SwatchRow(
                    "Spectral violet (active-only)",
                    listOf(
                        "spectral #7F00FF" to Spectral,
                        "spectral-soft #9A3CFF" to SpectralSoft,
                        "violet-rich #5805D8" to VioletRich,
                    ),
                )

                SwatchRow(
                    "Metric bands",
                    listOf(
                        "normal (spectral) #7F00FF" to MetricBand.Normal.color(),
                        "elevated (amber) #FFC96F" to MetricBand.Elevated.color(),
                        "critical (rose) #FF6F9A" to MetricBand.Critical.color(),
                    ),
                )

                Text("Type scale", style = SansHeading, color = SilverHi)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Silver, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("59.8", style = MetricHero, color = Spectral)
                    Text("41.5 °C", style = MetricValue, color = Ink)
                    Text("27", style = MetricValueCompact, color = Ink)
                    Text("CPU TEMP", style = MonoLabel, color = InkFaint)
                    Text("44% used", style = MonoCaption, color = InkFaint)
                    Text("RetroArch", style = SansHeading, color = Ink)
                    Text("Screen mapping", style = SansBody, color = Ink)
                    Text("On — this game's map is live", style = SansSmall, color = InkFaint)
                }

                Text("Frosted surface", style = SansHeading, color = SilverHi)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 6f),
                ) {
                    // backdrop content the frosted panel blurs, standing in for "game behind it"
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(VioletRich),
                    )
                    FrostedSurface(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp)
                            .frostedBlur()
                            .softEdgeGlow(color = Spectral, alpha = 0.35f),
                    ) {
                        Box(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                            Text(
                                "Frosted surface + hairline seam + spectral glow",
                                style = SansBody,
                                color = Ink,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SwatchRow(title: String, swatches: List<Pair<String, Color>>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = SansHeading, color = SilverHi)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            swatches.forEach { (label, color) ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .background(color, RoundedCornerShape(8.dp)),
                    )
                    Text(label, style = MonoCaption, color = SilverHi)
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 380, heightDp = 900)
@Composable
private fun ThemeSwatchPreviewPreview() {
    ThemeSwatchPreview()
}
