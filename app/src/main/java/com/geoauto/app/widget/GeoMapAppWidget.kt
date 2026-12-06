package com.geoauto.app.widget

import android.content.Context
import android.content.Intent
import android.appwidget.AppWidgetManager
import android.os.Bundle
import android.graphics.BitmapFactory
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.remember
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import androidx.glance.appwidget.cornerRadius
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
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.ui.MainActivity
import java.io.File
import java.util.Locale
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
            GlanceTheme(colors = GeoSweepWidgetTheme.colorProviders) {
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
            .background(GlanceTheme.colors.background)
            .cornerRadius(16.dp)
    ) {
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .padding(8.dp)
        ) {
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .background(GlanceTheme.colors.surfaceVariant)
                    .cornerRadius(10.dp)
                    .clickable(actionStartActivity(openMapIntent))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "GeoSweep",
                    style = TextStyle(
                        color = GlanceTheme.colors.primary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                )
                Spacer(modifier = GlanceModifier.width(6.dp))
                Text(
                    text = "%.4f, %.4f · z%d".format(
                        Locale.US,
                        viewport.latitude,
                        viewport.longitude,
                        viewport.zoom
                    ),
                    maxLines = 1,
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 11.sp
                    )
                )
                if (!isCompact && state.lastIdentifySummary.isNotBlank()) {
                    Spacer(modifier = GlanceModifier.width(6.dp))
                    Text(
                        text = state.lastIdentifySummary,
                        maxLines = 1,
                        modifier = GlanceModifier.defaultWeight(),
                        style = TextStyle(
                            color = GlanceTheme.colors.primary,
                            fontSize = 11.sp
                        )
                    )
                }
            }

            Spacer(modifier = GlanceModifier.height(6.dp))

            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .defaultWeight()
                    .background(GlanceTheme.colors.surface)
                    .cornerRadius(10.dp)
                    .clickable(actionStartActivity(openMapIntent)),
                contentAlignment = Alignment.Center
            ) {
                if (snapshotBitmap != null) {
                    Image(
                        provider = ImageProvider(snapshotBitmap),
                        contentDescription = "Real-time geospatial map",
                        contentScale = ContentScale.Crop,
                        modifier = GlanceModifier.fillMaxSize()
                    )
                } else {
                    Text(
                        text = "Tap Refresh to load map",
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurfaceVariant,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    )
                }
            }

            Spacer(modifier = GlanceModifier.height(6.dp))

            Column(modifier = GlanceModifier.fillMaxWidth()) {
                if (!isCompact) {
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledButton(text = "N", onClick = actionRunCallback<PanNorthAction>(), modifier = GlanceModifier.defaultWeight().height(36.dp))
                        Spacer(modifier = GlanceModifier.width(6.dp))
                        FilledButton(text = "S", onClick = actionRunCallback<PanSouthAction>(), modifier = GlanceModifier.defaultWeight().height(36.dp))
                        Spacer(modifier = GlanceModifier.width(6.dp))
                        FilledButton(text = "W", onClick = actionRunCallback<PanWestAction>(), modifier = GlanceModifier.defaultWeight().height(36.dp))
                        Spacer(modifier = GlanceModifier.width(6.dp))
                        FilledButton(text = "E", onClick = actionRunCallback<PanEastAction>(), modifier = GlanceModifier.defaultWeight().height(36.dp))
                    }
                    Spacer(modifier = GlanceModifier.height(4.dp))
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledButton(text = "+", onClick = actionRunCallback<ZoomInAction>(), modifier = GlanceModifier.defaultWeight().height(36.dp))
                        Spacer(modifier = GlanceModifier.width(6.dp))
                        FilledButton(text = "-", onClick = actionRunCallback<ZoomOutAction>(), modifier = GlanceModifier.defaultWeight().height(36.dp))
                        Spacer(modifier = GlanceModifier.width(6.dp))
                        FilledButton(
                            text = if (viewport.followGps) "GPS: ON" else "GPS: OFF",
                            onClick = actionRunCallback<ToggleFollowGpsAction>(),
                            modifier = GlanceModifier.defaultWeight().height(36.dp)
                        )
                    }
                    Spacer(modifier = GlanceModifier.height(4.dp))
                }
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val actionHeight = if (isCompact) 36.dp else 38.dp
                    FilledButton(
                        text = "Identify",
                        onClick = actionRunCallback<IdentifyWidgetLocationAction>(),
                        modifier = GlanceModifier.defaultWeight().height(actionHeight)
                    )
                    Spacer(modifier = GlanceModifier.width(6.dp))
                    FilledButton(
                        text = "Refresh",
                        onClick = actionRunCallback<RefreshWidgetMapAction>(),
                        modifier = GlanceModifier.defaultWeight().height(actionHeight)
                    )
                }
            }
        }
    }
}

private object GeoSweepWidgetTheme {
    private val SweepNavy950 = Color(0xFF090F1A)
    private val SweepSlate900 = Color(0xFF0F172A)
    private val SweepSlate800 = Color(0xFF1E293B)
    private val SweepCyan400 = Color(0xFF38BDF8)
    private val SweepBlue600 = Color(0xFF0284C7)

    private val DayBackground = Color(0xFFF1F5F9)
    private val DaySurface = Color(0xFFF8FAFC)
    private val DaySurfaceVariant = Color(0xFFE2E8F0)
    private val DayPrimary = Color(0xFF0284C7)

    private val lightColors = lightColorScheme(
        primary = DayPrimary,
        onPrimary = Color.White,
        primaryContainer = Color(0xFFE0F2FE),
        onPrimaryContainer = Color(0xFF082F49),
        secondary = SweepBlue600,
        onSecondary = Color.White,
        secondaryContainer = DaySurfaceVariant,
        onSecondaryContainer = Color(0xFF0F172A),
        background = DayBackground,
        onBackground = Color(0xFF0F172A),
        surface = DaySurface,
        onSurface = Color(0xFF0F172A),
        surfaceVariant = DaySurfaceVariant,
        onSurfaceVariant = Color(0xFF334155),
        outline = Color(0xFFCBD5E1)
    )

    private val darkColors = darkColorScheme(
        primary = SweepCyan400,
        onPrimary = Color(0xFF062033),
        primaryContainer = SweepBlue600,
        onPrimaryContainer = Color.White,
        secondary = SweepBlue600,
        onSecondary = Color.White,
        secondaryContainer = SweepSlate800,
        onSecondaryContainer = Color(0xFFF1F5F9),
        background = SweepNavy950,
        onBackground = Color(0xFFF1F5F9),
        surface = SweepSlate900,
        onSurface = Color(0xFFF1F5F9),
        surfaceVariant = SweepSlate800,
        onSurfaceVariant = Color(0xFFCBD5E1),
        outline = Color(0xFF334155)
    )

    val colorProviders by lazy {
        ColorProviders(
            light = lightColors,
            dark = darkColors
        )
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
