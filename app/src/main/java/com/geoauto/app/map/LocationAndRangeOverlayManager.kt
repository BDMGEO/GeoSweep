package com.geoauto.app.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.location.Location
import com.geoauto.app.config.MeasurementSystem
import org.json.JSONArray
import org.json.JSONObject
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
    private var lastIsDarkTheme: Boolean? = null
    private var lastIsSignalLost: Boolean? = null
    private var lastUnitSystem: MeasurementSystem? = null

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
                    setFilter(Expression.eq(Expression.get("miles"), Expression.literal(1.0)))
                    setProperties(
                        PropertyFactory.lineColor("#38BDF8"),
                        PropertyFactory.lineWidth(2.0f),
                        PropertyFactory.lineOpacity(0.85f)
                    )
                }
            )
        }

        if (style.getLayer(LAYER_RINGS_LINE_MID) == null) {
            style.addLayer(
                LineLayer(LAYER_RINGS_LINE_MID, SRC_RINGS).apply {
                    setFilter(Expression.eq(Expression.get("miles"), Expression.literal(2.5)))
                    setProperties(
                        PropertyFactory.lineColor("#38BDF8"),
                        PropertyFactory.lineWidth(2.0f),
                        PropertyFactory.lineOpacity(0.85f),
                        PropertyFactory.lineDasharray(arrayOf(8f, 4f))
                    )
                }
            )
        }

        if (style.getLayer(LAYER_RINGS_LINE_OUTER) == null) {
            style.addLayer(
                LineLayer(LAYER_RINGS_LINE_OUTER, SRC_RINGS).apply {
                    setFilter(Expression.eq(Expression.get("miles"), Expression.literal(5.0)))
                    setProperties(
                        PropertyFactory.lineColor("#38BDF8"),
                        PropertyFactory.lineWidth(2.0f),
                        PropertyFactory.lineOpacity(0.85f),
                        PropertyFactory.lineDasharray(arrayOf(2f, 4f))
                    )
                }
            )
        }

        if (style.getLayer(LAYER_RING_LABELS) == null) {
            style.addLayer(
                SymbolLayer(LAYER_RING_LABELS, SRC_RING_LABELS).apply {
                    setProperties(
                        PropertyFactory.textField(Expression.get("label")),
                        PropertyFactory.textSize(13f),
                        PropertyFactory.textColor("#F8FAFC"),
                        PropertyFactory.textHaloColor("#090F1A"),
                        PropertyFactory.textHaloWidth(2.0f),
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

        ensureIdentifyLayersInstalled(style)

        ringCache.invalidate()
        lastShowRings = null
        lastHighContrastRings = null
        lastIsDarkTheme = null
        lastIsSignalLost = null
        lastUnitSystem = null
    }

    fun updateLocationAndRings(
        style: Style,
        latitude: Double,
        longitude: Double,
        headingDegrees: Float,
        showRings: Boolean = true,
        highContrastRings: Boolean = false,
        isDarkTheme: Boolean = true,
        isSignalLost: Boolean = false,
        unitSystem: MeasurementSystem = MeasurementSystem.IMPERIAL,
    ) {
        if (!style.isFullyLoaded) return
        require(latitude.isFinite() && latitude in -90.0..90.0)
        require(longitude.isFinite() && longitude in -180.0..180.0)
        require(headingDegrees.isFinite())

        style.getSourceAs<GeoJsonSource>(SRC_USER_LOC)?.setGeoJson(
            RangeRingGeometryBuilder.buildLocationPointGeoJson(latitude, longitude, headingDegrees)
        )

        if (lastIsSignalLost != isSignalLost) {
            val haloOpacity = if (isSignalLost) 0.12f else 0.28f
            val markerOpacity = if (isSignalLost) 0.35f else 1.0f
            style.getLayer(LAYER_USER_HALO)?.setProperties(
                PropertyFactory.circleOpacity(haloOpacity)
            )
            style.getLayer(LAYER_USER_DOT)?.setProperties(
                PropertyFactory.circleOpacity(markerOpacity),
                PropertyFactory.circleStrokeOpacity(markerOpacity)
            )
            style.getLayer(LAYER_USER_ARROW)?.setProperties(
                PropertyFactory.iconOpacity(markerOpacity)
            )
            lastIsSignalLost = isSignalLost
        }

        if (!showRings) {
            if (lastShowRings != false) {
                RING_LINE_LAYERS.forEach { layerId ->
                    style.getLayer(layerId)?.setProperties(PropertyFactory.visibility(Property.NONE))
                }
                style.getLayer(LAYER_RING_LABELS)?.setProperties(PropertyFactory.visibility(Property.NONE))
                lastShowRings = false
            }
            return
        }

        if (lastShowRings != true ||
            lastHighContrastRings != highContrastRings ||
            lastIsDarkTheme != isDarkTheme
        ) {
            val ringColor = when {
                highContrastRings && isDarkTheme -> "#F8FAFC"
                highContrastRings && !isDarkTheme -> "#0F172A"
                isDarkTheme -> "#38BDF8"
                else -> "#0369A1"
            }
            val ringOpacity = if (highContrastRings) 0.95f else 0.85f
            val labelTextColor = when {
                !isDarkTheme -> "#0F172A"
                highContrastRings -> "#FFFFFF"
                else -> "#F8FAFC"
            }
            val labelHaloColor = if (isDarkTheme) "#090F1A" else "#FFFFFF"

            RING_LINE_LAYERS.forEach { layerId ->
                style.getLayer(layerId)?.setProperties(
                    PropertyFactory.visibility(Property.VISIBLE),
                    PropertyFactory.lineColor(ringColor),
                    PropertyFactory.lineOpacity(ringOpacity)
                )
            }
            style.getLayer(LAYER_RING_LABELS)?.setProperties(
                PropertyFactory.visibility(Property.VISIBLE),
                PropertyFactory.textColor(labelTextColor),
                PropertyFactory.textHaloColor(labelHaloColor),
                PropertyFactory.textHaloWidth(2.0f)
            )
            lastShowRings = true
            lastHighContrastRings = highContrastRings
            lastIsDarkTheme = isDarkTheme
        }

        if (lastUnitSystem != unitSystem) {
            ringCache.invalidate()
            lastUnitSystem = unitSystem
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
            val rings = RangeRingGeometryBuilder.ringsFor(unitSystem)
            style.getSourceAs<GeoJsonSource>(SRC_RINGS)?.setGeoJson(
                RangeRingGeometryBuilder.buildRingsGeoJson(latitude, longitude, rings)
            )
            style.getSourceAs<GeoJsonSource>(SRC_RING_LABELS)?.setGeoJson(
                RangeRingGeometryBuilder.buildRingLabelsGeoJson(latitude, longitude, rings)
            )
        }
    }

    /**
     * Places or moves the crisp point-identify crosshair pin at [latitude], [longitude].
     */
    fun updateIdentifyCrosshair(style: Style, latitude: Double, longitude: Double) {
        if (!style.isFullyLoaded) return
        require(latitude.isFinite() && latitude in -90.0..90.0)
        require(longitude.isFinite() && longitude in -180.0..180.0)

        ensureIdentifyLayersInstalled(style)
        style.getSourceAs<GeoJsonSource>(SRC_IDENTIFY_CROSSHAIR)?.setGeoJson(
            buildPointFeatureCollection(latitude, longitude)
        )
        IDENTIFY_LAYERS.forEach { layerId ->
            style.getLayer(layerId)?.setProperties(PropertyFactory.visibility(Property.VISIBLE))
        }
    }

    /**
     * Hides and clears the point-identify crosshair pin from the map.
     */
    fun clearIdentifyCrosshair(style: Style) {
        if (!style.isFullyLoaded) return
        style.getSourceAs<GeoJsonSource>(SRC_IDENTIFY_CROSSHAIR)?.setGeoJson(EMPTY_FEATURE_COLLECTION)
        IDENTIFY_LAYERS.forEach { layerId ->
            style.getLayer(layerId)?.setProperties(PropertyFactory.visibility(Property.NONE))
        }
    }

    private fun ensureIdentifyLayersInstalled(style: Style) {
        if (style.getImage(ICON_IDENTIFY_CROSSHAIR) == null) {
            style.addImage(ICON_IDENTIFY_CROSSHAIR, createIdentifyCrosshairBitmap())
        }
        if (style.getSource(SRC_IDENTIFY_CROSSHAIR) == null) {
            style.addSource(GeoJsonSource(SRC_IDENTIFY_CROSSHAIR, EMPTY_FEATURE_COLLECTION))
        }
        if (style.getLayer(LAYER_IDENTIFY_RING) == null) {
            style.addLayer(
                CircleLayer(LAYER_IDENTIFY_RING, SRC_IDENTIFY_CROSSHAIR).apply {
                    setProperties(
                        PropertyFactory.circleRadius(13f),
                        PropertyFactory.circleColor("#38BDF8"),
                        PropertyFactory.circleOpacity(0.16f),
                        PropertyFactory.circleStrokeWidth(2.0f),
                        PropertyFactory.circleStrokeColor("#38BDF8"),
                        PropertyFactory.visibility(Property.NONE)
                    )
                }
            )
        }
        if (style.getLayer(LAYER_IDENTIFY_SYMBOL) == null) {
            style.addLayer(
                SymbolLayer(LAYER_IDENTIFY_SYMBOL, SRC_IDENTIFY_CROSSHAIR).apply {
                    setProperties(
                        PropertyFactory.iconImage(ICON_IDENTIFY_CROSSHAIR),
                        PropertyFactory.iconSize(0.75f),
                        PropertyFactory.iconAllowOverlap(true),
                        PropertyFactory.iconIgnorePlacement(true),
                        PropertyFactory.visibility(Property.NONE)
                    )
                }
            )
        }
    }

    private fun buildPointFeatureCollection(latitude: Double, longitude: Double): String {
        val geometry = JSONObject().apply {
            put("type", "Point")
            put("coordinates", JSONArray().put(longitude).put(latitude))
        }
        val feature = JSONObject().apply {
            put("type", "Feature")
            put("properties", JSONObject())
            put("geometry", geometry)
        }
        return JSONObject().apply {
            put("type", "FeatureCollection")
            put("features", JSONArray().put(feature))
        }.toString()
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

    private fun createIdentifyCrosshairBitmap(): Bitmap {
        val size = 96
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val center = size / 2f
        val ringRadius = 24f

        val darkStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(9, 15, 26)
            style = Paint.Style.STROKE
            strokeWidth = 7f
            strokeCap = Paint.Cap.ROUND
        }
        val cyanStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(56, 189, 248)
            style = Paint.Style.STROKE
            strokeWidth = 3.5f
            strokeCap = Paint.Cap.ROUND
        }

        // Draw dark contrast backdrop first, then crisp cyan crosshair reticle
        listOf(darkStroke, cyanStroke).forEach { paint ->
            canvas.drawCircle(center, center, ringRadius, paint)
            canvas.drawLine(center, 8f, center, 22f, paint)
            canvas.drawLine(center, size - 22f, center, size - 8f, paint)
            canvas.drawLine(8f, center, 22f, center, paint)
            canvas.drawLine(size - 22f, center, size - 8f, center, paint)
        }

        canvas.drawCircle(
            center,
            center,
            6f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.FILL
            }
        )
        canvas.drawCircle(
            center,
            center,
            4f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(2, 132, 199)
                style = Paint.Style.FILL
            }
        )
        return bitmap
    }

    private companion object {
        const val SRC_RINGS = "geoauto-range-rings-src"
        const val SRC_RING_LABELS = "geoauto-range-labels-src"
        const val SRC_USER_LOC = "geoauto-user-loc-src"
        const val SRC_IDENTIFY_CROSSHAIR = "map_identify_crosshair"

        const val LAYER_RINGS_LINE = "geoauto-range-rings-line"
        const val LAYER_RINGS_LINE_MID = "geoauto-range-rings-line-mid"
        const val LAYER_RINGS_LINE_OUTER = "geoauto-range-rings-line-outer"
        val RING_LINE_LAYERS = listOf(
            LAYER_RINGS_LINE,
            LAYER_RINGS_LINE_MID,
            LAYER_RINGS_LINE_OUTER
        )
        const val LAYER_RING_LABELS = "geoauto-range-labels-symbol"
        const val LAYER_USER_HALO = "geoauto-user-halo-circle"
        const val LAYER_USER_DOT = "geoauto-user-dot-circle"
        const val LAYER_USER_ARROW = "geoauto-user-arrow-symbol"

        const val LAYER_IDENTIFY_RING = "map_identify_crosshair_ring"
        const val LAYER_IDENTIFY_SYMBOL = "map_identify_crosshair_symbol"
        val IDENTIFY_LAYERS = listOf(LAYER_IDENTIFY_RING, LAYER_IDENTIFY_SYMBOL)

        const val ICON_HEADING_ARROW = "geoauto-heading-arrow-icon"
        const val ICON_IDENTIFY_CROSSHAIR = "geoauto-identify-crosshair-icon"
        const val EMPTY_FEATURE_COLLECTION = "{\"type\":\"FeatureCollection\",\"features\":[]}"
    }
}
