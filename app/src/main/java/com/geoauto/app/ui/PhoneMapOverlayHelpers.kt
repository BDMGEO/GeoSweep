package com.geoauto.app.ui

import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.data.LiveGeoState
import com.geoauto.app.map.LocationAndRangeOverlayManager
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory

internal fun applyBasemapVisibility(
    style: Style,
    visible: Boolean,
    opacity: Float,
) {
    val visibilityValue = if (visible && opacity > 0.01f) Property.VISIBLE else Property.NONE
    style.layers.forEach { layer ->
        val id = layer.id
        val isGeoSweepOverlay = id.startsWith("geoauto-") ||
            id.startsWith("iem-nexrad-n0q") ||
            id.startsWith("ogc-tiles") ||
            id.startsWith("map_identify_crosshair")
        if (!isGeoSweepOverlay) {
            runCatching { layer.setProperties(PropertyFactory.visibility(visibilityValue)) }
        }
    }
}

internal fun installMapOverlays(
    style: Style,
    state: LiveGeoState,
    showRangeRings: Boolean,
    isDarkTheme: Boolean,
    unitSystem: MeasurementSystem,
    overlayManager: LocationAndRangeOverlayManager,
) {
    overlayManager.installLayers(style)
    overlayManager.updateLocationAndRings(
        style = style,
        latitude = state.latitude,
        longitude = state.longitude,
        headingDegrees = state.fusedHeadingDegrees,
        showRings = showRangeRings,
        highContrastRings = false,
        isDarkTheme = isDarkTheme,
        isSignalLost = state.locationStale,
        unitSystem = unitSystem,
        showRingLabels = false,
    )
}
