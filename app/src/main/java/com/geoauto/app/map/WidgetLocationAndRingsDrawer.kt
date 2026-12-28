package com.geoauto.app.map

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import com.geoauto.app.config.MeasurementSystem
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
        tileSizePx: Int = 256,
        unitSystem: MeasurementSystem = MeasurementSystem.IMPERIAL
    ): List<RingDrawingInput> {
        require(latitude.isFinite() && latitude in -90.0..90.0)
        require(tileSizePx > 0)
        val boundedZoom = zoom.coerceIn(0, MAX_SUPPORTED_ZOOM)
        val latitudeRadians = Math.toRadians(latitude.coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT))
        val metersPerPixel =
            (2.0 * PI * EARTH_EQUATORIAL_RADIUS_METERS * cos(latitudeRadians)) /
                (tileSizePx.toDouble() * (1L shl boundedZoom))
        return RangeRingGeometryBuilder.ringsFor(unitSystem).mapNotNull { ring ->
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
                300.0
            )
            val labelShiftPx = wrapShiftPx(labelLon - longitude, worldPx)
            val labelX = (centerPxX + (lonToWorldPx(labelLon, worldPx) + labelShiftPx - centerWorldX)).toFloat()
            val labelY = (centerPxY + (latToWorldPx(labelLat, worldPx) - centerWorldY)).toFloat()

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
        longitude: Double = 0.0,
        unitSystem: MeasurementSystem = MeasurementSystem.IMPERIAL
    ) {
        require(latitude.isFinite() && latitude in -90.0..90.0)
        require(longitude.isFinite() && longitude in -180.0..180.0)
        require(headingDegrees.isFinite())
        require(tileSizePx > 0)

        val casingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(110, 15, 23, 42) // SweepSlate900 (#0F172A) contrast casing
            style = Paint.Style.STROKE
            strokeWidth = 4.2f
        }
        val ringPaints = listOf(
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(235, 56, 189, 248) // SweepCyan400 (#38BDF8) @ 0.92
                style = Paint.Style.STROKE
                strokeWidth = 2.6f
            },
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(214, 56, 189, 248) // SweepCyan400 (#38BDF8) @ 0.84
                style = Paint.Style.STROKE
                strokeWidth = 2.3f
                pathEffect = DashPathEffect(floatArrayOf(14f, 8f), 0f)
            },
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(189, 56, 189, 248) // SweepCyan400 (#38BDF8) @ 0.74
                style = Paint.Style.STROKE
                strokeWidth = 2.1f
                pathEffect = DashPathEffect(floatArrayOf(11f, 8f), 0f)
            }
        )
        val labelHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42) // SweepSlate900 (#0F172A)
            textSize = 18f
            textAlign = Paint.Align.CENTER
            style = Paint.Style.STROKE
            strokeWidth = 4.5f
            strokeJoin = Paint.Join.ROUND
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(56, 189, 248) // Same SweepCyan400 blue as ring lines
            textSize = 18f
            textAlign = Paint.Align.CENTER
            style = Paint.Style.FILL
        }

        val projectedRings = buildProjectedRings(
            centerPxX, centerPxY, latitude, longitude, zoom, tileSizePx,
            rings = RangeRingGeometryBuilder.ringsFor(unitSystem)
        )
        projectedRings.forEachIndexed { ringIdx, ring ->
            val ringPaint = ringPaints[ringIdx.coerceIn(0, ringPaints.lastIndex)]
            for (segment in ring.segments) {
                val points = segment.points
                if (points.size < 2) continue
                val ringPath = Path().apply {
                    moveTo(points.first().first, points.first().second)
                    for (index in 1 until points.size) {
                        lineTo(points[index].first, points[index].second)
                    }
                }
                canvas.drawPath(ringPath, casingPaint)
                canvas.drawPath(ringPath, ringPaint)
            }
            val textBaselineY = ring.labelY - (labelPaint.ascent() + labelPaint.descent()) / 2f
            canvas.drawText(ring.ringLabel, ring.labelX, textBaselineY, labelHaloPaint)
            canvas.drawText(ring.ringLabel, ring.labelX, textBaselineY, labelPaint)
        }

        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(72, 56, 189, 248) // SweepCyan400 (#38BDF8) @ 0.28
            style = Paint.Style.FILL
        }
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(2, 132, 199) // SweepBlue600 (#0284C7)
            style = Paint.Style.FILL
        }
        val arrowStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 4.5f
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        val dotStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 3.2f
        }

        canvas.drawCircle(centerPxX, centerPxY, 18f, haloPaint)

        canvas.save()
        canvas.rotate(headingDegrees, centerPxX, centerPxY)
        val arrowPath = Path().apply {
            moveTo(centerPxX, centerPxY - 29f)
            lineTo(centerPxX + 10.5f, centerPxY - 13f)
            lineTo(centerPxX, centerPxY - 17f)
            lineTo(centerPxX - 10.5f, centerPxY - 13f)
            close()
        }
        canvas.drawPath(arrowPath, arrowStrokePaint)
        canvas.drawPath(arrowPath, dotPaint)
        canvas.restore()

        canvas.drawCircle(centerPxX, centerPxY, 9f, dotPaint)
        canvas.drawCircle(centerPxX, centerPxY, 9f, dotStrokePaint)
    }

    /** Draws only the geodesic range rings and labels without the location puck/arrow. */
    fun drawRingsOnly(
        canvas: Canvas,
        centerPxX: Float,
        centerPxY: Float,
        latitude: Double,
        zoom: Int,
        tileSizePx: Int = 256,
        longitude: Double = 0.0,
        unitSystem: MeasurementSystem = MeasurementSystem.IMPERIAL
    ) {
        require(latitude.isFinite() && latitude in -90.0..90.0)
        require(longitude.isFinite() && longitude in -180.0..180.0)
        require(tileSizePx > 0)

        val casingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(110, 15, 23, 42)
            style = Paint.Style.STROKE
            strokeWidth = 4.2f
        }
        val ringPaints = listOf(
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(235, 56, 189, 248)
                style = Paint.Style.STROKE
                strokeWidth = 2.6f
            },
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(214, 56, 189, 248)
                style = Paint.Style.STROKE
                strokeWidth = 2.3f
                pathEffect = DashPathEffect(floatArrayOf(14f, 8f), 0f)
            },
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(189, 56, 189, 248)
                style = Paint.Style.STROKE
                strokeWidth = 2.1f
                pathEffect = DashPathEffect(floatArrayOf(11f, 8f), 0f)
            }
        )
        val labelHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = 18f
            textAlign = Paint.Align.CENTER
            style = Paint.Style.STROKE
            strokeWidth = 4.5f
            strokeJoin = Paint.Join.ROUND
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(56, 189, 248)
            textSize = 18f
            textAlign = Paint.Align.CENTER
            style = Paint.Style.FILL
        }

        val projectedRings = buildProjectedRings(
            centerPxX, centerPxY, latitude, longitude, zoom, tileSizePx,
            rings = RangeRingGeometryBuilder.ringsFor(unitSystem)
        )
        projectedRings.forEachIndexed { ringIdx, ring ->
            val ringPaint = ringPaints[ringIdx.coerceIn(0, ringPaints.lastIndex)]
            for (segment in ring.segments) {
                val points = segment.points
                if (points.size < 2) continue
                val ringPath = Path().apply {
                    moveTo(points.first().first, points.first().second)
                    for (index in 1 until points.size) {
                        lineTo(points[index].first, points[index].second)
                    }
                }
                canvas.drawPath(ringPath, casingPaint)
                canvas.drawPath(ringPath, ringPaint)
            }
            val textBaselineY = ring.labelY - (labelPaint.ascent() + labelPaint.descent()) / 2f
            canvas.drawText(ring.ringLabel, ring.labelX, textBaselineY, labelHaloPaint)
            canvas.drawText(ring.ringLabel, ring.labelX, textBaselineY, labelPaint)
        }
    }

    private const val EARTH_EQUATORIAL_RADIUS_METERS = 6_378_137.0
    private const val MAX_MERCATOR_LAT = 85.05112878
    private const val MAX_SUPPORTED_ZOOM = 30
    private const val MIN_VISIBLE_RING_RADIUS_PX = 10f
}
