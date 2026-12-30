package com.geoauto.app.ui.diagnostics

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.geoauto.app.networking.TileTrafficSnapshot
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CacheStorageCardTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun detailsToggleIndependentlyOfClearingCache() {
        var clears = 0
        val state = DiagnosticsUiState(
            ephemeralCacheMb = 25,
            tileTraffic = TileTrafficSnapshot(requests = 13, downloads = 4, blocked = 5),
            cacheWrites = "HTTP cache writes since launch 10",
        )
        compose.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                DiagnosticsSheetContent(
                    state = state,
                    onClearEphemeralCache = { clears++ },
                    onExportRedactedLog = {},
                    onRunEndpointCheck = {},
                    onDismiss = {},
                )
            }
        }
        compose.onNodeWithText("25 / 250 MiB").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Blocked by cooldown").assertDoesNotExist()
        compose.onNodeWithText("Show Details").performScrollTo().performClick()
        compose.onNodeWithText("Blocked by cooldown").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(state.cacheWrites).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Hide Details").performScrollTo().performClick()
        compose.onNodeWithText(state.cacheWrites).assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, clears) }
        compose.onNode(hasText("Clear Cache") and hasAnySibling(hasText("Cache & Storage")))
            .performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, clears) }
    }
}
