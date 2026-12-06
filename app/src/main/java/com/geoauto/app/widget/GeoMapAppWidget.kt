package com.geoauto.app.widget

import android.content.Context
import android.content.Intent
import android.appwidget.AppWidgetManager
import android.os.Bundle
import android.graphics.BitmapFactory
import androidx.compose.runtime.remember
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.components.FilledButton
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.ui.MainActivity
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class GeoMapAppWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(appWidgetId)
        if (persistWidgetDimensions(context, options)) {
            WidgetSnapshotWorker.enqueueNow(context)
        }
        val viewport = WidgetViewportStore.get(context)
        provideContent {
            GlanceTheme {
                WidgetMapContent(context = context, viewport = viewport)
            }
        }
    }
}

class GeoMapAppWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = GeoMapAppWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetSnapshotWorker.schedulePeriodic(context)
        WidgetSnapshotWorker.enqueueNow(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                persistWidgetDimensions(context, newOptions)
                WidgetSnapshotWorker.enqueueNow(context)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

@Composable
private fun WidgetMapContent(context: Context, viewport: WidgetViewport) {
    val size = LocalSize.current
    val state = LiveGeoRepository.state.value
    val isCompact = size.height < 210.dp || size.width < 230.dp
    val snapshotFile = File(context.cacheDir, "widget_map_frame.png")
    val snapshotLastModified = snapshotFile.lastModified()
    val snapshotBitmap = remember(snapshotLastModified, viewport.lastRenderedEpochMs) {
        if (snapshotFile.exists()) BitmapFactory.decodeFile(snapshotFile.absolutePath) else null
    }

    val openMapIntent = Intent(context, MainActivity::class.java).apply {
        putExtra("lat", viewport.latitude)
        putExtra("lon", viewport.longitude)
        putExtra("zoom", viewport.zoom.toDouble())
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.surface)
    ) {
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .padding(8.dp),
        ) {
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .background(GlanceTheme.colors.surfaceVariant)
                    .clickable(actionStartActivity(openMapIntent))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "%.4f, %.4f (z%d)".format(viewport.latitude, viewport.longitude, viewport.zoom),
                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant)
                )
                if (!isCompact) {
                    Spacer(modifier = GlanceModifier.width(8.dp))
                    Text(
                        text = state.lastIdentifySummary,
                        maxLines = 1,
                        style = TextStyle(color = GlanceTheme.colors.primary)
                    )
                }
            }

            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .defaultWeight()
                    .clickable(actionStartActivity(openMapIntent))
            ) {
                if (snapshotBitmap != null) {
                    Image(
                        provider = ImageProvider(snapshotBitmap),
                        contentDescription = "Real-time geospatial map",
                        contentScale = ContentScale.Crop,
                        modifier = GlanceModifier.fillMaxSize()
                    )
                }
            }

            Spacer(modifier = GlanceModifier.height(8.dp))

            Column(modifier = GlanceModifier.fillMaxWidth()) {
                if (!isCompact) {
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledButton(text = "N", onClick = actionRunCallback<PanNorthAction>(), modifier = GlanceModifier.defaultWeight().height(48.dp))
                        Spacer(modifier = GlanceModifier.width(6.dp))
                        FilledButton(text = "S", onClick = actionRunCallback<PanSouthAction>(), modifier = GlanceModifier.defaultWeight().height(48.dp))
                        Spacer(modifier = GlanceModifier.width(6.dp))
                        FilledButton(text = "W", onClick = actionRunCallback<PanWestAction>(), modifier = GlanceModifier.defaultWeight().height(48.dp))
                        Spacer(modifier = GlanceModifier.width(6.dp))
                        FilledButton(text = "E", onClick = actionRunCallback<PanEastAction>(), modifier = GlanceModifier.defaultWeight().height(48.dp))
                    }
                    Spacer(modifier = GlanceModifier.height(6.dp))
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledButton(text = "+", onClick = actionRunCallback<ZoomInAction>(), modifier = GlanceModifier.defaultWeight().height(48.dp))
                        Spacer(modifier = GlanceModifier.width(6.dp))
                        FilledButton(text = "-", onClick = actionRunCallback<ZoomOutAction>(), modifier = GlanceModifier.defaultWeight().height(48.dp))
                        Spacer(modifier = GlanceModifier.width(6.dp))
                        FilledButton(
                            text = if (viewport.followGps) "GPS: ON" else "GPS: OFF",
                            onClick = actionRunCallback<ToggleFollowGpsAction>(),
                            modifier = GlanceModifier.defaultWeight().height(48.dp)
                        )
                    }
                    Spacer(modifier = GlanceModifier.height(6.dp))
                }
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledButton(
                        text = "Identify",
                        onClick = actionRunCallback<IdentifyWidgetLocationAction>(),
                        modifier = GlanceModifier.defaultWeight().height(48.dp)
                    )
                    Spacer(modifier = GlanceModifier.width(8.dp))
                    FilledButton(
                        text = "Refresh",
                        onClick = actionRunCallback<RefreshWidgetMapAction>(),
                        modifier = GlanceModifier.defaultWeight().height(48.dp)
                    )
                }
            }
        }
    }
}

class IdentifyWidgetLocationAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val vp = WidgetViewportStore.get(context)
        LiveGeoRepository.identifyAt(vp.longitude, vp.latitude)
        GeoMapAppWidget().update(context, glanceId)
    }
}

class RefreshWidgetMapAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetSnapshotWorker.enqueueNow(context)
    }
}

class ToggleFollowGpsAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val vp = WidgetViewportStore.get(context)
        val live = LiveGeoRepository.state.value
        WidgetViewportStore.setFollowGps(context, !vp.followGps, live.latitude, live.longitude)
        WidgetSnapshotWorker.enqueueNow(context)
    }
}

class PanNorthAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetViewportStore.panByFraction(context, dLatFactor = 0.35, dLonFactor = 0.0)
        WidgetSnapshotWorker.enqueueNow(context)
    }
}

class PanSouthAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetViewportStore.panByFraction(context, dLatFactor = -0.35, dLonFactor = 0.0)
        WidgetSnapshotWorker.enqueueNow(context)
    }
}

class PanEastAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetViewportStore.panByFraction(context, dLatFactor = 0.0, dLonFactor = 0.35)
        WidgetSnapshotWorker.enqueueNow(context)
    }
}

class PanWestAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetViewportStore.panByFraction(context, dLatFactor = 0.0, dLonFactor = -0.35)
        WidgetSnapshotWorker.enqueueNow(context)
    }
}

class ZoomInAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetViewportStore.adjustZoom(context, delta = 1)
        WidgetSnapshotWorker.enqueueNow(context)
    }
}

class ZoomOutAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetViewportStore.adjustZoom(context, delta = -1)
        WidgetSnapshotWorker.enqueueNow(context)
    }
}

private suspend fun persistWidgetDimensions(context: Context, options: Bundle): Boolean {
    val density = context.resources.displayMetrics.density
    val widthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH).takeIf { it > 0 }
        ?: options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)
    val heightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 }
        ?: options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 180)
    val (widthPx, heightPx) = widgetDimensionsFromDp(widthDp, heightDp, density)
    return WidgetViewportStore.updateDimensions(context, widthPx, heightPx)
}

internal fun widgetDimensionsFromDp(widthDp: Int, heightDp: Int, density: Float): Pair<Int, Int> =
    ((widthDp * density).toInt()) to ((heightDp * density).toInt())
