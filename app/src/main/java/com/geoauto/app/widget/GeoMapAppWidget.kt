package com.geoauto.app.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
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
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.geoauto.app.R
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/**
 * Responsive Jetpack Glance radar widget:
 * - Compact 2x2 (110x110dp): Map snapshot + Header + LIVE/Offline pill only (zero action buttons).
 * - Medium 3x2 (180x110dp): Map snapshot + Header + single 48dp Sync action pill.
 * - Wide 4x2 / Expanded 4x4 (>=240dp width): Adds 4 equal-weight 48dp action buttons (Zoom Out, Zoom In, Recenter, Sync).
 */
class GeoMapAppWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(
        WidgetResponsiveSizeBucketsAdapter.SUPPORTED_SIZES
    )

    override suspend fun onDelete(context: Context, glanceId: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        WidgetSnapshotWorker.cancelWidget(context, appWidgetId)
        WidgetSnapshotRenderer.deleteWidget(context, appWidgetId)
    }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(appWidgetId)
        val resized = WidgetSnapshotRenderer.withWidgetState(appWidgetId) {
            WidgetSnapshotWorker.isInstalled(context, appWidgetId) && persistWidgetDimensions(context, appWidgetId, options)
        }
        if (resized) {
            WidgetSnapshotWorker.enqueueNow(context, appWidgetId)
        }
        val viewport = WidgetViewportStore.get(context, appWidgetId)
        val snapshotBitmap = withContext(Dispatchers.IO) {
            val file = WidgetViewportStore.frameFile(context, appWidgetId, createDir = false)
            if (file.isFile) {
                runCatching {
                    val maxWidth = viewport.widthPx.coerceIn(256, 1280)
                    val maxHeight = viewport.heightPx.coerceIn(256, 1280)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.absolutePath, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
                    var sample = 1
                    while (bounds.outWidth / (sample * 2) >= maxWidth ||
                        bounds.outHeight / (sample * 2) >= maxHeight
                    ) {
                        sample *= 2
                    }
                    BitmapFactory.decodeFile(
                        file.absolutePath,
                        BitmapFactory.Options().apply { inSampleSize = sample }
                    )
                }.getOrNull()
            } else {
                null
            }
        }
        provideContent {
            WidgetMapContent(
                context = context,
                appWidgetId = appWidgetId,
                viewport = viewport,
                snapshotBitmap = snapshotBitmap
            )
        }
    }
}

@Composable
private fun WidgetMapContent(
    context: Context,
    appWidgetId: Int,
    viewport: WidgetViewport,
    snapshotBitmap: android.graphics.Bitmap?
) {
    val size = LocalSize.current
    val layoutTier = WidgetResponsiveSizeBucketsAdapter.classify(size)
    val showWideControls = WidgetResponsiveSizeBucketsAdapter.showActionStrip(layoutTier)

    val openMapIntent = Intent(context, MainActivity::class.java).apply {
        putExtra("lat", viewport.latitude)
        putExtra("lon", viewport.longitude)
        putExtra("zoom", viewport.zoom.toDouble())
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }

    val statusLabel = formatWidgetDisplayStatusPill(
        offlineCached = viewport.offlineCached,
        lastUpdatedMs = viewport.lastUpdatedMs,
        clock = android.text.format.DateFormat.getTimeFormat(context)
    )
    val statusBackground = if (viewport.offlineCached) {
        Color(0xFFF59E0B)
    } else {
        Color(0xFF10B981)
    }

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(20.dp)
            .background(ColorProvider(Color(0xFF090F1A)))
            .clickable(actionStartActivity(openMapIntent))
            .semantics {
                contentDescription = "GeoSweep map widget, $statusLabel. Double tap to open GeoSweep."
            }
    ) {
        if (snapshotBitmap != null) {
            Image(
                provider = ImageProvider(snapshotBitmap),
                contentDescription = "GeoSweep live radar snapshot",
                contentScale = ContentScale.Crop,
                modifier = GlanceModifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(ColorProvider(Color(0xFF090F1A))),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (showWideControls) "Tap Sync to load radar" else "GeoSweep Radar",
                    style = TextStyle(
                        color = ColorProvider(Color(0xFF94A3B8)),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                )
            }
        }

        Column(
            modifier = GlanceModifier.fillMaxSize(),
            verticalAlignment = Alignment.Top
        ) {
            // Top Header Row
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .background(ColorProvider(Color(0xCC0F172A)))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    provider = ImageProvider(R.mipmap.ic_launcher_round),
                    contentDescription = null,
                    modifier = GlanceModifier
                        .width(16.dp)
                        .height(16.dp)
                )
                Spacer(modifier = GlanceModifier.width(6.dp))
                Text(
                    text = "GeoSweep",
                    maxLines = 1,
                    style = TextStyle(
                        color = ColorProvider(Color(0xFFF8FAFC)),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
                Spacer(modifier = GlanceModifier.defaultWeight())
                Box(
                    modifier = GlanceModifier
                        .cornerRadius(999.dp)
                        .background(ColorProvider(statusBackground))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = statusLabel,
                        maxLines = 1,
                        style = TextStyle(
                            color = ColorProvider(Color(0xFF090F1A)),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
            }

            Spacer(modifier = GlanceModifier.defaultWeight())

            if (viewport.offlineCached && !showWideControls) {
                Box(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Box(
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .cornerRadius(10.dp)
                            .background(ColorProvider(Color(0xCC090F1A)))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "Some map data is unavailable",
                            maxLines = 2,
                            style = TextStyle(
                                color = ColorProvider(Color(0xFFF59E0B)),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        )
                    }
                }
            }

            if (showWideControls) {
                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WidgetActionPill(
                        label = "−",
                        action = actionRunCallback<ZoomOutAction>(),
                        accessibleLabel = "Zoom out widget map",
                        modifier = GlanceModifier.defaultWeight(),
                        fontSize = 15.sp
                    )
                    Spacer(modifier = GlanceModifier.width(6.dp))
                    WidgetActionPill(
                        label = "+",
                        action = actionRunCallback<ZoomInAction>(),
                        accessibleLabel = "Zoom in widget map",
                        modifier = GlanceModifier.defaultWeight(),
                        fontSize = 15.sp
                    )
                    Spacer(modifier = GlanceModifier.width(6.dp))
                    WidgetActionPill(
                        label = "GPS",
                        action = actionRunCallback<RecenterWidgetAction>(),
                        accessibleLabel = "Recenter widget map on GPS location",
                        modifier = GlanceModifier.defaultWeight()
                    )
                    Spacer(modifier = GlanceModifier.width(6.dp))
                    WidgetActionPill(
                        label = "Sync",
                        action = actionRunCallback<RefreshWidgetMapAction>(),
                        accessibleLabel = "Refresh widget map snapshot",
                        modifier = GlanceModifier.defaultWeight()
                    )
                }
            } else if (layoutTier == WidgetLayoutTier.MEDIUM_3X2) {
                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WidgetActionPill(
                        label = "Sync",
                        action = actionRunCallback<RefreshWidgetMapAction>(),
                        accessibleLabel = "Refresh widget map snapshot",
                        modifier = GlanceModifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun WidgetActionPill(
    label: String,
    action: Action,
    accessibleLabel: String,
    modifier: GlanceModifier,
    fontSize: TextUnit = 12.sp
) {
    Box(
        modifier = modifier
            .height(48.dp)
            .cornerRadius(12.dp)
            .background(ColorProvider(Color(0xD91E293B)))
            .clickable(action)
            .semantics { contentDescription = accessibleLabel },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            maxLines = 1,
            style = TextStyle(
                color = ColorProvider(Color(0xFFF8FAFC)),
                fontSize = fontSize,
                fontWeight = FontWeight.Medium
            )
        )
    }
}

internal fun formatWidgetDisplayStatusPill(offlineCached: Boolean, lastUpdatedMs: Long, clock: DateFormat): String {
    val timeText = if (lastUpdatedMs > 0L) {
        clock.format(Date(lastUpdatedMs))
    } else {
        null
    }
    return if (offlineCached) {
        if (timeText != null) "Offline - $timeText" else "Offline - Cached"
    } else {
        if (timeText != null) "LIVE $timeText" else "LIVE"
    }
}

class RefreshWidgetMapAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        WidgetSnapshotWorker.enqueueNow(context, appWidgetId)
    }
}

class RecenterWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        val live = LiveGeoRepository.state.value
        val hasLocation = live.hasGpsFix || live.hasCachedLocation
        val existing = WidgetViewportStore.get(context, appWidgetId)
        WidgetViewportStore.setFollowGps(
            context = context,
            enabled = true,
            currentLat = if (hasLocation) live.latitude else existing.latitude,
            currentLon = if (hasLocation) live.longitude else existing.longitude,
            appWidgetId = appWidgetId
        )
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
