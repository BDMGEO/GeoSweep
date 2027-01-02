package com.geoauto.app.map

import com.geoauto.app.geo.GeoPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import androidx.core.graphics.toColorInt
import androidx.core.graphics.createBitmap
import android.location.Location
import com.geoauto.app.config.MeasurementSystem
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource

/**
 * Installs and updates the location/range overlays for one MapLibre style lifecycle.
 *
 * Keep an instance per map surface. Ring cache state is deliberately not shared between maps.
 */
class LocationAndRangeOverlayManager(
    private val scope: CoroutineScope,
    private val geometryDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private var ringJob: Job? = null

    fun cancelRingBuild() {
        ringJob?.cancel()
        ringJob = null
        ringCache.invalidate()
    }


    private val ringCache = RangeRingOverlayCache()
    private var lastShowRings: Boolean? = null
    private var lastHighContrastRings: Boolean? = null
    private var lastIsDarkTheme: Boolean? = null
    private var lastIsSignalLost: Boolean? = null
    private var lastUnitSystem: MeasurementSystem? = null
    private var lastLabelUnitSystem: MeasurementSystem? = null
    private var lastLabelIsDarkTheme: Boolean? = null
    private var lastLabelHighContrast: Boolean? = null
    private var lastLocLat: Double = Double.NaN
    private var lastLocLon: Double = Double.NaN
    private var lastLocHeading: Float = Float.NaN
    private var lastArrowLat: Double = Double.NaN
    private var lastArrowLon: Double = Double.NaN
    private var lastArrowHeading: Float = Float.NaN
    private var lastArrowZoom: Double = Double.NaN

    fun installLayers(style: Style) {
        if (style.getSource(SRC_RINGS) == null) {
            style.addSource(
                GeoJsonSource(
                    SRC_RINGS,
                    GeoJsonOptions().withTolerance(0f).withBuffer(256)
                )
            )
        }
        if (style.getSource(SRC_RING_LABELS) == null) {
            style.addSource(
                GeoJsonSource(
                    SRC_RING_LABELS,
                    GeoJsonOptions().withTolerance(0f).withBuffer(256)
                )
            )
        }
        if (style.getSource(SRC_USER_LOC) == null) style.addSource(GeoJsonSource(SRC_USER_LOC))
        if (style.getSource(SRC_USER_ARROW) == null) {
            style.addSource(
                GeoJsonSource(
                    SRC_USER_ARROW,
                    GeoJsonOptions().withTolerance(0f).withBuffer(128)
                )
            )
        }

        if (style.getLayer(LAYER_RINGS_LINE) == null) {
            style.addLayer(
                LineLayer(LAYER_RINGS_LINE, SRC_RINGS).apply {
                    setFilter(Expression.eq(Expression.get("ringId"), Expression.literal("ring-0")))
                    setProperties(
                        PropertyFactory.lineColor(BRAND_UI_BLUE),
                        PropertyFactory.lineWidth(2.6f),
                        PropertyFactory.lineOpacity(0.95f)
                    )
                }
            )
        }

        if (style.getLayer(LAYER_RINGS_LINE_MID) == null) {
            style.addLayer(
                LineLayer(LAYER_RINGS_LINE_MID, SRC_RINGS).apply {
                    setFilter(Expression.eq(Expression.get("ringId"), Expression.literal("ring-1")))
                    setProperties(
                        PropertyFactory.lineColor(BRAND_UI_BLUE),
                        PropertyFactory.lineWidth(2.4f),
                        PropertyFactory.lineOpacity(0.85f),
                        PropertyFactory.lineCap(Property.LINE_CAP_ROUND)
                    )
                }
            )
        }

        if (style.getLayer(LAYER_RINGS_LINE_OUTER) == null) {
            style.addLayer(
                LineLayer(LAYER_RINGS_LINE_OUTER, SRC_RINGS).apply {
                    setFilter(Expression.eq(Expression.get("ringId"), Expression.literal("ring-2")))
                    setProperties(
                        PropertyFactory.lineColor(BRAND_UI_BLUE),
                        PropertyFactory.lineWidth(2.2f),
                        PropertyFactory.lineOpacity(0.75f),
                        PropertyFactory.lineCap(Property.LINE_CAP_ROUND)
                    )
                }
            )
        }

        if (style.getLayer(LAYER_RING_LABELS) == null) {
            style.addLayer(
                SymbolLayer(LAYER_RING_LABELS, SRC_RING_LABELS).apply {
                    setProperties(
                        PropertyFactory.iconImage(Expression.get("iconId")),
                        PropertyFactory.iconSize(1.0f),
                        PropertyFactory.iconAnchor(Property.ICON_ANCHOR_CENTER),
                        PropertyFactory.iconAllowOverlap(true),
                        PropertyFactory.iconIgnorePlacement(true),
                        PropertyFactory.symbolAvoidEdges(false),
                        PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_VIEWPORT),
                        PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT)
                    )
                }
            )
        }

        if (style.getLayer(LAYER_USER_HALO) == null) {
            style.addLayer(
                CircleLayer(LAYER_USER_HALO, SRC_USER_LOC).apply {
                    setProperties(
                        PropertyFactory.circleRadius(16.0f),
                        PropertyFactory.circleColor(BRAND_SWEEP_CYAN),
                        PropertyFactory.circleOpacity(0.28f),
                        PropertyFactory.circlePitchAlignment(Property.CIRCLE_PITCH_ALIGNMENT_MAP)
                    )
                }
            )
        }

        if (style.getLayer(LAYER_USER_ARROW_STROKE) == null) {
            style.addLayer(
                LineLayer(LAYER_USER_ARROW_STROKE, SRC_USER_ARROW).apply {
                    setProperties(
                        PropertyFactory.lineColor("#FFFFFF"),
                        PropertyFactory.lineWidth(3.6f),
                        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                        PropertyFactory.lineCap(Property.LINE_CAP_ROUND)
                    )
                }
            )
        }

        if (style.getLayer(LAYER_USER_ARROW_FILL) == null) {
            style.addLayer(
                FillLayer(LAYER_USER_ARROW_FILL, SRC_USER_ARROW).apply {
                    setProperties(
                        PropertyFactory.fillColor(BRAND_UI_BLUE),
                        PropertyFactory.fillOpacity(1.0f)
                    )
                }
            )
        }

        if (style.getLayer(LAYER_USER_DOT) == null) {
            style.addLayer(
                CircleLayer(LAYER_USER_DOT, SRC_USER_LOC).apply {
                    setProperties(
                        PropertyFactory.circleRadius(8.0f),
                        PropertyFactory.circleColor(BRAND_UI_BLUE),
                        PropertyFactory.circleStrokeColor("#FFFFFF"),
                        PropertyFactory.circleStrokeWidth(2.8f),
                        PropertyFactory.circlePitchAlignment(Property.CIRCLE_PITCH_ALIGNMENT_MAP)
                    )
                }
            )
        }

        ensureIdentifyLayersInstalled(style)

        cancelRingBuild()
        lastShowRings = null
        lastHighContrastRings = null
        lastIsDarkTheme = null
        lastIsSignalLost = null
        lastUnitSystem = null
        lastLocLat = Double.NaN
        lastLocLon = Double.NaN
        lastLocHeading = Float.NaN
        lastArrowLat = Double.NaN
        lastArrowLon = Double.NaN
        lastArrowHeading = Float.NaN
        lastArrowZoom = Double.NaN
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
        zoom: Double = 11.5,
        showRingLabels: Boolean = true,
    ) {
        if (!style.isFullyLoaded) return
        require(GeoPoint.inBounds(latitude, longitude))
        require(headingDegrees.isFinite())

        if (lastLocLat != latitude || lastLocLon != longitude || lastLocHeading != headingDegrees) {
            style.getSourceAs<GeoJsonSource>(SRC_USER_LOC)?.setGeoJson(
                RangeRingGeometryBuilder.buildLocationPointGeoJson(latitude, longitude, headingDegrees)
            )
            lastLocLat = latitude
            lastLocLon = longitude
            lastLocHeading = headingDegrees
        }
        if (shouldRebuildArrow(latitude, longitude, headingDegrees, zoom)) {
            style.getSourceAs<GeoJsonSource>(SRC_USER_ARROW)?.setGeoJson(
                RangeRingGeometryBuilder.buildHeadingArrowGeoJson(latitude, longitude, headingDegrees, zoom)
            )
            lastArrowLat = latitude
            lastArrowLon = longitude
            lastArrowHeading = headingDegrees
            lastArrowZoom = zoom
        }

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
            style.getLayer(LAYER_USER_ARROW_FILL)?.setProperties(
                PropertyFactory.fillOpacity(markerOpacity)
            )
            style.getLayer(LAYER_USER_ARROW_STROKE)?.setProperties(
                PropertyFactory.lineOpacity(markerOpacity)
            )
            lastIsSignalLost = isSignalLost
        }

        if (!showRings) {
            if (lastShowRings != false) {
                if (ringJob?.isActive == true) cancelRingBuild()
                RING_LINE_LAYERS.forEach { layerId ->
                    style.getLayer(layerId)?.setProperties(PropertyFactory.visibility(Property.NONE))
                }
                style.getLayer(LAYER_RING_LABELS)?.setProperties(PropertyFactory.visibility(Property.NONE))
                lastShowRings = false
            }
            return
        }

        val ringColor = when {
            highContrastRings && isDarkTheme -> "#F8FAFC"
            highContrastRings && !isDarkTheme -> "#0F172A"
            isDarkTheme -> BRAND_SWEEP_CYAN
            else -> BRAND_UI_BLUE
        }
        val labelHaloColor = if (isDarkTheme) BRAND_SLATE_900 else "#FFFFFF"

        if (lastShowRings != true ||
            lastHighContrastRings != highContrastRings ||
            lastIsDarkTheme != isDarkTheme
        ) {
            RING_OPACITY_BY_LAYER.forEach { (layerId, baseOpacity) ->
                style.getLayer(layerId)?.setProperties(
                    PropertyFactory.visibility(Property.VISIBLE),
                    PropertyFactory.lineColor(ringColor),
                    PropertyFactory.lineOpacity(if (highContrastRings) 0.95f else baseOpacity)
                )
            }
            style.getLayer(LAYER_RING_LABELS)?.setProperties(
                PropertyFactory.visibility(if (showRingLabels) Property.VISIBLE else Property.NONE)
            )
            lastShowRings = true
            lastHighContrastRings = highContrastRings
            lastIsDarkTheme = isDarkTheme
        }

        val rings = RangeRingGeometryBuilder.ringsFor(unitSystem)
        val needsLabelImageRefresh = lastLabelUnitSystem != unitSystem ||
            lastLabelIsDarkTheme != isDarkTheme ||
            lastLabelHighContrast != highContrastRings ||
            rings.indices.any { style.getImage("geoauto-ring-label-$it") == null }
        if (needsLabelImageRefresh) {
            val textColorInt = ringColor.toColorInt()
            val haloColorInt = labelHaloColor.toColorInt()
            rings.forEachIndexed { index, spec ->
                style.addImage(
                    "geoauto-ring-label-$index",
                    createRingLabelBitmap(
                        text = spec.label,
                        textColor = textColorInt,
                        haloColor = haloColorInt,
                    )
                )
            }
            lastLabelUnitSystem = unitSystem
            lastLabelIsDarkTheme = isDarkTheme
            lastLabelHighContrast = highContrastRings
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
            ringJob?.cancel()
            ringJob = scope.launch(Dispatchers.Main.immediate) {
                // Cancellation on a new center/style prevents a stale result from reaching MapLibre.
                val (lines, labels) = withContext(geometryDispatcher) {
                    RangeRingGeometryBuilder.buildRingsGeoJson(
                        centerLat = latitude,
                        centerLon = longitude,
                        rings = rings,
                        dashedSegments = true,
                    ) to RangeRingGeometryBuilder.buildRingLabelsGeoJson(latitude, longitude, rings)
                }
                if (!style.isFullyLoaded) {
                    ringCache.invalidate()
                    return@launch
                }
                style.getSourceAs<GeoJsonSource>(SRC_RINGS)?.setGeoJson(lines)
                style.getSourceAs<GeoJsonSource>(SRC_RING_LABELS)?.setGeoJson(labels)
            }
        }
    }

    /** Updates the zoom-scaled heading arrow smoothly during interactive camera zoom moves. */
    fun updateArrowZoom(
        style: Style,
        latitude: Double,
        longitude: Double,
        headingDegrees: Float,
        zoom: Double,
    ) {
        if (!style.isFullyLoaded) return
        if (!latitude.isFinite() || !longitude.isFinite() || !headingDegrees.isFinite()) return
        if (!shouldRebuildArrow(latitude, longitude, headingDegrees, zoom)) return
        style.getSourceAs<GeoJsonSource>(SRC_USER_ARROW)?.setGeoJson(
            RangeRingGeometryBuilder.buildHeadingArrowGeoJson(latitude, longitude, headingDegrees, zoom)
        )
        lastArrowLat = latitude
        lastArrowLon = longitude
        lastArrowHeading = headingDegrees
        lastArrowZoom = zoom
    }

    private fun shouldRebuildArrow(
        latitude: Double,
        longitude: Double,
        headingDegrees: Float,
        zoom: Double,
    ): Boolean =
        lastArrowLat != latitude ||
            lastArrowLon != longitude ||
            lastArrowHeading != headingDegrees ||
            kotlin.math.abs(zoom - lastArrowZoom) >= ARROW_ZOOM_EPSILON

    /**
     * Places or moves the crisp point-identify crosshair pin at [latitude], [longitude].
     */
    fun updateIdentifyCrosshair(style: Style, latitude: Double, longitude: Double) {
        if (!style.isFullyLoaded) return
        require(GeoPoint.inBounds(latitude, longitude))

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

    private fun createRingLabelBitmap(
        text: String,
        textColor: Int,
        haloColor: Int,
    ): Bitmap {
        // Render at 2x density (320 dpi) with iconSize(1.0f) so 28px = 14dp on every screen.
        val textSizePx = 28f
        val haloWidthPx = 6f
        val pad = 10
        val typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = textSizePx
            this.typeface = typeface
            fontFeatureSettings = "tnum"
            style = Paint.Style.FILL
        }
        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = haloColor
            textSize = textSizePx
            this.typeface = typeface
            fontFeatureSettings = "tnum"
            style = Paint.Style.STROKE
            strokeWidth = haloWidthPx
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }

        val bounds = Rect()
        textPaint.getTextBounds(text, 0, text.length, bounds)
        val width = (bounds.width() + pad * 2).coerceAtLeast(16)
        val height = (bounds.height() + pad * 2).coerceAtLeast(16)
        val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            density = android.util.DisplayMetrics.DENSITY_XHIGH // 320 dpi (2x)
        }
        val canvas = Canvas(bitmap)
        val x = pad.toFloat() - bounds.left
        val y = pad.toFloat() - bounds.top
        canvas.drawText(text, x, y, haloPaint)
        canvas.drawText(text, x, y, textPaint)
        return bitmap
    }

    private fun createIdentifyCrosshairBitmap(): Bitmap {
        val size = 96
        val bitmap = createBitmap(size, size, Bitmap.Config.ARGB_8888)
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
        private const val ARROW_ZOOM_EPSILON = 0.02
        const val SRC_RINGS = "geoauto-range-rings-src"
        const val SRC_RING_LABELS = "geoauto-range-labels-src"
        const val SRC_USER_LOC = "geoauto-user-loc-src"
        const val SRC_USER_ARROW = "geoauto-user-arrow-src"
        const val SRC_IDENTIFY_CROSSHAIR = "map_identify_crosshair"

        const val LAYER_RINGS_LINE = "geoauto-range-rings-line"
        const val LAYER_RINGS_LINE_MID = "geoauto-range-rings-line-mid"
        const val LAYER_RINGS_LINE_OUTER = "geoauto-range-rings-line-outer"
        val RING_LINE_LAYERS = listOf(
            LAYER_RINGS_LINE,
            LAYER_RINGS_LINE_MID,
            LAYER_RINGS_LINE_OUTER
        )
        val RING_OPACITY_BY_LAYER = mapOf(
            LAYER_RINGS_LINE to 0.95f,
            LAYER_RINGS_LINE_MID to 0.85f,
            LAYER_RINGS_LINE_OUTER to 0.75f
        )
        const val LAYER_RING_LABELS = "geoauto-range-labels-symbol"
        const val LAYER_USER_HALO = "geoauto-user-halo-circle"
        const val LAYER_USER_DOT = "geoauto-user-dot-circle"
        const val LAYER_USER_ARROW_STROKE = "geoauto-user-arrow-stroke"
        const val LAYER_USER_ARROW_FILL = "geoauto-user-arrow-fill"

        const val LAYER_IDENTIFY_RING = "map_identify_crosshair_ring"
        const val LAYER_IDENTIFY_SYMBOL = "map_identify_crosshair_symbol"
        val IDENTIFY_LAYERS = listOf(LAYER_IDENTIFY_RING, LAYER_IDENTIFY_SYMBOL)

        const val BRAND_UI_BLUE = "#0284C7"
        const val BRAND_SWEEP_CYAN = "#38BDF8"
        const val BRAND_SLATE_900 = "#0F172A"
        const val ICON_IDENTIFY_CROSSHAIR = "geoauto-identify-crosshair-icon"
        const val EMPTY_FEATURE_COLLECTION = "{\"type\":\"FeatureCollection\",\"features\":[]}"
    }
}
