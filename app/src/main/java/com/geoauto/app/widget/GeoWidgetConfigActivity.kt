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
