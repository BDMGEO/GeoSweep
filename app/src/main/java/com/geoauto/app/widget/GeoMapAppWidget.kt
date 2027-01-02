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
import com.geoauto.app.networking.SharedOkHttpFactory
import com.geoauto.app.temporal.StaleDataPolicy
import com.geoauto.app.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.time.Instant
import java.util.Date
import java.util.concurrent.ConcurrentHashMap

/**
 * Refined Jetpack Glance radar widget:
 * - Full-bleed radar canvas with top ribbon only (bottom control bar removed across all sizes).
 * - Tapping the map body deep-links into MainActivity centered on this widget's viewport.
 * - Tapping the top-right status pill pauses LIVE polling or fetches only the single latest frame.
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
        val lock = locks.computeIfAbsent(appWidgetId) { Any() }
        synchronized(lock) {
            entries.remove(appWidgetId)
        }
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
        val serverClockOffsetMs = SharedOkHttpFactory.serverClockOffsetMs()
        val isInitialFrameStale = initialViewport.feedMode == WidgetFeedMode.LIVE &&
            initialViewport.lastUpdatedMs > 0L &&
            StaleDataPolicy.isStale(
                dataTimestamp = Instant.ofEpochMilli(initialViewport.lastUpdatedMs),
                deviceNow = Instant.now(),
                serverClockOffsetMs = serverClockOffsetMs,
            )
        if ((resized || !hasInitialFrame || isInitialFrameStale) &&
            initialViewport.feedMode != WidgetFeedMode.PAUSED
        ) {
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
@Suppress("FunctionNaming", "LongMethod")
internal fun WidgetMapContent(
    context: Context,
    appWidgetId: Int,
    viewport: WidgetViewport,
    snapshotBitmap: android.graphics.Bitmap?
) {
    val openMapIntent = remember(context, viewport.latitude, viewport.longitude, viewport.zoom) {
        Intent(context, MainActivity::class.java).apply {
            putExtra("lat", viewport.latitude)
            putExtra("lon", viewport.longitude)
            putExtra("zoom", viewport.zoom.toDouble())
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
    }

    val clock = remember(context) {
        android.text.format.DateFormat.getTimeFormat(context)
    }
    val (pillBg, pillTextColor, pillLabel) = resolveStatusPillVisuals(
        feedMode = viewport.feedMode,
        offlineCached = viewport.offlineCached,
        isFetchingSingleFrame = viewport.isFetchingSingleFrame,
        lastUpdatedMs = viewport.lastUpdatedMs,
        clock = clock,
        deviceNowMs = System.currentTimeMillis(),
        serverClockOffsetMs = SharedOkHttpFactory.serverClockOffsetMs(),
    )
    val pillHint = when {
        viewport.isFetchingSingleFrame -> "Loading latest radar image."
        viewport.feedMode == WidgetFeedMode.LIVE -> "Double tap to pause background updates."
        else -> "Double tap to fetch latest radar image."
    }

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(20.dp)
            .background(ColorProvider(Color(0xFF090F1A)))
            .clickable(actionStartActivity(openMapIntent))
            .semantics {
                contentDescription = "GeoSweep map widget, $pillLabel. Double tap to open GeoSweep."
            }
    ) {
        if (snapshotBitmap != null) {
            Image(
                provider = ImageProvider(snapshotBitmap),
                contentDescription = "GeoSweep radar snapshot",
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
                    text = if (viewport.feedMode == WidgetFeedMode.PAUSED) {
                        "Tap pill to load radar"
                    } else {
                        "GeoSweep Radar"
                    },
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
            // Top Header Row (interactive status pill only; bottom control bar removed)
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
                        .background(ColorProvider(pillBg))
                        .clickable(actionRunCallback<ToggleWidgetStatusAction>())
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .semantics { contentDescription = "$pillLabel. $pillHint" }
                ) {
                    Text(
                        text = pillLabel,
                        maxLines = 1,
                        style = TextStyle(
                            color = ColorProvider(pillTextColor),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
            }
        }
    }
}

internal fun resolveStatusPillVisuals(
    feedMode: WidgetFeedMode,
    offlineCached: Boolean,
    isFetchingSingleFrame: Boolean,
    lastUpdatedMs: Long,
    clock: DateFormat,
    deviceNowMs: Long = lastUpdatedMs,
    serverClockOffsetMs: Long = 0L,
): Triple<Color, Color, String> {
    val timeText = if (lastUpdatedMs > 0L) clock.format(Date(lastUpdatedMs)) else null
    val isLiveStale = feedMode == WidgetFeedMode.LIVE &&
        !offlineCached &&
        !isFetchingSingleFrame &&
        lastUpdatedMs > 0L &&
        StaleDataPolicy.isStale(
            dataTimestamp = Instant.ofEpochMilli(lastUpdatedMs),
            deviceNow = Instant.ofEpochMilli(deviceNowMs),
            serverClockOffsetMs = serverClockOffsetMs,
        )
    return when {
        isFetchingSingleFrame -> Triple(
            Color(0xFF38BDF8),
            Color(0xFF090F1A),
            "LOADING...",
        )
        feedMode == WidgetFeedMode.PAUSED -> Triple(
            Color(0xE61E293B),
            Color(0xFFF8FAFC),
            if (timeText != null) "PAUSED · $timeText" else "PAUSED",
        )
        feedMode == WidgetFeedMode.OFFLINE || offlineCached -> Triple(
            Color(0xFFF59E0B),
            Color(0xFF090F1A),
            if (timeText != null) "Offline · $timeText" else "Offline - Cached",
        )
        isLiveStale -> Triple(
            Color(0xFFF59E0B),
            Color(0xFF090F1A),
            if (timeText != null) "STALE · $timeText" else "STALE",
        )
        else -> Triple(
            Color(0xFF10B981),
            Color(0xFF090F1A),
            if (timeText != null) "LIVE $timeText" else "LIVE",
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
