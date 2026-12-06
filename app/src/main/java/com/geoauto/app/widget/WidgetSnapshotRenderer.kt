package com.geoauto.app.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.map.WidgetLocationAndRingsDrawer
import com.geoauto.app.networking.CachePolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.floor
import kotlin.math.tan

/**
 * Offscreen Web Mercator (EPSG:3857) tile compositor for the home-screen Glance widget.
 * Composites basemap tiles + OGC API - Tiles ({z}/{y}/{x}) overlays + GPS puck + timestamp
 * onto a PNG in cacheDir without touching OpenGL / MapLibre contexts.
 */
object WidgetSnapshotRenderer {

    internal const val TILE_SIZE = 256
    private const val MAX_CONCURRENT_TILE_REQUESTS = 6
    internal const val MAX_TILES_PER_RENDER = 36
    private const val MAX_TILE_RESPONSE_BYTES = 1_048_576
    private const val MAX_TILE_DIMENSION_PX = 512

    suspend fun renderToCacheFile(context: Context): File = withContext(Dispatchers.IO) {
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
        val viewport = WidgetViewportStore.get(context)
        val liveState = LiveGeoRepository.state.value

        val width = viewport.widthPx.coerceIn(240, 720)
        val height = viewport.heightPx.coerceIn(180, 540)
        val zoom = viewport.zoom.coerceIn(2, 17)

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(24, 30, 38))

        val centerTileX = lonToTileX(viewport.longitude, zoom)
        val centerTileY = latToTileY(viewport.latitude, zoom)

        val overlayPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            alpha = (0.65f * 255).toInt()
        }

        data class TileImages(
            val destination: RectF,
            val basemap: Bitmap?,
            val overlay: Bitmap?
        )

        val tileRequests = buildTileRequestPlan(
            width = width,
            height = height,
            longitude = viewport.longitude,
            latitude = viewport.latitude,
            zoom = zoom,
            basemapTemplate = viewport.basemapTileTemplateUrl,
            overlayTemplate = liveState.ogcTileTemplateUrl
        )

        val semaphore = Semaphore(MAX_CONCURRENT_TILE_REQUESTS)
        val renderedTiles = coroutineScope {
            tileRequests.map { tile ->
                async {
                    val basemap = semaphore.withPermit {
                        fetchTileBitmap(tile.basemapUrl, viewport.userAgent, "widget-basemap")
                    }
                    val overlay = tile.overlayUrl?.let { url ->
                        semaphore.withPermit {
                            fetchTileBitmap(url, viewport.userAgent, "widget-ogc-overlay")
                        }
                    }
                    val destination = RectF(
                        tile.leftPx,
                        tile.topPx,
                        tile.leftPx + TILE_SIZE,
                        tile.topPx + TILE_SIZE
                    )
                    TileImages(destination, basemap, overlay)
                }
            }.awaitAll()
        }

        try {
            // Draw in stable tile order so overlapping transparent overlay pixels compose consistently.
            renderedTiles.forEach { tile ->
                tile.basemap?.let { canvas.drawBitmap(it, null, tile.destination, null) }
                tile.overlay?.let { canvas.drawBitmap(it, null, tile.destination, overlayPaint) }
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
                        longitude = liveState.longitude
                    )
                }
            }

            val timeText = SimpleDateFormat("MMM d • h:mm a", Locale.getDefault()).format(Date())
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 22f
            }
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(175, 15, 23, 42)
            }
            val textWidth = textPaint.measureText(timeText)
            val pillRect = RectF(14f, height - 48f, 34f + textWidth, height - 14f)
            canvas.drawRoundRect(pillRect, 10f, 10f, bgPaint)
            canvas.drawText(timeText, 24f, height - 24f, textPaint)

            val outFile = File(context.cacheDir, "widget_map_frame.png")
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 90, fos)
            }
            WidgetViewportStore.markRendered(context)
            outFile
        } finally {
            renderedTiles.forEach { tile ->
                tile.basemap?.recycle()
                tile.overlay?.recycle()
            }
            bitmap.recycle()
        }
    }

    internal data class TileRequest(
        val leftPx: Float,
        val topPx: Float,
        val basemapUrl: String,
        val overlayUrl: String?
    )

    internal fun buildTileRequestPlan(
        width: Int,
        height: Int,
        longitude: Double,
        latitude: Double,
        zoom: Int,
        basemapTemplate: String,
        overlayTemplate: String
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

        return buildList {
            for (tx in minTileX..maxTileX) {
                for (ty in minTileY..maxTileY) {
                    if (ty < 0 || ty > maxIndex) continue
                    val wrappedX = ((tx % (maxIndex + 1)) + (maxIndex + 1)) % (maxIndex + 1)
                    val left = ((tx - centerTileX) * TILE_SIZE + boundedWidth / 2.0).toFloat()
                    val top = ((ty - centerTileY) * TILE_SIZE + boundedHeight / 2.0).toFloat()
                    val overlayUrl = overlayTemplate.takeIf(String::isNotBlank)?.let {
                        formatTileUrl(it, boundedZoom, wrappedX, ty)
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
                            overlayUrl = overlayUrl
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
                AppServicesContainer.httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext null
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
}
