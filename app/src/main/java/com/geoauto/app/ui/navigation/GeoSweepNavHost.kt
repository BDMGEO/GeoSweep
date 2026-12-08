package com.geoauto.app.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * Top-level Compose navigation host connecting all full-screen GeoSweep routes without requiring
 * external navigation-compose runtime dependencies. Modal bottom sheets (Point Identify, Map Layers,
 * Diagnostics) are hosted inside MainMapHudScreen.
 */
@Composable
fun GeoSweepNavHost(
    isSafeMode: Boolean,
    mainMapContent: @Composable (
        onOpenCustomOgc: () -> Unit,
        onOpenOfflineBasemaps: () -> Unit,
        onOpenSettings: () -> Unit,
    ) -> Unit,
    customOgcContent: @Composable (onBack: () -> Unit) -> Unit,
    offlineBasemapsContent: @Composable (onBack: () -> Unit) -> Unit,
    settingsAboutContent: @Composable (onBack: () -> Unit, onOpenOfflineBasemaps: () -> Unit) -> Unit,
    safeModeRecoveryContent: @Composable () -> Unit,
) {
    if (isSafeMode) {
        safeModeRecoveryContent()
        return
    }

    var currentRoute by rememberSaveable { mutableStateOf(GeoSweepRoutes.MAIN_MAP) }

    BackHandler(enabled = currentRoute != GeoSweepRoutes.MAIN_MAP) {
        currentRoute = GeoSweepRoutes.MAIN_MAP
    }

    when (currentRoute) {
        GeoSweepRoutes.MAIN_MAP -> {
            mainMapContent(
                { currentRoute = GeoSweepRoutes.CUSTOM_OGC_SERVER },
                { currentRoute = GeoSweepRoutes.OFFLINE_BASEMAPS },
                { currentRoute = GeoSweepRoutes.SETTINGS_ABOUT },
            )
        }
        GeoSweepRoutes.CUSTOM_OGC_SERVER -> {
            customOgcContent { currentRoute = GeoSweepRoutes.MAIN_MAP }
        }
        GeoSweepRoutes.OFFLINE_BASEMAPS -> {
            offlineBasemapsContent { currentRoute = GeoSweepRoutes.MAIN_MAP }
        }
        GeoSweepRoutes.SETTINGS_ABOUT -> {
            settingsAboutContent(
                { currentRoute = GeoSweepRoutes.MAIN_MAP },
                { currentRoute = GeoSweepRoutes.OFFLINE_BASEMAPS },
            )
        }
        GeoSweepRoutes.SAFE_MODE_RECOVERY -> {
            safeModeRecoveryContent()
        }
    }
}
