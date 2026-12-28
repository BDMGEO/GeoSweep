package com.geoauto.app.widget

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint

/**
 * Overlay drawing helper for WidgetSnapshotRenderer.
 * Evaluates showRangeRings and showBlueLocationDot independently so users can
 * disable concentric buffer rings while keeping only the clean blue location dot.
 */
object WidgetLocationOverlayRenderer {

    fun drawOverlays(
        canvas: Canvas,
        centerX: Float,
        centerY: Float,
        density: Float,
        showRangeRings: Boolean,
        showBlueLocationDot: Boolean,
        drawRangeRings: () -> Unit,
    ) {
        if (showRangeRings) {
            drawRangeRings()
        }
        if (showBlueLocationDot) {
            drawBlueLocationDot(canvas, centerX, centerY, density)
        }
    }

    private fun drawBlueLocationDot(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        density: Float,
    ) {
        // Outer translucent halo (#38BDF8 @ 28% alpha)
        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.argb(72, 56, 189, 248)
        }
        canvas.drawCircle(cx, cy, 16f * density, haloPaint)

        // Crisp white border ring
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.WHITE
        }
        canvas.drawCircle(cx, cy, 8f * density, borderPaint)

        // Inner GeoSweep cyan/blue core (#38BDF8)
        val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.rgb(56, 189, 248)
        }
        canvas.drawCircle(cx, cy, 6f * density, corePaint)
    }
}
