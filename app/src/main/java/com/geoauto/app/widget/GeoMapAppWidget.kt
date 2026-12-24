package com.geoauto.app.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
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
import androidx.glance.currentState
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
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.geoauto.app.R
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.ConcurrentHashMap

/**
 * Responsive Jetpack Glance radar widget:
 * - Compact 2x2 (110x110dp): Map snapshot + Header + LIVE/Offline pill only (zero action buttons).
 * - Medium 3x2 (180x110dp): Map snapshot + Header + single 48dp Sync action pill.
 * - Wide 4x2 / Expanded 4x4 (>=240dp width): Adds 4 equal-weight 48dp action buttons (Zoom Out, Zoom In, Recenter, Sync).
 */
internal val WIDGET_SYNC_NONCE_KEY = longPreferencesKey("widget_snapshot_sync_nonce")

/**
 * Deduplicates decoded snapshot bitmaps per widget instance so all four `SizeMode.Responsive`
 * compositions share one `Bitmap` reference in `RemoteViews.BitmapCache` and never re-decode
 * an unchanged PNG across size buckets.
 */
internal object WidgetDecodedBitmapCache {
    private data class Entry(
        val lastModifiedMs: Long,
        val lengthBytes: Long,
        val lastRenderedEpochMs: Long,
        val maxWidth: Int,
        val maxHeight: Int,
        val bitmap: Bitmap
    )

    private val entries = ConcurrentHashMap<Int, Entry>()
    private val locks = ConcurrentHashMap<Int, Any>()

    fun load(
        file: File,
        appWidgetId: Int,
        lastRenderedEpochMs: Long,
        widthPx: Int,
        heightPx: Int
    ): Bitmap? {
        if (!file.isFile) {
            entries.remove(appWidgetId)
            return null
        }
        val maxWidth = widthPx.coerceIn(256, 1280)
        val maxHeight = heightPx.coerceIn(256, 1280)
        val lock = locks.computeIfAbsent(appWidgetId) { Any() }
        synchronized(lock) {
            if (!file.isFile) {
                entries.remove(appWidgetId)
                return null
            }
            val lastModified = file.lastModified()
            val length = file.length()
            val existing = entries[appWidgetId]
            if (existing != null &&
                existing.lastModifiedMs == lastModified &&
                existing.lengthBytes == length &&
                existing.lastRenderedEpochMs == lastRenderedEpochMs &&
                existing.maxWidth == maxWidth &&
                existing.maxHeight == maxHeight &&
                !existing.bitmap.isRecycled
            ) {
                return existing.bitmap
            }
            val decoded = decodeWidgetSnapshotBitmap(file, maxWidth, maxHeight) ?: return null
            entries[appWidgetId] = Entry(
                lastModifiedMs = lastModified,
                lengthBytes = length,
                lastRenderedEpochMs = lastRenderedEpochMs,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                bitmap = decoded
            )
            return decoded
        }
    }

    fun invalidate(appWidgetId: Int) {
        entries.remove(appWidgetId)
        locks.remove(appWidgetId)
    }
}

internal fun decodeWidgetSnapshotBitmap(file: File, maxWidthPx: Int, maxHeightPx: Int): Bitmap? {
    if (!file.isFile) return null
    return runCatching {
        val maxWidth = maxWidthPx.coerceIn(256, 1280)
        val maxHeight = maxHeightPx.coerceIn(256, 1280)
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
}

class GeoMapAppWidget : GlanceAppWidget() {

    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override val sizeMode: SizeMode = SizeMode.Responsive(
        WidgetResponsiveSizeBucketsAdapter.SUPPORTED_SIZES
    )

    override suspend fun onDelete(context: Context, glanceId: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        WidgetSnapshotWorker.cancelWidget(context, appWidgetId)
        WidgetSnapshotRenderer.deleteWidget(context, appWidgetId)
    }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appContext = context.applicationContext
        val appWidgetId = GlanceAppWidgetManager(appContext).getAppWidgetId(id)
        val options = AppWidgetManager.getInstance(appContext).getAppWidgetOptions(appWidgetId)
        val resized = WidgetSnapshotRenderer.withWidgetState(appWidgetId) {
            WidgetSnapshotWorker.isInstalled(appContext, appWidgetId) && persistWidgetDimensions(appContext, appWidgetId, options)
        }
        val initialViewport = WidgetViewportStore.get(appContext, appWidgetId)
        val initialFile = WidgetViewportStore.frameFile(appContext, appWidgetId, createDir = false)
        val hasInitialFrame = withContext(Dispatchers.IO) { initialFile.isFile }
        val initialBitmap = withContext(Dispatchers.IO) {
            WidgetDecodedBitmapCache.load(
                file = initialFile,
                appWidgetId = appWidgetId,
                lastRenderedEpochMs = initialViewport.lastRenderedEpochMs,
                widthPx = initialViewport.widthPx,
                heightPx = initialViewport.heightPx
            )
        }
        if (resized || !hasInitialFrame) {
            WidgetSnapshotWorker.refreshNow(appContext, appWidgetId)
        }
        provideContent {
            val glancePrefs = currentState<Preferences>()
            val syncNonce = glancePrefs[WIDGET_SYNC_NONCE_KEY] ?: 0L
            val viewportFlow = remember(appWidgetId) {
                WidgetViewportStore.observe(appContext, appWidgetId)
            }
            val liveViewport by viewportFlow.collectAsState(initial = initialViewport)
            val liveBitmap by produceState(
                initialValue = initialBitmap,
                key1 = liveViewport.lastRenderedEpochMs,
                key2 = liveViewport.widthPx to liveViewport.heightPx,
                key3 = syncNonce
            ) {
                value = withContext(Dispatchers.IO) {
                    val file = WidgetViewportStore.frameFile(appContext, appWidgetId, createDir = false)
                    WidgetDecodedBitmapCache.load(
                        file = file,
                        appWidgetId = appWidgetId,
                        lastRenderedEpochMs = liveViewport.lastRenderedEpochMs,
                        widthPx = liveViewport.widthPx,
                        heightPx = liveViewport.heightPx
                    )
                }
            }
            WidgetMapContent(
                context = appContext,
                appWidgetId = appWidgetId,
                viewport = liveViewport,
                snapshotBitmap = liveBitmap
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
        WidgetSnapshotWorker.refreshAndAwaitBounded(context, appWidgetId, forceRefresh = true)
    }
}

class RecenterWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        val live = LiveGeoRepository.state.value
        val hasLocation = live.hasGpsFix || live.hasCachedLocation
        val fallback = if (!hasLocation) WidgetViewportStore.getAppFallbackCenter(context) else null
        val existing = WidgetViewportStore.get(context, appWidgetId)
        WidgetViewportStore.setFollowGps(
            context = context,
            enabled = true,
            currentLat = when {
                hasLocation -> live.latitude
                fallback != null -> fallback.first
                else -> existing.latitude
            },
            currentLon = when {
                hasLocation -> live.longitude
                fallback != null -> fallback.second
                else -> existing.longitude
            },
            appWidgetId = appWidgetId
        )
        WidgetSnapshotWorker.refreshAndAwaitBounded(context, appWidgetId)
    }
}

class ZoomInAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        WidgetViewportStore.adjustZoom(context, delta = 1, appWidgetId = appWidgetId)
        WidgetSnapshotWorker.refreshAndAwaitBounded(context, appWidgetId)
    }
}

class ZoomOutAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        WidgetViewportStore.adjustZoom(context, delta = -1, appWidgetId = appWidgetId)
        WidgetSnapshotWorker.refreshAndAwaitBounded(context, appWidgetId)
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
