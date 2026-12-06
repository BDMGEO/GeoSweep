package com.geoauto.app.map

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.cos
import kotlin.math.tan

/** Canvas renderer for the location puck and geodesic distance rings in map snapshots. */
object WidgetLocationAndRingsDrawer {

    internal data class RingDrawingInput(
        val ringLabel: String,
        val radiusPx: Float
    )

    internal data class RingPathSegment(
        val points: List<Pair<Float, Float>>
    )

    internal data class ProjectedRing(
        val ringLabel: String,
        val segments: List<RingPathSegment>,
        val labelX: Float,
        val labelY: Float
    )

    internal fun buildRingDrawingInputs(
        latitude: Double,
        zoom: Int,
        tileSizePx: Int = 256
    ): List<RingDrawingInput> {
        require(latitude.isFinite() && latitude in -90.0..90.0)
        require(tileSizePx > 0)
        val boundedZoom = zoom.coerceIn(0, MAX_SUPPORTED_ZOOM)
        val latitudeRadians = Math.toRadians(latitude.coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT))
        val metersPerPixel =
            (2.0 * PI * EARTH_EQUATORIAL_RADIUS_METERS * cos(latitudeRadians)) /
                (tileSizePx.toDouble() * (1L shl boundedZoom))
        return RangeRingGeometryBuilder.DEFAULT_RINGS.mapNotNull { ring ->
            val radiusPx = (ring.meters / metersPerPixel).toFloat()
            if (radiusPx < MIN_VISIBLE_RING_RADIUS_PX) null
            else RingDrawingInput(ring.label, radiusPx)
        }
    }

    internal fun buildProjectedRings(
        centerPxX: Float,
        centerPxY: Float,
        latitude: Double,
        longitude: Double,
        zoom: Int,
        tileSizePx: Int = 256,
        rings: List<RangeRingSpec> = RangeRingGeometryBuilder.DEFAULT_RINGS
    ): List<ProjectedRing> {
        require(latitude.isFinite() && latitude in -90.0..90.0)
        require(longitude.isFinite() && longitude in -180.0..180.0)
        require(tileSizePx > 0)

        val boundedZoom = zoom.coerceIn(0, MAX_SUPPORTED_ZOOM)
        val worldPx = tileSizePx.toDouble() * (1L shl boundedZoom)
        val latitudeRadians = Math.toRadians(latitude.coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT))
        val metersPerPixel =
            (2.0 * PI * EARTH_EQUATORIAL_RADIUS_METERS * cos(latitudeRadians)) / worldPx
        val centerWorldX = lonToWorldPx(longitude, worldPx)
        val centerWorldY = latToWorldPx(latitude, worldPx)

        return rings.mapNotNull { ring ->
            val radiusPx = (ring.meters / metersPerPixel).toFloat()
            if (radiusPx < MIN_VISIBLE_RING_RADIUS_PX) return@mapNotNull null

            val segments = RangeRingGeometryBuilder.buildRingSegments(latitude, longitude, ring)
                .mapNotNull { segment ->
                    if (segment.isEmpty()) return@mapNotNull null
                    val repLon = segment[segment.size / 2].lon
                    val shiftPx = wrapShiftPx(repLon - longitude, worldPx)
                    val points = segment.map { vertex ->
                        val x = (centerPxX + (lonToWorldPx(vertex.lon, worldPx) + shiftPx - centerWorldX)).toFloat()
                        val y = (centerPxY + (latToWorldPx(vertex.lat, worldPx) - centerWorldY)).toFloat()
                        x to y
                    }
                    RingPathSegment(points)
                }

            val (labelLat, labelLon) = RangeRingGeometryBuilder.destinationPoint(
                latitude,
                longitude,
                ring.meters,
                0.0
            )
            val labelShiftPx = wrapShiftPx(labelLon - longitude, worldPx)
            val labelX = (centerPxX + (lonToWorldPx(labelLon, worldPx) + labelShiftPx - centerWorldX)).toFloat() + 6f
            val labelY = (centerPxY + (latToWorldPx(labelLat, worldPx) - centerWorldY)).toFloat() - 4f

            ProjectedRing(
                ringLabel = ring.label,
                segments = segments,
                labelX = labelX,
                labelY = labelY
            )
        }
    }

    private fun wrapShiftPx(lonDelta: Double, worldPx: Double): Double = when {
        lonDelta > 180.0 -> -worldPx
        lonDelta < -180.0 -> worldPx
        else -> 0.0
    }

    private fun lonToWorldPx(lon: Double, worldPx: Double): Double =
        ((lon + 180.0) / 360.0) * worldPx

    private fun latToWorldPx(lat: Double, worldPx: Double): Double {
        val latRad = Math.toRadians(lat.coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT))
        return (1.0 - asinh(tan(latRad)) / PI) / 2.0 * worldPx
    }

    fun drawRingsAndLocationPuck(
        canvas: Canvas,
        centerPxX: Float,
        centerPxY: Float,
        latitude: Double,
        zoom: Int,
        headingDegrees: Float,
        tileSizePx: Int = 256,
        longitude: Double = 0.0
    ) {
        require(latitude.isFinite() && latitude in -90.0..90.0)
        require(longitude.isFinite() && longitude in -180.0..180.0)
        require(headingDegrees.isFinite())
        require(tileSizePx > 0)

        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(210, 56, 189, 248)
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            pathEffect = DashPathEffect(floatArrayOf(10f, 6f), 0f)
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 18f
            setShadowLayer(3f, 0f, 1f, Color.BLACK)
        }

        for (ring in buildProjectedRings(centerPxX, centerPxY, latitude, longitude, zoom, tileSizePx)) {
            for (segment in ring.segments) {
                val points = segment.points
                if (points.size < 2) continue
                val ringPath = Path().apply {
                    moveTo(points.first().first, points.first().second)
                    for (index in 1 until points.size) {
                        lineTo(points[index].first, points[index].second)
                    }
                }
                canvas.drawPath(ringPath, ringPaint)
            }
            canvas.drawText(ring.ringLabel, ring.labelX, ring.labelY, labelPaint)
        }

        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(75, 56, 189, 248)
            style = Paint.Style.FILL
        }
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(2, 132, 199)
            style = Paint.Style.FILL
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }

        canvas.drawCircle(centerPxX, centerPxY, 18f, haloPaint)
        canvas.drawCircle(centerPxX, centerPxY, 8f, dotPaint)
        canvas.drawCircle(centerPxX, centerPxY, 8f, strokePaint)

        canvas.save()
        canvas.rotate(headingDegrees, centerPxX, centerPxY)
        val arrowPath = Path().apply {
            moveTo(centerPxX, centerPxY - 26f)
            lineTo(centerPxX + 9f, centerPxY - 13f)
            lineTo(centerPxX, centerPxY - 17f)
            lineTo(centerPxX - 9f, centerPxY - 13f)
            close()
        }
        canvas.drawPath(arrowPath, dotPaint)
        canvas.drawPath(arrowPath, strokePaint)
        canvas.restore()
    }

    private const val EARTH_EQUATORIAL_RADIUS_METERS = 6_378_137.0
    private const val MAX_MERCATOR_LAT = 85.05112878
    private const val MAX_SUPPORTED_ZOOM = 30
    private const val MIN_VISIBLE_RING_RADIUS_PX = 10f
}
