package com.geoauto.app.map

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sinh
import kotlin.math.tan

/**
 * Draws bundled offline vector geographic boundaries (`assets/widget_boundaries.bin`:
 * world coastlines, major lakes, international borders, state/province borders, and
 * US county lines at zoom >= 7) directly overtop of the widget's raster radar or
 * active imagery layer on a jet-black canvas.
 */
object WidgetBoundaryOverlayDrawer {

    private const val ASSET_FILE_NAME = "widget_boundaries.bin"
    private const val HEADER_BYTES = 9
    private const val RECORD_HEADER_BYTES = 11

    const val TIER_COAST_AND_LAKES = 0
    const val TIER_COUNTRY_BORDER = 1
    const val TIER_STATE_PROVINCE_BORDER = 2
    const val TIER_COUNTY_BORDER = 3

    private const val COUNTY_MIN_ZOOM = 7
    private const val STATE_MIN_ZOOM = 3

    private const val COLOR_HALO_STRONG = 0xD9000000.toInt()
    private const val COLOR_HALO_SOFT = 0xAA000000.toInt()
    private const val COLOR_COAST_AND_COUNTRY = 0xFFE2E8F0.toInt()
    private const val COLOR_STATE_PROVINCE = 0xFFCBD5E1.toInt()
    private const val COLOR_COUNTY = 0xFF64748B.toInt()

    @Volatile
    private var cachedAssetBytes: ByteArray? = null

    fun drawBoundaries(
        context: Context,
        canvas: Canvas,
        width: Int,
        height: Int,
        centerLatitude: Double,
        centerLongitude: Double,
        zoom: Int,
        tileSizePx: Int = 256
    ) {
        val bytes = loadAssetBytes(context) ?: return
        if (bytes.isEmpty()) return
        drawBoundariesFromBytes(
            bytes = bytes,
            canvas = canvas,
            width = width,
            height = height,
            centerLatitude = centerLatitude,
            centerLongitude = centerLongitude,
            zoom = zoom,
            tileSizePx = tileSizePx
        )
    }

    internal fun drawBoundariesFromBytes(
        bytes: ByteArray,
        canvas: Canvas,
        width: Int,
        height: Int,
        centerLatitude: Double,
        centerLongitude: Double,
        zoom: Int,
        tileSizePx: Int = 256
    ): Int {
        val projected = projectVisiblePolylines(
            bytes = bytes,
            width = width,
            height = height,
            centerLatitude = centerLatitude,
            centerLongitude = centerLongitude,
            zoom = zoom,
            tileSizePx = tileSizePx
        )
        if (projected.isEmpty()) return 0

        val countyPath = Path()
        val statePath = Path()
        val primaryPath = Path()
        var hasCounty = false
        var hasState = false
        var hasPrimary = false

        for (poly in projected) {
            val targetPath = when (poly.tier) {
                TIER_COUNTY_BORDER -> {
                    hasCounty = true
                    countyPath
                }
                TIER_STATE_PROVINCE_BORDER -> {
                    hasState = true
                    statePath
                }
                else -> {
                    hasPrimary = true
                    primaryPath
                }
            }
            val pts = poly.screenPointsXY
            if (pts.size >= 4) {
                targetPath.moveTo(pts[0], pts[1])
                var idx = 2
                while (idx + 1 < pts.size) {
                    targetPath.lineTo(pts[idx], pts[idx + 1])
                    idx += 2
                }
            }
        }

        fun strokePaint(color: Int, strokeWidth: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            this.strokeWidth = strokeWidth
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        if (hasCounty) {
            canvas.drawPath(countyPath, strokePaint(COLOR_HALO_SOFT, 2.2f))
            canvas.drawPath(countyPath, strokePaint(COLOR_COUNTY, 0.9f))
        }
        if (hasState) {
            canvas.drawPath(statePath, strokePaint(COLOR_HALO_STRONG, 3.0f))
            canvas.drawPath(statePath, strokePaint(COLOR_STATE_PROVINCE, 1.35f))
        }
        if (hasPrimary) {
            canvas.drawPath(primaryPath, strokePaint(COLOR_HALO_STRONG, 3.4f))
            canvas.drawPath(primaryPath, strokePaint(COLOR_COAST_AND_COUNTRY, 1.6f))
        }
        return projected.size
    }

    internal data class ProjectedPolyline(
        val tier: Int,
        val screenPointsXY: FloatArray
    )

    internal fun projectVisiblePolylines(
        bytes: ByteArray,
        width: Int,
        height: Int,
        centerLatitude: Double,
        centerLongitude: Double,
        zoom: Int,
        tileSizePx: Int = 256
    ): List<ProjectedPolyline> {
        if (bytes.size < HEADER_BYTES || width <= 0 || height <= 0) return emptyList()
        if (bytes[0] != 'G'.code.toByte() ||
            bytes[1] != 'S'.code.toByte() ||
            bytes[2] != 'W'.code.toByte() ||
            bytes[3] != 'B'.code.toByte()
        ) {
            return emptyList()
        }
        val version = bytes[4].toInt() and 0xFF
        if (version != 1) return emptyList()

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val recordCount = buf.getInt(5)
        if (recordCount <= 0 || recordCount > 100_000) return emptyList()

        val boundedZoom = zoom.coerceIn(2, 17)
        val worldTiles = (1 shl boundedZoom).toDouble()
        val centerTileX = lonToTileX(centerLongitude, boundedZoom)
        val centerTileY = latToTileY(centerLatitude, boundedZoom)

        val marginPx = 16.0
        val halfTilesX = (width + marginPx * 2.0) / (2.0 * tileSizePx)
        val halfTilesY = (height + marginPx * 2.0) / (2.0 * tileSizePx)

        val minTileY = (centerTileY - halfTilesY).coerceIn(0.0, worldTiles)
        val maxTileY = (centerTileY + halfTilesY).coerceIn(0.0, worldTiles)
        val viewMaxLat = tileYToLat(minTileY, boundedZoom)
        val viewMinLat = tileYToLat(maxTileY, boundedZoom)
        val viewMinLatCDeg = floor(viewMinLat * 100.0).toInt().coerceIn(-9000, 9000)
        val viewMaxLatCDeg = ceil(viewMaxLat * 100.0).toInt().coerceIn(-9000, 9000)

        val rawMinLon = tileXToLon(centerTileX - halfTilesX, boundedZoom)
        val rawMaxLon = tileXToLon(centerTileX + halfTilesX, boundedZoom)

        // Build up to three world-wrap windows (-360, 0, +360) intersecting [-180, 180].
        data class LonWindow(val minLonCDeg: Int, val maxLonCDeg: Int, val tileOffset: Double)
        val lonWindows = ArrayList<LonWindow>(3)
        for (shift in -1..1) {
            val shiftedMin = rawMinLon + shift * 360.0
            val shiftedMax = rawMaxLon + shift * 360.0
            if (shiftedMax < -180.0 || shiftedMin > 180.0) continue
            val clampedMin = floor(shiftedMin.coerceAtLeast(-180.0) * 100.0).toInt().coerceIn(-18000, 18000)
            val clampedMax = ceil(shiftedMax.coerceAtMost(180.0) * 100.0).toInt().coerceIn(-18000, 18000)
            // shift == +1 means raw viewport crossed < -180, so +180E features draw at tileX - worldTiles.
            val tileOffset = -shift * worldTiles
            lonWindows.add(LonWindow(clampedMin, clampedMax, tileOffset))
        }
        if (lonWindows.isEmpty()) return emptyList()

        val halfW = width / 2.0
        val halfH = height / 2.0
        val out = ArrayList<ProjectedPolyline>(128)
        var pos = HEADER_BYTES

        for (i in 0 until recordCount) {
            if (pos + RECORD_HEADER_BYTES > bytes.size) break
            val tier = bytes[pos].toInt() and 0xFF
            val rMinLon = buf.getShort(pos + 1).toInt()
            val rMinLat = buf.getShort(pos + 3).toInt()
            val rMaxLon = buf.getShort(pos + 5).toInt()
            val rMaxLat = buf.getShort(pos + 7).toInt()
            val pointCount = buf.getShort(pos + 9).toInt() and 0xFFFF
            pos += RECORD_HEADER_BYTES

            if (pointCount < 2) break
            val payloadBytes = 8 + (pointCount - 1) * 4
            if (pos + payloadBytes > bytes.size) break

            val tierVisible = when (tier) {
                TIER_COUNTY_BORDER -> boundedZoom >= COUNTY_MIN_ZOOM
                TIER_STATE_PROVINCE_BORDER -> boundedZoom >= STATE_MIN_ZOOM
                else -> true
            }
            if (!tierVisible || rMaxLat < viewMinLatCDeg || rMinLat > viewMaxLatCDeg) {
                pos += payloadBytes
                continue
            }

            var anyWindowOverlap = false
            for (wIdx in 0 until lonWindows.size) {
                val w = lonWindows[wIdx]
                if (rMaxLon >= w.minLonCDeg && rMinLon <= w.maxLonCDeg) {
                    anyWindowOverlap = true
                    break
                }
            }
            if (!anyWindowOverlap) {
                pos += payloadBytes
                continue
            }

            for (wIdx in 0 until lonWindows.size) {
                val w = lonWindows[wIdx]
                if (rMaxLon < w.minLonCDeg || rMinLon > w.maxLonCDeg) continue

                var lonE4 = buf.getInt(pos)
                var latE4 = buf.getInt(pos + 4)
                var cursor = pos + 8
                val coords = FloatArray(pointCount * 2)
                var outLen = 0
                var prevX = Float.NaN
                var prevY = Float.NaN

                for (ptIdx in 0 until pointCount) {
                    if (ptIdx > 0) {
                        lonE4 += buf.getShort(cursor).toInt()
                        latE4 += buf.getShort(cursor + 2).toInt()
                        cursor += 4
                    }
                    val lon = lonE4 / 10_000.0
                    val lat = latE4 / 10_000.0
                    val tx = lonToTileX(lon, boundedZoom) + w.tileOffset
                    val ty = latToTileY(lat, boundedZoom)
                    val px = ((tx - centerTileX) * tileSizePx + halfW).toFloat()
                    val py = ((ty - centerTileY) * tileSizePx + halfH).toFloat()
                    // Sub-pixel decimation to keep Canvas paths lean at low zoom
                    if (outLen == 0 || ptIdx == pointCount - 1 ||
                        kotlin.math.abs(px - prevX) >= 0.6f || kotlin.math.abs(py - prevY) >= 0.6f
                    ) {
                        coords[outLen++] = px
                        coords[outLen++] = py
                        prevX = px
                        prevY = py
                    }
                }
                if (outLen >= 4) {
                    val trimmed = if (outLen == coords.size) coords else coords.copyOf(outLen)
                    out.add(ProjectedPolyline(tier = tier, screenPointsXY = trimmed))
                }
            }
            pos += payloadBytes
        }
        return out
    }

    private fun loadAssetBytes(context: Context): ByteArray? {
        cachedAssetBytes?.let { return it }
        return synchronized(this) {
            cachedAssetBytes?.let { return@synchronized it }
            runCatching {
                context.applicationContext.assets.open(ASSET_FILE_NAME).use { it.readBytes() }
            }.getOrNull()?.also { loaded ->
                cachedAssetBytes = loaded
            }
        }
    }

    private fun lonToTileX(lon: Double, zoom: Int): Double =
        com.geoauto.app.geo.WebMercator.lonToWorld(lon, (1 shl zoom).toDouble())

    private fun tileXToLon(tileX: Double, zoom: Int): Double =
        com.geoauto.app.geo.WebMercator.worldToLon(tileX, (1 shl zoom).toDouble())

    private fun latToTileY(lat: Double, zoom: Int): Double =
        com.geoauto.app.geo.WebMercator.latToWorld(lat, (1 shl zoom).toDouble(), maxLat = 85.0511)

    private fun tileYToLat(tileY: Double, zoom: Int): Double =
        com.geoauto.app.geo.WebMercator.worldToLat(tileY, (1 shl zoom).toDouble())
}
