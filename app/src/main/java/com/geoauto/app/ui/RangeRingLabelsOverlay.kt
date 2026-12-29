package com.geoauto.app.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.map.RangeRingGeometryBuilder
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap

@Composable
internal fun RangeRingLabelsOverlay(
    map: MapLibreMap,
    latitude: Double,
    longitude: Double,
    unitSystem: MeasurementSystem,
    isDarkTheme: Boolean,
    cameraProjectionTick: () -> Long,
) {
    if (!latitude.isFinite() || !longitude.isFinite()) return
    val rings = remember(unitSystem) { RangeRingGeometryBuilder.ringsFor(unitSystem) }
    val placements = remember(latitude, longitude, rings) {
        RangeRingGeometryBuilder.buildRingLabelPlacements(latitude, longitude, rings)
    }
    val textColorInt = if (isDarkTheme) android.graphics.Color.rgb(56, 189, 248) else android.graphics.Color.rgb(2, 132, 199)
    val haloColorInt = if (isDarkTheme) android.graphics.Color.rgb(15, 23, 42) else android.graphics.Color.WHITE
    val typeface = remember { Typeface.create("sans-serif-medium", Typeface.BOLD) }
    val density = LocalDensity.current
    val textSizePx = with(density) { 13.sp.toPx() }
    val haloWidthPx = with(density) { 3.5.dp.toPx() }
    val minRadiusPx = with(density) { 24.dp.toPx() }
    val marginX = with(density) { 80.dp.toPx() }
    val marginY = with(density) { 32.dp.toPx() }
    val haloPaint = remember(haloColorInt, typeface, textSizePx, haloWidthPx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = haloColorInt
            textSize = textSizePx
            this.typeface = typeface
            fontFeatureSettings = "tnum"
            textAlign = Paint.Align.CENTER
            style = Paint.Style.STROKE
            strokeWidth = haloWidthPx
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
    }
    val textPaint = remember(textColorInt, typeface, textSizePx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColorInt
            textSize = textSizePx
            this.typeface = typeface
            fontFeatureSettings = "tnum"
            textAlign = Paint.Align.CENTER
            style = Paint.Style.FILL
        }
    }
    val baselineOffset = remember(textPaint) {
        val fm = textPaint.fontMetrics
        -(fm.ascent + fm.descent) / 2f
    }
    val centerLatLng = remember(latitude, longitude) { LatLng(latitude, longitude) }
    val placementLatLngs = remember(placements) {
        placements.map { LatLng(it.latitude, it.longitude) }
    }

    Canvas(modifier = Modifier.fillMaxSize()) {
        // Read projection tick inside draw scope so pan/zoom updates screen coordinates without recomposition.
        @Suppress("UNUSED_VARIABLE")
        val tick = cameraProjectionTick()

        val centerPx = map.projection.toScreenLocation(centerLatLng)

        drawIntoCanvas { canvas ->
            val nativeCanvas = canvas.nativeCanvas
            for (i in placements.indices) {
                val placement = placements[i]
                val pt = map.projection.toScreenLocation(placementLatLngs[i])
                val distPx = kotlin.math.hypot(pt.x - centerPx.x, pt.y - centerPx.y)
                if (distPx < minRadiusPx) continue
                if (pt.x < -marginX || pt.x > size.width + marginX ||
                    pt.y < -marginY || pt.y > size.height + marginY
                ) {
                    continue
                }
                val baselineY = pt.y + baselineOffset
                nativeCanvas.drawText(placement.label, pt.x, baselineY, haloPaint)
                nativeCanvas.drawText(placement.label, pt.x, baselineY, textPaint)
            }
        }
    }
}
