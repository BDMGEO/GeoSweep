package com.geoauto.app.ui.diagnostics

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.geoauto.app.networking.CachePolicy
import com.geoauto.app.networking.LayerCacheStats
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Geometric layout assertions verifying the Per-Layer Tile Cache row fix (v2):
 * 1. Disk, Tiles, and Hit sit strictly above the progress bar line.
 * 2. Both metrics and progress bar stay strictly to the left of the Clear button.
 * 3. Strict vertical containment: metrics.top >= clear.top AND progressBar.bottom <= clear.bottom.
 * 4. The Clear button preserves its expected height (>= 48.dp touch target).
 */
class PerLayerTileCacheRowLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun metricsAndProgressBar_fitStrictlyWithinClearButtonVerticalSpace() {
        val entries = listOf(
            LayerCacheStats(
                layerId = "nexrad",
                layerName = "NEXRAD Base Reflectivity",
                cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
                diskSizeMb = 0.60,
                cachedTileCount = 103L,
                sessionHits = 6,
                sessionNetworkFetches = 97,
            ),
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                PerLayerTileCacheCard(
                    layerCacheStats = entries,
                    onClearAllLayerCaches = {},
                    onClearLayerCache = {},
                )
            }
        }

        val metricsBounds = composeRule.onNodeWithTag("cache_metrics_row_nexrad").getUnclippedBoundsInRoot()
        val progressBounds = composeRule.onNodeWithTag("cache_progress_nexrad").getUnclippedBoundsInRoot()
        val clearBounds = composeRule.onNodeWithTag("cache_clear_btn_nexrad").getUnclippedBoundsInRoot()

        assertTrue(
            "Expected metrics bottom (${metricsBounds.bottom}) <= progress top (${progressBounds.top})",
            metricsBounds.bottom <= progressBounds.top,
        )
        assertTrue(
            "Expected metrics right (${metricsBounds.right}) <= Clear left (${clearBounds.left})",
            metricsBounds.right <= clearBounds.left,
        )
        assertTrue(
            "Expected progress right (${progressBounds.right}) <= Clear left (${clearBounds.left})",
            progressBounds.right <= clearBounds.left,
        )
        assertTrue(
            "Expected metrics top (${metricsBounds.top}) >= Clear top (${clearBounds.top})",
            metricsBounds.top >= clearBounds.top,
        )
        assertTrue(
            "Expected progress bottom (${progressBounds.bottom}) <= Clear bottom (${clearBounds.bottom})",
            progressBounds.bottom <= clearBounds.bottom,
        )
        val clearHeight = clearBounds.bottom - clearBounds.top
        assertTrue(
            "Expected Clear button height ($clearHeight) >= 48.dp",
            clearHeight >= 48.dp,
        )
    }

    @Test
    fun compactWidthWithLargeValues_preservesHorizontalAndVerticalContainment() {
        val entries = listOf(
            LayerCacheStats(
                layerId = "nexrad_large",
                layerName = "NEXRAD Base Reflectivity",
                cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
                diskSizeMb = 128.45,
                cachedTileCount = 14820L,
                sessionHits = 100,
                sessionNetworkFetches = 0,
            ),
        )

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Box(modifier = Modifier.width(360.dp)) {
                    PerLayerTileCacheCard(
                        layerCacheStats = entries,
                        onClearAllLayerCaches = {},
                        onClearLayerCache = {},
                    )
                }
            }
        }

        val metricsBounds = composeRule.onNodeWithTag("cache_metrics_row_nexrad_large").getUnclippedBoundsInRoot()
        val progressBounds = composeRule.onNodeWithTag("cache_progress_nexrad_large").getUnclippedBoundsInRoot()
        val clearBounds = composeRule.onNodeWithTag("cache_clear_btn_nexrad_large").getUnclippedBoundsInRoot()

        assertTrue(
            "Expected metrics bottom (${metricsBounds.bottom}) <= progress top (${progressBounds.top})",
            metricsBounds.bottom <= progressBounds.top,
        )
        assertTrue(
            "Expected metrics right (${metricsBounds.right}) <= Clear left (${clearBounds.left})",
            metricsBounds.right <= clearBounds.left,
        )
        assertTrue(
            "Expected progress right (${progressBounds.right}) <= Clear left (${clearBounds.left})",
            progressBounds.right <= clearBounds.left,
        )
        assertTrue(
            "Expected metrics top (${metricsBounds.top}) >= Clear top (${clearBounds.top})",
            metricsBounds.top >= clearBounds.top,
        )
        assertTrue(
            "Expected progress bottom (${progressBounds.bottom}) <= Clear bottom (${clearBounds.bottom})",
            progressBounds.bottom <= clearBounds.bottom,
        )
    }
}
