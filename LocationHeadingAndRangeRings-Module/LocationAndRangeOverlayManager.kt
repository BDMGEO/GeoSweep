package com.geoauto.app.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.location.Location
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource

/**
 * Installs and updates MapLibre Native layers for:
 *  - Concentric geodesic range rings (1 mi, 2.5 mi, 5 mi) + distance labels
 *  - Blue current-location dot with white halo
 *  - Directional heading arrow rotated by live compass / GPS course
 */
object LocationAndRangeOverlayManager {

    private const val SRC_RINGS = "geoauto-range-rings-src"
    private const val SRC_RING_LABELS = "geoauto-range-labels-src"
    private const val SRC_USER_LOC = "geoauto-user-loc-src"

    private const val LAYER_RINGS_LINE = "geoauto-range-rings-line"
    private const val LAYER_RING_LABELS = "geoauto-range-labels-symbol"
    private const val LAYER_USER_HALO = "geoauto-user-halo-circle"
    private const val LAYER_USER_DOT = "geoauto-user-dot-circle"
    private const val LAYER_USER_ARROW = "geoauto-user-arrow-symbol"

    private const val ICON_HEADING_ARROW = "geoauto-heading-arrow-icon"

    private var lastRingCenterLat: Double = Double.NaN
    private var lastRingCenterLon: Double = Double.NaN

    fun installLayers(style: Style) {
        if (style.getImage(ICON_HEADING_ARROW) == null) {
            style.addImage(ICON_HEADING_ARROW, createHeadingArrowBitmap())
        }

        if (style.getSource(SRC_RINGS) == null) {
            style.addSource(GeoJsonSource(SRC_RINGS))
        }
        if (style.getSource(SRC_RING_LABELS) == null) {
            style.addSource(GeoJsonSource(SRC_RING_LABELS))
        }
        if (style.getSource(SRC_USER_LOC) == null) {
            style.addSource(GeoJsonSource(SRC_USER_LOC))
        }

        // 1. Concentric range ring outlines (1 mi, 2.5 mi, 5 mi)
        if (style.getLayer(LAYER_RINGS_LINE) == null) {
            style.addLayer(
                LineLayer(LAYER_RINGS_LINE, SRC_RINGS).apply {
                    setProperties(
                        PropertyFactory.lineColor("#38BDF8"),
                        PropertyFactory.lineWidth(2.0f),
                        PropertyFactory.lineOpacity(0.85f),
                        PropertyFactory.lineDasharray(arrayOf(3f, 2f))
                    )
                }
            )
        }

        // 2. Range ring distance labels ("1 mi", "2.5 mi", "5 mi")
        if (style.getLayer(LAYER_RING_LABELS) == null) {
            style.addLayer(
                SymbolLayer(LAYER_RING_LABELS, SRC_RING_LABELS).apply {
                    setProperties(
                        PropertyFactory.textField(Expression.get("label")),
                        PropertyFactory.textSize(11.5f),
                        PropertyFactory.textColor("#E0F2FE"),
                        PropertyFactory.textHaloColor("#0F172A"),
                        PropertyFactory.textHaloWidth(1.5f),
                        PropertyFactory.textAnchor(Property.TEXT_ANCHOR_BOTTOM),
                        PropertyFactory.textOffset(arrayOf(0f, -0.35f)),
                        PropertyFactory.textAllowOverlap(true),
                        PropertyFactory.textIgnorePlacement(true)
                    )
                }
            )
        }

        // 3. Outer soft blue accuracy/glow halo
        if (style.getLayer(LAYER_USER_HALO) == null) {
            style.addLayer(
                CircleLayer(LAYER_USER_HALO, SRC_USER_LOC).apply {
                    setProperties(
                        PropertyFactory.circleRadius(18f),
                        PropertyFactory.circleColor("#38BDF8"),
                        PropertyFactory.circleOpacity(0.28f)
                    )
                }
            )
        }

        // 4. Solid blue current-location dot with crisp white border
        if (style.getLayer(LAYER_USER_DOT) == null) {
            style.addLayer(
                CircleLayer(LAYER_USER_DOT, SRC_USER_LOC).apply {
                    setProperties(
                        PropertyFactory.circleRadius(7.5f),
                        PropertyFactory.circleColor("#0284C7"),
                        PropertyFactory.circleStrokeWidth(2.5f),
                        PropertyFactory.circleStrokeColor("#FFFFFF")
                    )
                }
            )
        }

        // 5. Directional heading arrow pointer anchored ahead of the blue dot
        if (style.getLayer(LAYER_USER_ARROW) == null) {
            style.addLayer(
                SymbolLayer(LAYER_USER_ARROW, SRC_USER_LOC).apply {
                    setProperties(
                        PropertyFactory.iconImage(ICON_HEADING_ARROW),
                        PropertyFactory.iconSize(0.85f),
                        PropertyFactory.iconRotate(Expression.get("heading")),
                        PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                        PropertyFactory.iconAllowOverlap(true),
                        PropertyFactory.iconIgnorePlacement(true)
                    )
                }
            )
        }

        // Force ring regeneration on next update after style reload
        lastRingCenterLat = Double.NaN
        lastRingCenterLon = Double.NaN
    }

    fun updateLocationAndRings(
        style: Style,
        latitude: Double,
        longitude: Double,
        headingDegrees: Float,
        showRings: Boolean = true
    ) {
        // Update blue dot + heading arrow on every tick
        style.getSourceAs<GeoJsonSource>(SRC_USER_LOC)?.setGeoJson(
            RangeRingGeometryBuilder.buildLocationPointGeoJson(latitude, longitude, headingDegrees)
        )

        val ringVisibility = if (showRings) Property.VISIBLE else Property.NONE
        style.getLayer(LAYER_RINGS_LINE)?.setProperties(PropertyFactory.visibility(ringVisibility))
        style.getLayer(LAYER_RING_LABELS)?.setProperties(PropertyFactory.visibility(ringVisibility))

        if (!showRings) return

        // Recompute geodesic 1 / 2.5 / 5 mi rings only when displaced >= 25 meters
        val movedMeters = if (lastRingCenterLat.isNaN() || lastRingCenterLon.isNaN()) {
            Float.MAX_VALUE
        } else {
            val results = FloatArray(1)
            Location.distanceBetween(lastRingCenterLat, lastRingCenterLon, latitude, longitude, results)
            results[0]
        }

        if (movedMeters >= 25f) {
            lastRingCenterLat = latitude
            lastRingCenterLon = longitude
            style.getSourceAs<GeoJsonSource>(SRC_RINGS)?.setGeoJson(
                RangeRingGeometryBuilder.buildRingsGeoJson(latitude, longitude)
            )
            style.getSourceAs<GeoJsonSource>(SRC_RING_LABELS)?.setGeoJson(
                RangeRingGeometryBuilder.buildRingLabelsGeoJson(latitude, longitude)
            )
        }
    }

    /**
     * Draws a crisp directional chevron/arrow positioned slightly above center so when rotated
     * around the location dot, the arrow points outward in the direction of travel/orientation.
     */
    private fun createHeadingArrowBitmap(): Bitmap {
        val size = 96
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val cx = size / 2f

        val arrowPath = Path().apply {
            moveTo(cx, 6f)           // Tip of arrow pointing North (0° default)
            lineTo(cx + 16f, 30f)    // Right wing
            lineTo(cx, 23f)          // Inner notch
            lineTo(cx - 16f, 30f)    // Left wing
            close()
        }

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(2, 132, 199)
            style = Paint.Style.FILL
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }

        canvas.drawPath(arrowPath, fillPaint)
        canvas.drawPath(arrowPath, strokePaint)
        return bmp
    }
}
