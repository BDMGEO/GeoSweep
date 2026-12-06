package com.geoauto.app.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.geoauto.app.data.LiveGeoRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sinh
import kotlin.math.tan

/**
 * Offscreen Web Mercator (EPSG:3857) tile compositor for the home-screen Glance widget.
 * Composites basemap tiles + OGC API - Tiles ({z}/{y}/{x}) overlays + GPS puck + timestamp
 * onto a PNG in cacheDir without touching OpenGL / MapLibre contexts.
 */
object WidgetSnapshotRenderer {

    private const val TILE_SIZE = 256
    private const val BASEMAP_XYZ_TEMPLATE = "https://tile.openstreetmap.org/{z}/{x}/{y}.png"

    var sharedHttpClient: OkHttpClient = OkHttpClient()

    suspend fun renderToCacheFile(context: Context): File = withContext(Dispatchers.IO) {
        val viewport = WidgetViewportStore.get(context)
        val liveState = LiveGeoRepository.state.value

        val width = viewport.widthPx.coerceIn(240, 1080)
        val height = viewport.heightPx.coerceIn(180, 960)
        val zoom = viewport.zoom.coerceIn(2, 17)

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(24, 30, 38))

        val centerTileX = lonToTileX(viewport.longitude, zoom)
        val centerTileY = latToTileY(viewport.latitude, zoom)

        val halfTilesX = (width / (2.0 * TILE_SIZE)) + 1.0
        val halfTilesY = (height / (2.0 * TILE_SIZE)) + 1.0

        val minTileX = floor(centerTileX - halfTilesX).toInt()
        val maxTileX = floor(centerTileX + halfTilesX).toInt()
        val minTileY = floor(centerTileY - halfTilesY).toInt()
        val maxTileY = floor(centerTileY + halfTilesY).toInt()
        val maxIndex = (1 shl zoom) - 1

        val overlayPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            alpha = (0.65f * 255).toInt()
        }

        for (tx in minTileX..maxTileX) {
            for (ty in minTileY..maxTileY) {
                if (ty < 0 || ty > maxIndex) continue
                val wrappedX = ((tx % (maxIndex + 1)) + (maxIndex + 1)) % (maxIndex + 1)

                val left = ((tx - centerTileX) * TILE_SIZE + width / 2.0).toFloat()
                val top = ((ty - centerTileY) * TILE_SIZE + height / 2.0).toFloat()
                val destRect = RectF(left, top, left + TILE_SIZE, top + TILE_SIZE)

                // 1. Basemap tile ({z}/{x}/{y})
                val baseUrl = BASEMAP_XYZ_TEMPLATE
                    .replace("{z}", zoom.toString())
                    .replace("{x}", wrappedX.toString())
                    .replace("{y}", ty.toString())
                fetchTileBitmap(baseUrl)?.let { baseTile ->
                    canvas.drawBitmap(baseTile, null, destRect, null)
                    baseTile.recycle()
                }

                // 2. OGC API - Tiles overlay ({z}/{y}/{x} -> tileMatrix/tileRow/tileCol)
                val ogcTemplate = liveState.ogcTileTemplateUrl
                if (ogcTemplate.isNotBlank()) {
                    val ogcUrl = ogcTemplate
                        .replace("{z}", zoom.toString())
                        .replace("{y}", ty.toString())
                        .replace("{x}", wrappedX.toString())
                    fetchTileBitmap(ogcUrl)?.let { ogcTile ->
                        canvas.drawBitmap(ogcTile, null, destRect, overlayPaint)
                        ogcTile.recycle()
                    }
                }
            }
        }

        // 3. Draw current GPS location puck relative to viewport
        val gpsTileX = lonToTileX(liveState.longitude, zoom)
        val gpsTileY = latToTileY(liveState.latitude, zoom)
        val gpsPxX = ((gpsTileX - centerTileX) * TILE_SIZE + width / 2.0).toFloat()
        val gpsPxY = ((gpsTileY - centerTileY) * TILE_SIZE + height / 2.0).toFloat()

        if (gpsPxX in 0f..width.toFloat() && gpsPxY in 0f..height.toFloat()) {
            val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(75, 56, 189, 248)
                style = Paint.Style.FILL
            }
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(14, 165, 233)
                style = Paint.Style.FILL
            }
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.STROKE
                strokeWidth = 3f
            }
            canvas.drawCircle(gpsPxX, gpsPxY, 18f, haloPaint)
            canvas.drawCircle(gpsPxX, gpsPxY, 8f, dotPaint)
            canvas.drawCircle(gpsPxX, gpsPxY, 8f, strokePaint)
        }

        // 4. Draw subtle bottom-left timestamp stamp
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
        bitmap.recycle()
        WidgetViewportStore.markRendered(context)
        outFile
    }

    private fun fetchTileBitmap(url: String): Bitmap? {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "GeoAutoMap-AndroidWidget/0.1")
                .build()
            sharedHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val bytes = resp.body?.bytes() ?: return null
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun lonToTileX(lon: Double, zoom: Int): Double {
        return (lon + 180.0) / 360.0 * (1 shl zoom)
    }

    private fun latToTileY(lat: Double, zoom: Int): Double {
        val latRad = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
        return (1.0 - asinh(tan(latRad)) / PI) / 2.0 * (1 shl zoom)
    }
}
