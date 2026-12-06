package com.geoauto.app.map

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.PI
import kotlin.math.cos

/** Canvas renderer for the location puck and geodesic distance rings in map snapshots. */
object WidgetLocationAndRingsDrawer {

    internal data class RingDrawingInput(
        val ringLabel: String,
        val radiusPx: Float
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

    fun drawRingsAndLocationPuck(
        canvas: Canvas,
        centerPxX: Float,
        centerPxY: Float,
        latitude: Double,
        zoom: Int,
        headingDegrees: Float,
        tileSizePx: Int = 256
    ) {
        require(latitude.isFinite() && latitude in -90.0..90.0)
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

        for (ring in buildRingDrawingInputs(latitude, zoom, tileSizePx)) {
            canvas.drawCircle(centerPxX, centerPxY, ring.radiusPx, ringPaint)
            canvas.drawText(
                ring.ringLabel,
                centerPxX + 6f,
                centerPxY - ring.radiusPx - 4f,
                labelPaint
            )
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
