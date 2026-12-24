package com.geoauto.app.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.config.MeasurementSystem
import android.graphics.Rect
import com.geoauto.app.map.WidgetLocationAndRingsDrawer
import com.geoauto.app.networking.CachePolicy
import com.geoauto.app.networking.SharedOkHttpFactory
import com.geoauto.app.temporal.IemRadarTimeline
import kotlinx.coroutines.CancellationException
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.StandardCopyOption
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.floor
import kotlin.math.tan

data class SnapshotRenderResult(
    val file: File,
    val offlineFallback: Boolean
)

/**
 * Offscreen Web Mercator (EPSG:3857) tile compositor for the home-screen Glance widget.
 * Composites basemap tiles + OGC API - Tiles ({z}/{y}/{x}) overlays + GPS puck + timestamp
 * onto a per-instance PNG under filesDir/widget_frames without touching OpenGL / MapLibre contexts.
 */
object WidgetSnapshotRenderer {

    private class RenderLock(val mutex: Mutex = Mutex(), var users: Int = 0)
    private val renderLocks = ConcurrentHashMap<Int, RenderLock>()
    private val stateLocks = ConcurrentHashMap<Int, RenderLock>()

    private const val DEFAULT_RADAR_TILE_TEMPLATE =
        "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913/{z}/{x}/{y}.png"
    internal const val TILE_SIZE = 256
    private const val RADAR_MAX_ZOOM = 10
    private const val MIN_WIDGET_RADAR_OPACITY = 0.5f
    private const val MAX_CONCURRENT_TILE_REQUESTS = 6
    internal const val MAX_TILES_PER_RENDER = 36
    private const val MAX_TILE_RESPONSE_BYTES = 1_048_576
    private const val MAX_TILE_DIMENSION_PX = 512

    suspend fun renderToCacheFile(
        context: Context,
        appWidgetId: Int = WidgetViewportStore.DEFAULT_APP_WIDGET_ID
    ): SnapshotRenderResult = withRenderLock(appWidgetId) {
        withContext(Dispatchers.IO) {
        AppServicesContainer.cacheStats.registerLayer(
            layerId = "widget-basemap",
            layerName = "Widget basemap",
            cachePolicy = CachePolicy.OFFLINE_CACHEABLE
        )
        AppServicesContainer.cacheStats.registerLayer(
            layerId = "widget-ogc-overlay",
            layerName = "Widget OGC overlay",
            cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY
        )
        if (!WidgetSnapshotWorker.isInstalled(context, appWidgetId)) {
            return@withContext SnapshotRenderResult(WidgetViewportStore.frameFile(context, appWidgetId, false), false)
        }
        val liveState = LiveGeoRepository.state.value
        // The widget always shows the latest NEXRAD radar snapshot. It no longer follows the
        // in-app layer toggles (which disable NEXRAD when GOES/observation layers are active or
        // when a custom OGC raster layer is enabled) because that left the widget without radar.
        val overlayTemplate = DEFAULT_RADAR_TILE_TEMPLATE
        val overlayTimestamp: Instant = IemRadarTimeline.liveEndFromDeviceClock(
            Instant.now(),
            SharedOkHttpFactory.serverClockOffsetMs()
        )
        val storedViewport = WidgetViewportStore.get(context, appWidgetId)
        val viewport = resolveFollowGpsViewport(
            viewport = storedViewport,
            hasRecentLocation = (liveState.hasGpsFix || liveState.hasCachedLocation) && !liveState.locationStale,
            latitude = liveState.latitude,
            longitude = liveState.longitude
        )
        if (viewport.latitude != storedViewport.latitude || viewport.longitude != storedViewport.longitude) {
            withWidgetState(appWidgetId) {
                if (WidgetSnapshotWorker.isInstalled(context, appWidgetId)) {
                    WidgetViewportStore.updateCenter(
                        context = context,
                        lat = viewport.latitude,
                        lon = viewport.longitude,
                        followGps = true,
                        appWidgetId = appWidgetId
                    )
                }
            }
        }
        val outFile = WidgetViewportStore.frameFile(context, appWidgetId)

        val width = viewport.widthPx.coerceIn(240, 720)
        val height = viewport.heightPx.coerceIn(180, 540)
        val zoom = viewport.zoom.coerceIn(2, 17)

        val centerTileX = lonToTileX(viewport.longitude, zoom)
        val centerTileY = latToTileY(viewport.latitude, zoom)

        data class TileImages(
            val destination: RectF,
            val basemap: Bitmap?,
            val overlay: Bitmap?,
            val overlayCrop: RectF?
        )

        val tileRequests = buildTileRequestPlan(
            width = width,
            height = height,
            longitude = viewport.longitude,
            latitude = viewport.latitude,
            zoom = zoom,
            basemapTemplate = viewport.basemapTileTemplateUrl,
            overlayTemplate = overlayTemplate,
            overlayMaxZoom = RADAR_MAX_ZOOM,
            overlayMinZoom = 2
        )

        val semaphore = Semaphore(MAX_CONCURRENT_TILE_REQUESTS)
        val renderedTiles = coroutineScope {
            tileRequests.map { tile ->
                async {
                    val basemap = semaphore.withPermit {
                        if (WidgetSnapshotWorker.isInstalled(context, appWidgetId)) {
                            fetchTileBitmap(tile.basemapUrl, viewport.userAgent, "widget-basemap")
                        } else null
                    }
                    val overlay = tile.overlayUrl?.let { url ->
                        semaphore.withPermit {
                            if (WidgetSnapshotWorker.isInstalled(context, appWidgetId)) {
                                fetchTileBitmap(url, viewport.userAgent, "widget-ogc-overlay")
                            } else null
                        }
                    }
                    val destination = RectF(
                        tile.leftPx,
                        tile.topPx,
                        tile.leftPx + TILE_SIZE,
                        tile.topPx + TILE_SIZE
                    )
                    TileImages(destination, basemap, overlay, tile.overlayCrop)
                }
            }.awaitAll()
        }

        val basemapSuccessCount = renderedTiles.count { it.basemap != null }
        val overlaySuccessCount = renderedTiles.count { it.overlay != null }
        val overlayRequestCount = tileRequests.count { it.overlayUrl != null }
        val radarUnavailable = overlayRequestCount > 0 && overlaySuccessCount == 0
        val missingTiles = renderedTiles.any { it.basemap == null || (overlayTemplate.isNotBlank() && it.overlay == null) }
        if (!WidgetSnapshotWorker.isInstalled(context, appWidgetId) ||
            shouldAbortSnapshotRender(
                tileRequestCount = tileRequests.size,
                basemapSuccessCount = basemapSuccessCount,
                overlaySuccessCount = overlaySuccessCount,
                missingTiles = missingTiles,
                hasExistingFrame = outFile.isFile,
                overlayRequestCount = overlayRequestCount
            )
        ) {
            renderedTiles.forEach { tile ->
                tile.basemap?.recycle()
                tile.overlay?.recycle()
            }
            markFailedIfInstalled(context, appWidgetId)
            return@withContext SnapshotRenderResult(
                file = outFile,
                offlineFallback = true
            )
        }

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(SWEEP_NAVY_950)
        val overlayPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            alpha = (widgetRadarOpacity(AppServicesContainer.preferencesStore.nexradOpacity.value) * 255).toInt()
        }

        try {
            // Draw in stable tile order so overlapping transparent overlay pixels compose consistently.
            renderedTiles.forEach { tile ->
                tile.basemap?.let { canvas.drawBitmap(it, null, tile.destination, null) }
                tile.overlay?.let { image ->
                    val crop = tile.overlayCrop?.let {
                        Rect((it.left * image.width).toInt(), (it.top * image.height).toInt(),
                            (it.right * image.width).toInt().coerceAtLeast((it.left * image.width).toInt() + 1),
                            (it.bottom * image.height).toInt().coerceAtLeast((it.top * image.height).toInt() + 1))
                    }
                    canvas.drawBitmap(image, crop, tile.destination, overlayPaint)
                }
            }

            if (liveState.hasGpsFix) {
                val gpsTileX = lonToTileX(liveState.longitude, zoom)
                val gpsTileY = latToTileY(liveState.latitude, zoom)
                val worldTiles = (1 shl zoom).toDouble()
                var deltaTileX = gpsTileX - centerTileX
                if (deltaTileX > worldTiles / 2.0) {
                    deltaTileX -= worldTiles
                } else if (deltaTileX < -worldTiles / 2.0) {
                    deltaTileX += worldTiles
                }
                val gpsPxX = (deltaTileX * TILE_SIZE + width / 2.0).toFloat()
                val gpsPxY = ((gpsTileY - centerTileY) * TILE_SIZE + height / 2.0).toFloat()

                if (gpsPxX in 0f..width.toFloat() && gpsPxY in 0f..height.toFloat()) {
                    WidgetLocationAndRingsDrawer.drawRingsAndLocationPuck(
                        canvas = canvas,
                        centerPxX = gpsPxX,
                        centerPxY = gpsPxY,
                        latitude = liveState.latitude,
                        zoom = zoom,
                        headingDegrees = liveState.fusedHeadingDegrees,
                        tileSizePx = TILE_SIZE,
                        longitude = liveState.longitude,
                        unitSystem = if (AppServicesContainer.isInitialized) {
                            AppServicesContainer.preferencesStore.unitSystem.value
                        } else MeasurementSystem.IMPERIAL
                    )
                }
            }

            drawBottomOverlayPills(
                canvas = canvas,
                width = width,
                height = height,
                context = context,
                basemapTemplateUrl = if (basemapSuccessCount > 0) viewport.basemapTileTemplateUrl else "",
                overlayAttribution = if (radarUnavailable) "Radar unavailable" else "NOAA/NWS via IEM",
                timestampDate = Date.from(overlayTimestamp)
            )

            val tmpFile = File(outFile.parentFile, "${outFile.name}.${UUID.randomUUID()}.tmp")
            try {
                FileOutputStream(tmpFile).use { fos ->
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 90, fos)) {
                        "Widget snapshot PNG encoding failed."
                    }
                    fos.fd.sync()
                }
                currentCoroutineContext().ensureActive()
                withWidgetState(appWidgetId) {
                    if (!WidgetSnapshotWorker.isInstalled(context, appWidgetId)) {
                        return@withWidgetState SnapshotRenderResult(outFile, false)
                    }
                    try {
                        Files.move(tmpFile.toPath(), outFile.toPath(),
                            StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                    } catch (_: AtomicMoveNotSupportedException) {
                        Files.move(tmpFile.toPath(), outFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    }
                    WidgetViewportStore.markRendered(context, epochMs = System.currentTimeMillis(), appWidgetId = appWidgetId)
                    if (missingTiles) WidgetViewportStore.markOfflineCached(context, appWidgetId, true)
                    SnapshotRenderResult(file = outFile, offlineFallback = missingTiles)
                }
            } finally {
                tmpFile.delete()
            }
        } finally {
            renderedTiles.forEach { tile ->
                tile.basemap?.recycle()
                tile.overlay?.recycle()
            }
            bitmap.recycle()
        }
        }
    }

    suspend fun deleteWidget(context: Context, appWidgetId: Int) = withWidgetState(appWidgetId) {
        WidgetViewportStore.deleteWidgetState(context, appWidgetId)
    }

    suspend fun markFailedIfInstalled(context: Context, appWidgetId: Int) = withWidgetState(appWidgetId) {
        if (WidgetSnapshotWorker.isInstalled(context, appWidgetId)) {
            WidgetViewportStore.markOfflineCached(context, appWidgetId, true)
        }
    }

    internal suspend fun <T> withWidgetState(appWidgetId: Int, block: suspend () -> T): T =
        withLockFor(stateLocks, appWidgetId, block)

    private suspend fun <T> withRenderLock(appWidgetId: Int, block: suspend () -> T): T =
        withLockFor(renderLocks, appWidgetId, block)

    private suspend fun <T> withLockFor(locks: MutableMap<Int, RenderLock>, appWidgetId: Int, block: suspend () -> T): T {
        val lock = synchronized(locks) {
            locks.getOrPut(appWidgetId) { RenderLock() }.also { it.users++ }
        }
        try {
            return lock.mutex.withLock { block() }
        } finally {
            synchronized(locks) {
                lock.users--
                if (lock.users == 0) locks.remove(appWidgetId)
            }
        }
    }

    internal fun isSupportedTileTemplate(template: String): Boolean {
        if (template.isBlank()) return false
        val hasXyz = template.contains("{z}") && template.contains("{x}") && template.contains("{y}")
        val hasOgc = template.contains("{tileMatrix}") &&
            template.contains("{tileRow}") &&
            template.contains("{tileCol}")
        return hasXyz || hasOgc
    }

    /**
     * Decides whether to discard a render and keep the previous frame.
     * - Nothing loaded: abort.
     * - No previous frame: always publish something (a partial or radar-less frame beats the placeholder).
     * - Previous frame exists and radar was requested: replace it whenever at least half of the radar
     *   tiles loaded, so a few failed basemap tiles no longer pin the widget to a stale radar frame.
     * - Previous frame exists and no radar requested: replace it when at least half of the basemap loaded.
     */
    internal fun shouldAbortSnapshotRender(
        tileRequestCount: Int,
        basemapSuccessCount: Int,
        overlaySuccessCount: Int,
        missingTiles: Boolean,
        hasExistingFrame: Boolean,
        overlayRequestCount: Int = 0
    ): Boolean {
        if (tileRequestCount <= 0) return false
        if (basemapSuccessCount == 0 && overlaySuccessCount == 0) return true
        if (!hasExistingFrame || !missingTiles) return false
        if (overlayRequestCount > 0) return overlaySuccessCount * 2 < overlayRequestCount
        return basemapSuccessCount * 2 < tileRequestCount
    }

    /** Keeps the widget radar legible even if the in-app NEXRAD opacity is set very low. */
    internal fun widgetRadarOpacity(appOpacity: Float): Float =
        if (appOpacity.isFinite()) appOpacity.coerceIn(MIN_WIDGET_RADAR_OPACITY, 1f) else 0.75f

    internal fun resolveFollowGpsViewport(
        viewport: WidgetViewport,
        hasRecentLocation: Boolean,
        latitude: Double,
        longitude: Double
    ): WidgetViewport = if (
        viewport.followGps && hasRecentLocation &&
        latitude.isFinite() && latitude in -90.0..90.0 &&
        longitude.isFinite() && longitude in -180.0..180.0 &&
        !(latitude == 0.0 && longitude == 0.0)
    ) {
        viewport.copy(latitude = latitude, longitude = longitude)
    } else {
        viewport
    }

    internal data class TileRequest(
        val leftPx: Float,
        val topPx: Float,
        val basemapUrl: String,
        val overlayUrl: String?,
        val overlayCrop: RectF? = null
    )

    internal fun buildTileRequestPlan(
        width: Int,
        height: Int,
        longitude: Double,
        latitude: Double,
        zoom: Int,
        basemapTemplate: String,
        overlayTemplate: String,
        overlayMaxZoom: Int = zoom,
        overlayMinZoom: Int = 2
    ): List<TileRequest> {
        val boundedZoom = zoom.coerceIn(2, 17)
        val boundedWidth = width.coerceIn(240, 720)
        val boundedHeight = height.coerceIn(180, 540)
        val centerTileX = lonToTileX(longitude, boundedZoom)
        val centerTileY = latToTileY(latitude, boundedZoom)
        val halfTilesX = (boundedWidth / (2.0 * TILE_SIZE)) + 1.0
        val halfTilesY = (boundedHeight / (2.0 * TILE_SIZE)) + 1.0
        val minTileX = floor(centerTileX - halfTilesX).toInt()
        val maxTileX = floor(centerTileX + halfTilesX).toInt()
        val minTileY = floor(centerTileY - halfTilesY).toInt()
        val maxTileY = floor(centerTileY + halfTilesY).toInt()
        val maxIndex = (1 shl boundedZoom) - 1
        val overlayEnabledAtZoom = overlayTemplate.isNotBlank() && boundedZoom >= overlayMinZoom
        val overlayZoom = overlayMaxZoom.coerceIn(2, boundedZoom)
        val overlayScale = 1 shl (boundedZoom - overlayZoom)

        return buildList {
            for (tx in minTileX..maxTileX) {
                for (ty in minTileY..maxTileY) {
                    if (ty < 0 || ty > maxIndex) continue
                    val wrappedX = ((tx % (maxIndex + 1)) + (maxIndex + 1)) % (maxIndex + 1)
                    val left = ((tx - centerTileX) * TILE_SIZE + boundedWidth / 2.0).toFloat()
                    val top = ((ty - centerTileY) * TILE_SIZE + boundedHeight / 2.0).toFloat()
                    val overlayUrl = if (overlayEnabledAtZoom) {
                        formatTileUrl(overlayTemplate, overlayZoom, wrappedX / overlayScale, ty / overlayScale)
                    } else {
                        null
                    }
                    add(
                        TileRequest(
                            leftPx = left,
                            topPx = top,
                            basemapUrl = formatTileUrl(
                                basemapTemplate,
                                boundedZoom,
                                wrappedX,
                                ty
                            ),
                            overlayUrl = overlayUrl,
                            overlayCrop = if (overlayEnabledAtZoom && overlayScale > 1) RectF(
                                (wrappedX % overlayScale).toFloat() / overlayScale,
                                (ty % overlayScale).toFloat() / overlayScale,
                                ((wrappedX % overlayScale) + 1f) / overlayScale,
                                ((ty % overlayScale) + 1f) / overlayScale
                            ) else null
                        )
                    )
                }
            }
        }.sortedBy { tile ->
            val centerX = tile.leftPx + TILE_SIZE / 2f - boundedWidth / 2f
            val centerY = tile.topPx + TILE_SIZE / 2f - boundedHeight / 2f
            centerX * centerX + centerY * centerY
        }.take(MAX_TILES_PER_RENDER)
    }

    private suspend fun fetchTileBitmap(
        url: String,
        userAgent: String,
        layerId: String
    ): Bitmap? {
        return try {
            val encodedUrl = encodeQueryParameters(url)
            val req = Request.Builder()
                .url(encodedUrl)
                .header("User-Agent", userAgent)
                .header("Accept", "image/png, image/webp")
                .header("X-GeoAuto-Layer-Id", layerId)
                .build()
            withContext(Dispatchers.IO) {
                com.geoauto.app.data.OgcEdrClient.executeCancellable(AppServicesContainer.httpClient.newCall(req)).use { resp ->
                    if (!resp.isSuccessful) return@withContext null
                    val contentType = resp.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase().orEmpty()
                    if (contentType.isNotBlank() && !contentType.startsWith("image/")) return@withContext null
                    val body = resp.body ?: return@withContext null
                    if (body.contentLength() > MAX_TILE_RESPONSE_BYTES) return@withContext null
                    val bytes = body.byteStream().use { stream ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(8_192)
                        var totalBytes = 0
                        while (true) {
                            val count = stream.read(buffer)
                            if (count < 0) break
                            totalBytes += count
                            if (totalBytes > MAX_TILE_RESPONSE_BYTES) return@withContext null
                            output.write(buffer, 0, count)
                        }
                        output.toByteArray()
                    }
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    if (
                        bounds.outWidth !in 1..MAX_TILE_DIMENSION_PX ||
                        bounds.outHeight !in 1..MAX_TILE_DIMENSION_PX
                    ) {
                        return@withContext null
                    }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private fun encodeQueryParameters(url: String): String {
        val parsed = url.toHttpUrlOrNull() ?: return url
        if (parsed.querySize == 0) return parsed.toString()

        val builder = parsed.newBuilder().query(null)
        for (name in parsed.queryParameterNames) {
            for (value in parsed.queryParameterValues(name)) {
                builder.addQueryParameter(name, value)
            }
        }
        return builder.build().toString()
    }

    private fun formatTileUrl(template: String, zoom: Int, x: Int, y: Int): String =
        template
            .replace("{tileMatrixSetId}", "WebMercatorQuad")
            .replace("{tileMatrix}", zoom.toString())
            .replace("{tileRow}", y.toString())
            .replace("{tileCol}", x.toString())
            .replace("{z}", zoom.toString())
            .replace("{y}", y.toString())
            .replace("{x}", x.toString())

    private fun lonToTileX(lon: Double, zoom: Int): Double {
        return (lon + 180.0) / 360.0 * (1 shl zoom)
    }

    private fun latToTileY(lat: Double, zoom: Int): Double {
        val latRad = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
        return (1.0 - asinh(tan(latRad)) / PI) / 2.0 * (1 shl zoom)
    }

    private fun drawBottomOverlayPills(
        canvas: Canvas,
        width: Int,
        height: Int,
        context: Context,
        basemapTemplateUrl: String,
        overlayAttribution: String?,
        timestampDate: Date = Date()
    ) {
        val isNarrow = width < 320
        val outerMargin = if (isNarrow) 10f else 14f
        val minGap = 8f
        val pillHeight = if (isNarrow) 28f else 34f
        val cornerRadius = if (isNarrow) 8f else 10f
        val horizontalPad = if (isNarrow) 8f else 10f
        val pillBottom = height - outerMargin
        val pillTop = pillBottom - pillHeight
        val availableWidth = (width - outerMargin * 2f).coerceAtLeast(0f)
        if (availableWidth < 40f) return

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SWEEP_BORDER
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }

        // Right-aligned basemap attribution pill (always legible on widget frame)
        val attrTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SWEEP_TEXT_SECONDARY
            textSize = if (isNarrow) 14f else 17f
            typeface = Typeface.DEFAULT
        }
        val rawAttribution = listOfNotNull(
            basemapTemplateUrl.takeIf(String::isNotBlank)?.let(WidgetViewportStore::basemapAttributionForTemplate),
            overlayAttribution
        ).joinToString(" \u00b7 ")
        val maxAttrTextWidth = (availableWidth - horizontalPad * 2f).coerceAtLeast(0f)
        val attrText = ellipsizeToWidth(rawAttribution, attrTextPaint, maxAttrTextWidth)
        val attrTextWidth = attrTextPaint.measureText(attrText)
        val attrPillWidth = (attrTextWidth + horizontalPad * 2f).coerceAtMost(availableWidth)
        val attrRight = width - outerMargin
        val attrLeft = attrRight - attrPillWidth
        val attrRect = RectF(attrLeft, pillTop, attrRight, pillBottom)

        val attrBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SWEEP_SLATE_900_ATTR
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(attrRect, cornerRadius, cornerRadius, attrBgPaint)
        canvas.drawRoundRect(attrRect, cornerRadius, cornerRadius, strokePaint)
        val attrFm = attrTextPaint.fontMetrics
        val attrBaseline = attrRect.centerY() - (attrFm.ascent + attrFm.descent) / 2f
        canvas.drawText(attrText, attrLeft + horizontalPad, attrBaseline, attrTextPaint)

        // Left-aligned timestamp pill sized to never collide with attribution pill
        val maxTimePillWidth = availableWidth - minGap - attrPillWidth
        if (maxTimePillWidth < 44f) return

        val timeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = if (isNarrow) 14.5f else 18f
            typeface = Typeface.DEFAULT
            fontFeatureSettings = "tnum"
        }
        val dotRadius = if (isNarrow) 3f else 4f
        val dotSlot = dotRadius * 2f + 6f
        val now = timestampDate
        val is24Hour = android.text.format.DateFormat.is24HourFormat(context)
        val fullPattern = if (is24Hour) "MMM d • HH:mm" else "MMM d • h:mm a"
        val compactPattern = if (is24Hour) "HH:mm" else "h:mm a"
        val fullTime = SimpleDateFormat(fullPattern, Locale.getDefault()).format(now)
        val compactTime = SimpleDateFormat(compactPattern, Locale.getDefault()).format(now)

        val fullWithDotWidth = horizontalPad * 2f + dotSlot + timeTextPaint.measureText(fullTime)
        val fullNoDotWidth = horizontalPad * 2f + timeTextPaint.measureText(fullTime)
        val compactWithDotWidth = horizontalPad * 2f + dotSlot + timeTextPaint.measureText(compactTime)

        val showDot: Boolean
        val timeText: String
        when {
            fullWithDotWidth <= maxTimePillWidth -> {
                showDot = true
                timeText = fullTime
            }
            fullNoDotWidth <= maxTimePillWidth -> {
                showDot = false
                timeText = fullTime
            }
            compactWithDotWidth <= maxTimePillWidth -> {
                showDot = true
                timeText = compactTime
            }
            else -> {
                showDot = false
                val maxTimeTextWidth = (maxTimePillWidth - horizontalPad * 2f).coerceAtLeast(0f)
                timeText = ellipsizeToWidth(compactTime, timeTextPaint, maxTimeTextWidth)
            }
        }
        if (timeText.isEmpty()) return

        val timeContentWidth = timeTextPaint.measureText(timeText) + (if (showDot) dotSlot else 0f)
        val timePillWidth = (horizontalPad * 2f + timeContentWidth).coerceAtMost(maxTimePillWidth)
        val timeRect = RectF(outerMargin, pillTop, outerMargin + timePillWidth, pillBottom)

        val timeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SWEEP_SLATE_900_TIME
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(timeRect, cornerRadius, cornerRadius, timeBgPaint)
        canvas.drawRoundRect(timeRect, cornerRadius, cornerRadius, strokePaint)

        var textStartX = outerMargin + horizontalPad
        if (showDot) {
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = SWEEP_CYAN_400
                style = Paint.Style.FILL
            }
            canvas.drawCircle(textStartX + dotRadius, timeRect.centerY(), dotRadius, dotPaint)
            textStartX += dotSlot
        }
        val timeFm = timeTextPaint.fontMetrics
        val timeBaseline = timeRect.centerY() - (timeFm.ascent + timeFm.descent) / 2f
        canvas.drawText(timeText, textStartX, timeBaseline, timeTextPaint)
    }

    private fun ellipsizeToWidth(text: String, paint: Paint, maxWidth: Float): String {
        if (maxWidth <= 0f || text.isEmpty()) return ""
        if (paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        val ellipsisWidth = paint.measureText(ellipsis)
        if (ellipsisWidth > maxWidth) return ""
        val count = paint.breakText(text, true, maxWidth - ellipsisWidth, null)
        return if (count <= 0) ellipsis else text.substring(0, count).trimEnd() + ellipsis
    }

    private const val SWEEP_NAVY_950 = 0xFF090F1A.toInt()
    private const val SWEEP_SLATE_900_TIME = 0xE40F172A.toInt()
    private const val SWEEP_SLATE_900_ATTR = 0xD70F172A.toInt()
    private const val SWEEP_BORDER = 0xFF334155.toInt()
    private const val SWEEP_CYAN_400 = 0xFF38BDF8.toInt()
    private const val SWEEP_TEXT_SECONDARY = 0xFFCBD5E1.toInt()
}
