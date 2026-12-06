package com.geoauto.app.map

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Companion Canvas drawer for HomeScreenWidget-Module (WidgetSnapshotRenderer)
 * so the home-screen widget renders identical 1 mi, 2.5 mi, and 5 mi concentric
 * rings plus the blue location dot and directional heading arrow.
 */
object WidgetLocationAndRingsDrawer {

    fun drawRingsAndLocationPuck(
        canvas: Canvas,
        centerPxX: Float,
        centerPxY: Float,
        latitude: Double,
        zoom: Int,
        headingDegrees: Float,
        tileSizePx: Int = 256
    ) {
        // Meters per pixel in Web Mercator at given latitude and zoom
        val metersPerPixel = (156543.03392 * cos(Math.toRadians(latitude))) / (1 shl zoom)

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

        for (ring in RangeRingGeometryBuilder.DEFAULT_RINGS) {
            val radiusPx = (ring.meters / metersPerPixel).toFloat()
            if (radiusPx < 10f) continue
            canvas.drawCircle(centerPxX, centerPxY, radiusPx, ringPaint)
            canvas.drawText(
                ring.label,
                centerPxX + 6f,
                centerPxY - radiusPx - 4f,
                labelPaint
            )
        }

        // Outer halo + blue dot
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

        // Rotated directional arrow outside the blue dot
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
}
