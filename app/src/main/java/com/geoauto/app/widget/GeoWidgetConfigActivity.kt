package com.geoauto.app.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.ui.theme.GeoSweepTheme
import kotlinx.coroutines.launch

/**
 * Native Android drop-in configuration activity launched automatically when a user
 * places GeoMapAppWidget on the home screen (or reconfigures it via long-press).
 */
class GeoWidgetConfigActivity : ComponentActivity() {

    private var appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // Default to CANCELED so pressing Back aborts widget placement cleanly
        setResult(RESULT_CANCELED)

        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        lifecycleScope.launch {
            val store = WidgetViewportStore
            val initialSettings = store.getSettings(applicationContext, appWidgetId)
            val liveState = if (AppServicesContainer.isInitialized) {
                AppServicesContainer.locationSessionManager.state.value
            } else {
                LiveGeoRepository.locationSession.state.value
            }
            val hasLiveCenter = (liveState.hasGpsFix || liveState.hasCachedLocation) &&
                liveState.latitude.isFinite() && liveState.longitude.isFinite() &&
                !(liveState.latitude == 0.0 && liveState.longitude == 0.0)
            val fallbackCenter = if (hasLiveCenter) {
                liveState.latitude to liveState.longitude
            } else {
                store.getAppFallbackCenter(applicationContext) ?: (39.0707 to -75.5602)
            }
            val unitSystem = if (AppServicesContainer.isInitialized) {
                AppServicesContainer.preferencesStore.unitSystem.value
            } else {
                MeasurementSystem.IMPERIAL
            }

            setContent {
                var settings by remember { mutableStateOf(initialSettings) }
                GeoSweepTheme {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                    ) {
                        GeoWidgetConfigScreen(
                            settings = settings,
                            onSettingsChange = { settings = it },
                            onSaveWidget = { finalSettings ->
                                saveAndFinish(finalSettings)
                            },
                            fallbackCenterLat = fallbackCenter.first,
                            fallbackCenterLon = fallbackCenter.second,
                            unitSystem = unitSystem,
                            modifier = Modifier.safeDrawingPadding(),
                        )
                    }
                }
            }
        }
    }

    private fun saveAndFinish(settings: WidgetSettings) {
        lifecycleScope.launch {
            WidgetViewportStore.saveSettings(applicationContext, appWidgetId, settings)
            val targetMode = if (settings.startInLiveMode) {
                WidgetFeedMode.LIVE
            } else {
                WidgetFeedMode.PAUSED
            }
            WidgetViewportStore.setFeedMode(applicationContext, appWidgetId, targetMode)

            if (settings.startInLiveMode) {
                WidgetSnapshotWorker.clearSingleFrameFetchToken(appWidgetId)
                WidgetSnapshotWorker.cancelWidget(applicationContext, appWidgetId)
                WidgetViewportStore.setFetchingSingleFrame(applicationContext, appWidgetId, false)
                WidgetSnapshotWorker.schedulePeriodicUpdates(applicationContext, appWidgetId)
                WidgetSnapshotWorker.refreshNow(applicationContext, appWidgetId, forceRefresh = true)
            } else {
                val fetchToken = java.util.UUID.randomUUID().toString()
                WidgetSnapshotWorker.cancelPeriodicUpdates(applicationContext, appWidgetId)
                WidgetSnapshotWorker.registerSingleFrameFetchToken(appWidgetId, fetchToken)
                WidgetViewportStore.setFetchingSingleFrame(applicationContext, appWidgetId, true)
                WidgetSnapshotWorker.publishWidgetUpdate(applicationContext, appWidgetId)
                WidgetSnapshotWorker.enqueueSingleLatestFrame(
                    context = applicationContext,
                    appWidgetId = appWidgetId,
                    keepPausedAfterLoad = true,
                    fetchToken = fetchToken,
                )
            }

            val resultIntent = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            setResult(RESULT_OK, resultIntent)
            finish()
        }
    }
}
