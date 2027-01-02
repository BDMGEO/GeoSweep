package com.geoauto.app.widget

import com.geoauto.app.networking.ServerClockInterceptor
import com.geoauto.app.networking.readBoundedBytes
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import android.graphics.RectF
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.data.isValidGeoCoordinate
import com.geoauto.app.geo.GeoPoint
import com.geoauto.app.config.GeoSweepPreferencesStore
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.offline.MapLayerType
import com.geoauto.app.map.WidgetBoundaryOverlayDrawer
import com.geoauto.app.diagnostics.BootHealth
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
import okhttp3.CacheControl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import com.geoauto.app.tiles.WidgetTilePlanner
import com.geoauto.app.tiles.TileTemplate
import com.geoauto.app.tiles.WidgetTilePlanner.latToTileY
import com.geoauto.app.tiles.WidgetTilePlanner.lonToTileX

data class SnapshotRenderResult(
    val file: File,
    val offlineFallback: Boolean
)

/**
 * Offscreen Web Mercator (EPSG:3857) tile compositor for the home-screen Glance widget.
 * Composites raster imagery, bundled boundaries, range rings, and a GPS puck
 * onto a per-instance PNG under filesDir/widget_frames without touching OpenGL / MapLibre contexts.
 */
object WidgetSnapshotRenderer {

    private class RenderLock(val mutex: Mutex = Mutex(), var users: Int = 0)
    private val renderLocks = ConcurrentHashMap<Int, RenderLock>()
    private val stateLocks = ConcurrentHashMap<Int, RenderLock>()

    private const val DEFAULT_RADAR_TILE_TEMPLATE =
        "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913/{z}/{x}/{y}.png"
    internal const val TILE_SIZE = WidgetTilePlanner.TILE_SIZE
    private const val RADAR_MAX_ZOOM = 10
    private const val MIN_WIDGET_RADAR_OPACITY = 0.5f
    private const val MAX_CONCURRENT_TILE_REQUESTS = 6
    internal const val MAX_TILES_PER_RENDER = WidgetTilePlanner.MAX_TILES_PER_RENDER
    private const val MAX_TILE_RESPONSE_BYTES = 1_048_576
    private const val MAX_TILE_DIMENSION_PX = 512
    private const val FORCE_REFRESH_RADAR_MAX_AGE_SECONDS = 60

    private data class FetchedTile(
        val bitmap: Bitmap,
        val responseTimestamp: Instant?,
        val fromStaleCache: Boolean
    )

    suspend fun renderToCacheFile(
        context: Context,
        appWidgetId: Int = WidgetViewportStore.DEFAULT_APP_WIDGET_ID,
        forceRefresh: Boolean = false
    ): SnapshotRenderResult = withRenderLock(appWidgetId) {
        withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        if (!AppServicesContainer.isInitialized && !BootHealth.isSafeModePersisted(appContext)) {
            AppServicesContainer.initialize(appContext)
        }
        if (!AppServicesContainer.isInitialized || !WidgetInstallationQueries.isInstalled(appContext, appWidgetId)) {
            return@withContext SnapshotRenderResult(WidgetViewportStore.frameFile(appContext, appWidgetId, false), false)
        }
        AppServicesContainer.cacheStats.registerLayer(
            layerId = "widget-ogc-overlay",
            layerName = "Widget OGC Overlay",
            cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY
        )
        val liveState = AppServicesContainer.locationSessionManager.state.value
        val preferences = AppServicesContainer.preferencesStore
        val activeCatalogIds = preferences.activeTemporalOverlayIds.value
        val catalogLayer = if (activeCatalogIds.isNotEmpty()) {
            runCatching { AppServicesContainer.catalogRepository.resolveCatalog().catalog.layers }
                .getOrNull()?.firstOrNull {
                    it.id in activeCatalogIds && it.protocol.equals("XYZ_TEMPORAL", ignoreCase = true) &&
                        it.tileUrlTemplate?.startsWith("https://", ignoreCase = true) == true &&
                        isSupportedTileTemplate(it.tileUrlTemplate)
                }
        } else null
        val appliedLayers = AppServicesContainer.ogcConfigStore.state.value.ogcLayers
        val customLayer = (if (appliedLayers.isNotEmpty()) {
            appliedLayers
        } else {
            AppServicesContainer.ogcMapConfigurationStore.load()?.layers.orEmpty()
        }).firstOrNull { it.enabled && it.type == MapLayerType.RASTER && isSupportedTileTemplate(it.urlTemplate) }
        val selectedTemplate = catalogLayer?.tileUrlTemplate ?: customLayer?.urlTemplate
            ?: if (preferences.nexradEnabled.value &&
                preferences.activePlaybackLayerName.value != GeoSweepPreferencesStore.PLAYBACK_LAYER_OBSERVATIONS
            ) DEFAULT_RADAR_TILE_TEMPLATE else ""
        val overlayOpacity = when {
            catalogLayer != null -> preferences.temporalOverlayOpacity.value
            customLayer != null -> customLayer.opacity
            else -> widgetRadarOpacity(preferences.nexradOpacity.value)
        }
        val overlayTemplate = if (overlayOpacity > 0f) selectedTemplate else ""
        val liveOverlayTimestamp: Instant = IemRadarTimeline.liveEndFromDeviceClock(
            Instant.now(),
            SharedOkHttpFactory.serverClockOffsetMs()
        )
        val storedViewport = WidgetViewportStore.get(appContext, appWidgetId)
        val hasRecentLocation = (liveState.hasGpsFix || liveState.hasCachedLocation) && !liveState.locationStale
        val appFallbackCenter = if (!hasRecentLocation && storedViewport.followGps) {
            WidgetViewportStore.getAppFallbackCenter(appContext)
        } else {
            null
        }
        val viewport = resolveFollowGpsViewport(
            viewport = storedViewport,
            hasRecentLocation = hasRecentLocation,
            latitude = liveState.latitude,
            longitude = liveState.longitude,
            fallbackLatitude = appFallbackCenter?.first,
            fallbackLongitude = appFallbackCenter?.second
        )
        if (viewport.latitude != storedViewport.latitude || viewport.longitude != storedViewport.longitude) {
            withWidgetState(appWidgetId) {
                if (WidgetSnapshotWorker.isInstalled(appContext, appWidgetId)) {
                    WidgetViewportStore.updateCenter(
                        context = appContext,
                        lat = viewport.latitude,
                        lon = viewport.longitude,
                        followGps = true,
                        appWidgetId = appWidgetId
                    )
                }
            }
        }
        val outFile = WidgetViewportStore.frameFile(appContext, appWidgetId)
        val width = viewport.widthPx.coerceIn(240, 720)
        val height = viewport.heightPx.coerceIn(180, 540)
        val zoom = viewport.zoom.coerceIn(2, 17)

        val centerTileX = lonToTileX(viewport.longitude, zoom)
        val centerTileY = latToTileY(viewport.latitude, zoom)

        data class TileImages(
            val destination: RectF,
            val overlay: Bitmap?,
            val overlayCrop: WidgetTilePlanner.Crop?,
            val overlayTimestamp: Instant?,
            val overlayFromStaleCache: Boolean
        )

        val tileRequests = buildTileRequestPlan(
            width = width,
            height = height,
            longitude = viewport.longitude,
            latitude = viewport.latitude,
            zoom = zoom,
            basemapTemplate = "",
            overlayTemplate = overlayTemplate,
            overlayMaxZoom = if (catalogLayer != null || customLayer == null) RADAR_MAX_ZOOM else customLayer.maxZoom.toInt(),
            overlayMinZoom = if (catalogLayer == null && customLayer != null) {
                kotlin.math.ceil(customLayer.minZoom).toInt()
            } else 2
        )

        if (!WidgetSnapshotWorker.isInstalled(appContext, appWidgetId)) {
            return@withContext SnapshotRenderResult(WidgetViewportStore.frameFile(appContext, appWidgetId, false), false)
        }
        val semaphore = Semaphore(MAX_CONCURRENT_TILE_REQUESTS)
        val fetched = ConcurrentHashMap<String, FetchedTile>()
        try {
            coroutineScope {
                WidgetTilePlanner.sources(tileRequests).map { url ->
                    async {
                        semaphore.withPermit {
                            fetchTileImage(
                                url = url,
                                userAgent = viewport.userAgent,
                                layerId = "widget-ogc-overlay",
                                forceRefresh = forceRefresh
                            )?.let { fetched[url] = it }
                        }
                    }
                }.awaitAll()
            }
            val renderedTiles = tileRequests.map { tile ->
                val overlayFetched = tile.overlayUrl?.let { fetched[it] }
                val destination = RectF(
                    tile.leftPx,
                    tile.topPx,
                    tile.leftPx + TILE_SIZE,
                    tile.topPx + TILE_SIZE
                )
                TileImages(
                    destination = destination,
                    overlay = overlayFetched?.bitmap,
                    overlayCrop = tile.overlayCrop,
                    overlayTimestamp = overlayFetched?.responseTimestamp,
                    overlayFromStaleCache = overlayFetched?.fromStaleCache == true
                )
            }

            val overlaySuccessCount = renderedTiles.count { it.overlay != null }
            val overlayRequestCount = tileRequests.count { it.overlayUrl != null }
            val radarUnavailable = overlayRequestCount > 0 && overlaySuccessCount == 0
            val usedStaleOverlayCache = renderedTiles.any { it.overlayFromStaleCache }
            val missingTiles = renderedTiles.any { it.overlay == null && overlayTemplate.isNotBlank() }
            val isOfflineFallback = missingTiles || usedStaleOverlayCache
            val latestTileTimestamp: Instant? = renderedTiles.asSequence().mapNotNull { it.overlayTimestamp }.maxOrNull()
            val effectiveOverlayTimestamp: Instant = latestTileTimestamp
                ?.let { IemRadarTimeline.liveEnd(it) }
                ?: liveOverlayTimestamp
            if (!WidgetSnapshotWorker.isInstalled(appContext, appWidgetId)) {
                return@withContext SnapshotRenderResult(file = outFile, offlineFallback = true)
            }

            if (SnapshotPublicationPolicy.keepForBundledMap(
                    requested = overlayRequestCount,
                    loaded = overlaySuccessCount,
                    hasExistingFrame = outFile.length() > 0L,
                )
            ) {
                markFailedIfInstalled(appContext, appWidgetId)
                return@withContext SnapshotRenderResult(outFile, offlineFallback = true)
            }

            val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.BLACK)
            val overlayPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
                alpha = (overlayOpacity.coerceIn(0f, 1f) * 255).toInt()
            }

            try {
                // Draw in stable tile order so overlapping transparent overlay pixels compose consistently.
                renderedTiles.forEach { tile ->
                    tile.overlay?.let { image ->
                        val crop = tile.overlayCrop?.let {
                            Rect((it.left * image.width).toInt(), (it.top * image.height).toInt(),
                                (it.right * image.width).toInt().coerceAtLeast((it.left * image.width).toInt() + 1),
                                (it.bottom * image.height).toInt().coerceAtLeast((it.top * image.height).toInt() + 1))
                        }
                        canvas.drawBitmap(image, crop, tile.destination, overlayPaint)
                    }
                }

                WidgetBoundaryOverlayDrawer.drawBoundaries(
                    context = appContext, canvas = canvas, width = width, height = height,
                    centerLatitude = viewport.latitude, centerLongitude = viewport.longitude,
                    zoom = zoom, tileSizePx = TILE_SIZE
                )

                // Draw range rings and blue location dot last so they always render on top of
                // radar/imagery tiles and boundary lines at the resolved viewport center.
                val markerLat = viewport.latitude
                val markerLon = viewport.longitude

                if (shouldDrawLocationOverlays(
                        showRangeRings = storedViewport.showRangeRings,
                        showBlueLocationDot = storedViewport.showBlueLocationDot,
                        latitude = markerLat,
                        longitude = markerLon,
                    )
                ) {
                    val gpsTileX = lonToTileX(markerLon, zoom)
                    val gpsTileY = latToTileY(markerLat, zoom)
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
                        val unitSystem = if (AppServicesContainer.isInitialized) {
                            AppServicesContainer.preferencesStore.unitSystem.value
                        } else MeasurementSystem.IMPERIAL
                        val dotDensity = (appContext.resources.displayMetrics.density * 0.5f).coerceIn(1f, 1.8f)

                        WidgetLocationOverlayRenderer.drawOverlays(
                            canvas = canvas,
                            centerX = gpsPxX,
                            centerY = gpsPxY,
                            density = dotDensity,
                            showRangeRings = storedViewport.showRangeRings,
                            showBlueLocationDot = storedViewport.showBlueLocationDot,
                            drawRangeRings = {
                                WidgetLocationAndRingsDrawer.drawRingsOnly(
                                    canvas = canvas,
                                    centerPxX = gpsPxX,
                                    centerPxY = gpsPxY,
                                    latitude = markerLat,
                                    zoom = zoom,
                                    tileSizePx = TILE_SIZE,
                                    longitude = markerLon,
                                    unitSystem = unitSystem,
                                )
                            },
                        )
                    }
                }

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
                        if (!WidgetSnapshotWorker.isInstalled(appContext, appWidgetId)) {
                            return@withWidgetState SnapshotRenderResult(outFile, false)
                        }
                        try {
                            Files.move(tmpFile.toPath(), outFile.toPath(),
                                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                        } catch (_: AtomicMoveNotSupportedException) {
                            Files.move(tmpFile.toPath(), outFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
                        }
                        WidgetDecodedBitmapCache.invalidate(appWidgetId)
                        val renderedAtMs = System.currentTimeMillis()
                        val statusTimestampMs = resolveStatusTimestampMs(
                            radarUnavailable = radarUnavailable,
                            previousUpdatedMs = storedViewport.lastUpdatedMs,
                            tileTimestamp = latestTileTimestamp ?: if (usedStaleOverlayCache) effectiveOverlayTimestamp else null,
                            serverClockOffsetMs = SharedOkHttpFactory.serverClockOffsetMs(),
                            deviceNowMs = renderedAtMs,
                        )
                        WidgetViewportStore.recordRenderOutcome(
                            context = appContext,
                            appWidgetId = appWidgetId,
                            renderedEpochMs = renderedAtMs,
                            updatedEpochMs = statusTimestampMs,
                            offlineCached = isOfflineFallback
                        )
                        SnapshotRenderResult(file = outFile, offlineFallback = isOfflineFallback)
                    }
                } finally {
                    tmpFile.delete()
                }
            } finally {
                bitmap.recycle()
            }
        } finally {
            fetched.values.forEach { it.bitmap.recycle() }
        }
        }
    }

    suspend fun deleteWidget(context: Context, appWidgetId: Int) = withWidgetState(appWidgetId) {
        WidgetDecodedBitmapCache.invalidate(appWidgetId)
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

    internal fun isSupportedTileTemplate(template: String): Boolean = TileTemplate.supportsRaster(template)

    /** Keeps the widget radar legible even if the in-app NEXRAD opacity is set very low. */
    internal fun widgetRadarOpacity(appOpacity: Float): Float =
        if (appOpacity.isFinite()) appOpacity.coerceIn(MIN_WIDGET_RADAR_OPACITY, 1f) else 0.75f

    internal fun resolveFollowGpsViewport(
        viewport: WidgetViewport,
        hasRecentLocation: Boolean,
        latitude: Double,
        longitude: Double,
        fallbackLatitude: Double? = null,
        fallbackLongitude: Double? = null
    ): WidgetViewport = when {
        !viewport.followGps -> viewport
        hasRecentLocation && isValidGeoCoordinate(latitude, longitude) ->
            viewport.copy(latitude = latitude, longitude = longitude)
        fallbackLatitude != null && fallbackLongitude != null &&
            isValidGeoCoordinate(fallbackLatitude, fallbackLongitude) ->
            viewport.copy(latitude = fallbackLatitude, longitude = fallbackLongitude)
        else -> viewport
    }

    internal fun resolveStatusTimestampMs(
        radarUnavailable: Boolean,
        previousUpdatedMs: Long,
        tileTimestamp: Instant?,
        serverClockOffsetMs: Long,
        deviceNowMs: Long,
    ): Long? = when {
        radarUnavailable -> previousUpdatedMs.takeIf { it > 0L }
        tileTimestamp != null -> tileTimestamp.toEpochMilli()
        else -> deviceNowMs + serverClockOffsetMs
    }

    internal fun shouldDrawLocationOverlays(
        showRangeRings: Boolean,
        showBlueLocationDot: Boolean,
        latitude: Double,
        longitude: Double,
    ): Boolean = (showRangeRings || showBlueLocationDot) &&
        GeoPoint.inBounds(latitude, longitude)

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
    ) = WidgetTilePlanner.plan(
        width, height, longitude, latitude, zoom, basemapTemplate, overlayTemplate,
        overlayMaxZoom, overlayMinZoom
    )

    private suspend fun fetchTileImage(
        url: String,
        userAgent: String,
        layerId: String,
        forceRefresh: Boolean
    ): FetchedTile? {
        val encodedUrl = encodeQueryParameters(url)
        val primaryCacheControl = if (layerId == "widget-ogc-overlay") {
            CacheControl.Builder()
                .maxAge(
                    if (forceRefresh) 0 else FORCE_REFRESH_RADAR_MAX_AGE_SECONDS,
                    TimeUnit.SECONDS,
                )
                .build()
        } else {
            null
        }
        executeTileCall(encodedUrl, userAgent, layerId, primaryCacheControl, fromStaleCache = false)
            ?.let { return it }

        // Relax only the widget's own refresh interval. The origin's expiry still applies.
        val staleFallbackControl = CacheControl.Builder()
            .onlyIfCached()
            .build()
        return executeTileCall(encodedUrl, userAgent, layerId, staleFallbackControl, fromStaleCache = true)
    }

    private suspend fun executeTileCall(
        encodedUrl: String,
        userAgent: String,
        layerId: String,
        cacheControl: CacheControl?,
        fromStaleCache: Boolean
    ): FetchedTile? {
        return try {
            val reqBuilder = Request.Builder()
                .url(encodedUrl)
                .header("User-Agent", userAgent)
                .header("Accept", "image/png, image/webp")
                .header("X-GeoAuto-Layer-Id", layerId)
            if (cacheControl != null) {
                reqBuilder.cacheControl(cacheControl)
            }
            val req = reqBuilder.build()
            withContext(Dispatchers.IO) {
                com.geoauto.app.data.OgcEdrClient.executeCancellable(AppServicesContainer.httpClient.newCall(req)).use { resp ->
                    val bitmap = decodeBoundedTileResponse(resp) ?: return@withContext null
                    FetchedTile(
                        bitmap = bitmap,
                        responseTimestamp = parseHttpTimestamp(resp),
                        fromStaleCache = fromStaleCache
                    )
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    internal fun decodeBoundedTileResponse(resp: Response): Bitmap? {
        if (!resp.isSuccessful) return null
        val contentType = resp.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        if (contentType.isNotBlank() && !contentType.startsWith("image/")) return null
        val bytes = resp.body.use { it.readBoundedBytes(MAX_TILE_RESPONSE_BYTES) } ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (
            bounds.outWidth !in 1..MAX_TILE_DIMENSION_PX ||
            bounds.outHeight !in 1..MAX_TILE_DIMENSION_PX
        ) {
            return null
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    internal fun parseHttpTimestamp(resp: Response): Instant? {
        val raw = resp.header("Last-Modified")
            ?: resp.cacheResponse?.header("Date")
            ?: resp.header("Date")
            ?: return null
        return ServerClockInterceptor.parseRfc1123EpochMs(raw)?.let(Instant::ofEpochMilli)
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
}
