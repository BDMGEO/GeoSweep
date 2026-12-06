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
 * Installs and updates the location/range overlays for one MapLibre style lifecycle.
 *
 * Keep an instance per map surface. Ring cache state is deliberately not shared between maps.
 */
class LocationAndRangeOverlayManager {

    private val ringCache = RangeRingOverlayCache()
    private var lastShowRings: Boolean? = null
    private var lastHighContrastRings: Boolean? = null

    fun installLayers(style: Style) {
        if (style.getImage(ICON_HEADING_ARROW) == null) {
            style.addImage(ICON_HEADING_ARROW, createHeadingArrowBitmap())
        }

        if (style.getSource(SRC_RINGS) == null) style.addSource(GeoJsonSource(SRC_RINGS))
        if (style.getSource(SRC_RING_LABELS) == null) style.addSource(GeoJsonSource(SRC_RING_LABELS))
        if (style.getSource(SRC_USER_LOC) == null) style.addSource(GeoJsonSource(SRC_USER_LOC))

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

        ringCache.invalidate()
        lastShowRings = null
        lastHighContrastRings = null
    }

    fun updateLocationAndRings(
        style: Style,
        latitude: Double,
        longitude: Double,
        headingDegrees: Float,
        showRings: Boolean = true,
        highContrastRings: Boolean = false
    ) {
        require(latitude.isFinite() && latitude in -90.0..90.0)
        require(longitude.isFinite() && longitude in -180.0..180.0)
        require(headingDegrees.isFinite())

        style.getSourceAs<GeoJsonSource>(SRC_USER_LOC)?.setGeoJson(
            RangeRingGeometryBuilder.buildLocationPointGeoJson(latitude, longitude, headingDegrees)
        )

        if (!showRings) {
            if (lastShowRings != false) {
                style.getLayer(LAYER_RINGS_LINE)?.setProperties(PropertyFactory.visibility(Property.NONE))
                style.getLayer(LAYER_RING_LABELS)?.setProperties(PropertyFactory.visibility(Property.NONE))
                lastShowRings = false
            }
            return
        }

        if (lastShowRings != true || lastHighContrastRings != highContrastRings) {
            style.getLayer(LAYER_RINGS_LINE)?.setProperties(
                PropertyFactory.visibility(Property.VISIBLE),
                PropertyFactory.lineColor(if (highContrastRings) "#F8FAFC" else "#38BDF8"),
                PropertyFactory.lineOpacity(if (highContrastRings) 0.95f else 0.85f)
            )
            style.getLayer(LAYER_RING_LABELS)?.setProperties(
                PropertyFactory.visibility(Property.VISIBLE),
                PropertyFactory.textColor(if (highContrastRings) "#FFFFFF" else "#E0F2FE"),
                PropertyFactory.textHaloColor(if (highContrastRings) "#090F1A" else "#0F172A"),
                PropertyFactory.textHaloWidth(if (highContrastRings) 2.0f else 1.5f)
            )
            lastShowRings = true
            lastHighContrastRings = highContrastRings
        }

        val movedMeters = if (!ringCache.hasCenter) {
            Float.MAX_VALUE
        } else {
            val results = FloatArray(1)
            Location.distanceBetween(
                ringCache.centerLatitude,
                ringCache.centerLongitude,
                latitude,
                longitude,
                results
            )
            results[0]
        }

        if (ringCache.shouldRebuild(latitude, longitude, movedMeters)) {
            style.getSourceAs<GeoJsonSource>(SRC_RINGS)?.setGeoJson(
                RangeRingGeometryBuilder.buildRingsGeoJson(latitude, longitude)
            )
            style.getSourceAs<GeoJsonSource>(SRC_RING_LABELS)?.setGeoJson(
                RangeRingGeometryBuilder.buildRingLabelsGeoJson(latitude, longitude)
            )
        }
    }

    private fun createHeadingArrowBitmap(): Bitmap {
        val size = 96
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val centerX = size / 2f
        val arrowPath = Path().apply {
            moveTo(centerX, 6f)
            lineTo(centerX + 16f, 30f)
            lineTo(centerX, 23f)
            lineTo(centerX - 16f, 30f)
            close()
        }
        canvas.drawPath(
            arrowPath,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(2, 132, 199)
                style = Paint.Style.FILL
            }
        )
        canvas.drawPath(
            arrowPath,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.STROKE
                strokeWidth = 3f
            }
        )
        return bitmap
    }

    private companion object {
        const val SRC_RINGS = "geoauto-range-rings-src"
        const val SRC_RING_LABELS = "geoauto-range-labels-src"
        const val SRC_USER_LOC = "geoauto-user-loc-src"

        const val LAYER_RINGS_LINE = "geoauto-range-rings-line"
        const val LAYER_RING_LABELS = "geoauto-range-labels-symbol"
        const val LAYER_USER_HALO = "geoauto-user-halo-circle"
        const val LAYER_USER_DOT = "geoauto-user-dot-circle"
        const val LAYER_USER_ARROW = "geoauto-user-arrow-symbol"

        const val ICON_HEADING_ARROW = "geoauto-heading-arrow-icon"
    }
}
