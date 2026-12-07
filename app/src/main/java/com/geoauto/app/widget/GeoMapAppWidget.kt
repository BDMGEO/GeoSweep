package com.geoauto.app.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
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
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.ui.MainActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class GeoMapAppWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(
            DpSize(180.dp, 110.dp),
            DpSize(250.dp, 110.dp),
            DpSize(250.dp, 220.dp)
        )
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(appWidgetId)
        if (persistWidgetDimensions(context, appWidgetId, options)) {
            WidgetSnapshotWorker.enqueueNow(context, appWidgetId)
        }
        val viewport = WidgetViewportStore.get(context, appWidgetId)
        provideContent {
            GlanceTheme(colors = GeoSweepWidgetTheme.colorProviders) {
                WidgetMapContent(
                    context = context,
                    appWidgetId = appWidgetId,
                    viewport = viewport
                )
            }
        }
    }
}

@Composable
private fun WidgetMapContent(
    context: Context,
    appWidgetId: Int,
    viewport: WidgetViewport
) {
    val size = LocalSize.current
    val state = LiveGeoRepository.state.value
    val isCompact = size.width < 240.dp
    val isLarge = size.width >= 240.dp && size.height >= 200.dp
    val snapshotFile = WidgetViewportStore.frameFile(context, appWidgetId)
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

    val statusLabel = formatWidgetStatusPill(
        offlineCached = viewport.offlineCached,
        lastUpdatedMs = viewport.lastUpdatedMs
    )
    val statusBackground = if (viewport.offlineCached) {
        GeoSweepWidgetTheme.StatusAmberContainer
    } else {
        GeoSweepWidgetTheme.StatusLiveGreenContainer
    }
    val statusTextColor = if (viewport.offlineCached) {
        GeoSweepWidgetTheme.StatusAmberText
    } else {
        GeoSweepWidgetTheme.StatusLiveGreen
    }

    if (isCompact) {
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(GlanceTheme.colors.background)
                .cornerRadius(16.dp)
                .clickable(actionStartActivity(openMapIntent))
                .semantics {
                    contentDescription = "GeoSweep map widget, $statusLabel. Double tap to open GeoSweep."
                }
        ) {
            if (snapshotBitmap != null) {
                Image(
                    provider = ImageProvider(snapshotBitmap),
                    contentDescription = "Real-time geospatial map",
                    contentScale = ContentScale.Crop,
                    modifier = GlanceModifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .background(GlanceTheme.colors.surface),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "GeoSweep",
                        style = TextStyle(
                            color = GlanceTheme.colors.primary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    )
                }
            }

            Box(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .padding(8.dp),
                contentAlignment = Alignment.TopStart
            ) {
                WidgetStatusBadge(
                    label = statusLabel,
                    backgroundColor = statusBackground,
                    textColor = statusTextColor
                )
            }
        }
        return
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
                .padding(6.dp)
        ) {
            if (isLarge) {
                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .background(GlanceTheme.colors.surfaceVariant)
                        .cornerRadius(10.dp)
                        .clickable(actionStartActivity(openMapIntent))
                        .semantics {
                            contentDescription = "Open GeoSweep at %.4f, %.4f".format(
                                Locale.US,
                                viewport.latitude,
                                viewport.longitude
                            )
                        }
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
                    WidgetStatusBadge(
                        label = statusLabel,
                        backgroundColor = statusBackground,
                        textColor = statusTextColor
                    )
                    Spacer(modifier = GlanceModifier.width(6.dp))
                    Text(
                        text = if (state.lastIdentifySummary.isNotBlank()) {
                            state.lastIdentifySummary
                        } else {
                            "%.4f, %.4f · z%d".format(
                                Locale.US,
                                viewport.latitude,
                                viewport.longitude,
                                viewport.zoom
                            )
                        },
                        maxLines = 1,
                        modifier = GlanceModifier.defaultWeight(),
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurfaceVariant,
                            fontSize = 11.sp
                        )
                    )
                }
                Spacer(modifier = GlanceModifier.height(4.dp))
            }

            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .defaultWeight()
                    .background(GlanceTheme.colors.surface)
                    .cornerRadius(10.dp)
                    .clickable(actionStartActivity(openMapIntent))
                    .semantics {
                        contentDescription = "Open GeoSweep map at current widget location"
                    },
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

                if (!isLarge) {
                    Box(
                        modifier = GlanceModifier
                            .fillMaxSize()
                            .padding(6.dp),
                        contentAlignment = Alignment.TopStart
                    ) {
                        WidgetStatusBadge(
                            label = statusLabel,
                            backgroundColor = statusBackground,
                            textColor = statusTextColor
                        )
                    }
                }
            }

            Spacer(modifier = GlanceModifier.height(4.dp))

            if (isLarge) {
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledButton(
                        text = "N",
                        onClick = actionRunCallback<PanNorthAction>(),
                        modifier = GlanceModifier
                            .defaultWeight()
                            .height(48.dp)
                            .semantics { contentDescription = "Pan map north" }
                    )
                    Spacer(modifier = GlanceModifier.width(4.dp))
                    FilledButton(
                        text = "S",
                        onClick = actionRunCallback<PanSouthAction>(),
                        modifier = GlanceModifier
                            .defaultWeight()
                            .height(48.dp)
                            .semantics { contentDescription = "Pan map south" }
                    )
                    Spacer(modifier = GlanceModifier.width(4.dp))
                    FilledButton(
                        text = "W",
                        onClick = actionRunCallback<PanWestAction>(),
                        modifier = GlanceModifier
                            .defaultWeight()
                            .height(48.dp)
                            .semantics { contentDescription = "Pan map west" }
                    )
                    Spacer(modifier = GlanceModifier.width(4.dp))
                    FilledButton(
                        text = "E",
                        onClick = actionRunCallback<PanEastAction>(),
                        modifier = GlanceModifier
                            .defaultWeight()
                            .height(48.dp)
                            .semantics { contentDescription = "Pan map east" }
                    )
                }
                Spacer(modifier = GlanceModifier.height(4.dp))
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledButton(
                        text = "+",
                        onClick = actionRunCallback<ZoomInAction>(),
                        modifier = GlanceModifier
                            .defaultWeight()
                            .height(48.dp)
                            .semantics { contentDescription = "Zoom in map" }
                    )
                    Spacer(modifier = GlanceModifier.width(4.dp))
                    FilledButton(
                        text = "-",
                        onClick = actionRunCallback<ZoomOutAction>(),
                        modifier = GlanceModifier
                            .defaultWeight()
                            .height(48.dp)
                            .semantics { contentDescription = "Zoom out map" }
                    )
                    Spacer(modifier = GlanceModifier.width(4.dp))
                    FilledButton(
                        text = if (viewport.followGps) "GPS: ON" else "GPS: OFF",
                        onClick = actionRunCallback<ToggleFollowGpsAction>(),
                        modifier = GlanceModifier
                            .defaultWeight()
                            .height(48.dp)
                            .semantics {
                                contentDescription = if (viewport.followGps) {
                                    "Disable GPS auto-follow"
                                } else {
                                    "Enable GPS auto-follow"
                                }
                            }
                    )
                }
                Spacer(modifier = GlanceModifier.height(4.dp))
            }

            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledButton(
                    text = "Identify",
                    onClick = actionRunCallback<IdentifyWidgetLocationAction>(),
                    modifier = GlanceModifier
                        .defaultWeight()
                        .height(48.dp)
                        .semantics { contentDescription = "Identify environmental telemetry at widget center" }
                )
                Spacer(modifier = GlanceModifier.width(6.dp))
                FilledButton(
                    text = "Refresh",
                    onClick = actionRunCallback<RefreshWidgetMapAction>(),
                    modifier = GlanceModifier
                        .defaultWeight()
                        .height(48.dp)
                        .semantics { contentDescription = "Refresh widget map snapshot" }
                )
            }
        }
    }
}

@Composable
private fun WidgetStatusBadge(
    label: String,
    backgroundColor: Color,
    textColor: Color
) {
    Box(
        modifier = GlanceModifier
            .background(backgroundColor)
            .cornerRadius(8.dp)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            maxLines = 1,
            style = TextStyle(
                color = GlanceTheme.colors.onSurface,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        )
    }
}

internal fun formatWidgetStatusPill(offlineCached: Boolean, lastUpdatedMs: Long): String {
    if (!offlineCached) return "LIVE"
    if (lastUpdatedMs <= 0L) return "Offline • Cached"
    val timeText = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(lastUpdatedMs))
    return "Offline • Cached $timeText"
}

private object GeoSweepWidgetTheme {
    private val SweepNavy950 = Color(0xFF090F1A)
    private val SweepSlate900 = Color(0xFF0F172A)
    private val SweepSlate800 = Color(0xFF1E293B)
    private val SweepCyan400 = Color(0xFF38BDF8)
    private val SweepBlue600 = Color(0xFF0284C7)

    val StatusLiveGreen = Color(0xFF10B981)
    val StatusLiveGreenContainer = Color(0xCC064E3B)
    val StatusAmberText = Color(0xFFF59E0B)
    val StatusAmberContainer = Color(0xCC78350F)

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
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        val vp = WidgetViewportStore.get(context, appWidgetId)
        LiveGeoRepository.identifyAt(vp.longitude, vp.latitude)
        GeoMapAppWidget().update(context, glanceId)
    }
}

class RefreshWidgetMapAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        WidgetSnapshotWorker.enqueueNow(context, appWidgetId)
    }
}

class ToggleFollowGpsAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        val vp = WidgetViewportStore.get(context, appWidgetId)
        val live = LiveGeoRepository.state.value
        WidgetViewportStore.setFollowGps(
            context = context,
            enabled = !vp.followGps,
            currentLat = live.latitude,
            currentLon = live.longitude,
            appWidgetId = appWidgetId
        )
        WidgetSnapshotWorker.enqueueNow(context, appWidgetId)
    }
}

class PanNorthAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        WidgetViewportStore.panByFraction(context, dLatFactor = 0.35, dLonFactor = 0.0, appWidgetId = appWidgetId)
        WidgetSnapshotWorker.enqueueNow(context, appWidgetId)
    }
}

class PanSouthAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        WidgetViewportStore.panByFraction(context, dLatFactor = -0.35, dLonFactor = 0.0, appWidgetId = appWidgetId)
        WidgetSnapshotWorker.enqueueNow(context, appWidgetId)
    }
}

class PanEastAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        WidgetViewportStore.panByFraction(context, dLatFactor = 0.0, dLonFactor = 0.35, appWidgetId = appWidgetId)
        WidgetSnapshotWorker.enqueueNow(context, appWidgetId)
    }
}

class PanWestAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        WidgetViewportStore.panByFraction(context, dLatFactor = 0.0, dLonFactor = -0.35, appWidgetId = appWidgetId)
        WidgetSnapshotWorker.enqueueNow(context, appWidgetId)
    }
}

class ZoomInAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        WidgetViewportStore.adjustZoom(context, delta = 1, appWidgetId = appWidgetId)
        WidgetSnapshotWorker.enqueueNow(context, appWidgetId)
    }
}

class ZoomOutAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        WidgetViewportStore.adjustZoom(context, delta = -1, appWidgetId = appWidgetId)
        WidgetSnapshotWorker.enqueueNow(context, appWidgetId)
    }
}

internal suspend fun persistWidgetDimensions(
    context: Context,
    appWidgetId: Int,
    options: Bundle
): Boolean {
    val density = context.resources.displayMetrics.density
    val widthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH).takeIf { it > 0 }
        ?: options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)
    val heightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 }
        ?: options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 180)
    val (widthPx, heightPx) = widgetDimensionsFromDp(widthDp, heightDp, density)
    return WidgetViewportStore.updateDimensions(context, widthPx, heightPx, appWidgetId)
}

internal fun widgetDimensionsFromDp(widthDp: Int, heightDp: Int, density: Float): Pair<Int, Int> =
    ((widthDp * density).toInt()) to ((heightDp * density).toInt())
