package com.geoauto.app.widget

import android.content.Context
import android.content.Intent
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
import androidx.glance.appwidget.Button
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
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
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.ui.MainActivity
import java.io.File

class GeoMapAppWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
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
}

@Composable
private fun WidgetMapContent(context: Context, viewport: WidgetViewport) {
    val size = LocalSize.current
    val state = LiveGeoRepository.state.value
    val isCompact = size.height < 210.dp || size.width < 230.dp
    val snapshotFile = File(context.cacheDir, "widget_map_frame.png")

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
            .clickable(actionStartActivity(openMapIntent))
    ) {
        if (snapshotFile.exists()) {
            Image(
                provider = ImageProvider(snapshotFile),
                contentDescription = "Real-time geospatial map",
                contentScale = ContentScale.Crop,
                modifier = GlanceModifier.fillMaxSize()
            )
        }

        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .padding(8.dp),
            verticalArrangement = androidx.glance.layout.Arrangement.SpaceBetween
        ) {
            // Top Telemetry & Coordinate Header
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .background(GlanceTheme.colors.surfaceVariant)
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

            // Bottom Interactive Action Controls
            Column(modifier = GlanceModifier.fillMaxWidth()) {
                if (!isCompact) {
                    Row(
                        modifier = GlanceModifier.fillMaxWidth().padding(bottom = 4.dp),
                        horizontalArrangement = androidx.glance.layout.Arrangement.spacedBy(4.dp)
                    ) {
                        Button(text = "N", onClick = actionRunCallback<PanNorthAction>())
                        Button(text = "S", onClick = actionRunCallback<PanSouthAction>())
                        Button(text = "W", onClick = actionRunCallback<PanWestAction>())
                        Button(text = "E", onClick = actionRunCallback<PanEastAction>())
                        Button(text = "+", onClick = actionRunCallback<ZoomInAction>())
                        Button(text = "-", onClick = actionRunCallback<ZoomOutAction>())
                    }
                }
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    horizontalArrangement = androidx.glance.layout.Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        text = "Identify",
                        onClick = actionRunCallback<IdentifyWidgetLocationAction>()
                    )
                    Button(
                        text = "Refresh",
                        onClick = actionRunCallback<RefreshWidgetMapAction>()
                    )
                    if (!isCompact) {
                        Button(
                            text = if (viewport.followGps) "GPS: ON" else "GPS: OFF",
                            onClick = actionRunCallback<ToggleFollowGpsAction>()
                        )
                    }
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
