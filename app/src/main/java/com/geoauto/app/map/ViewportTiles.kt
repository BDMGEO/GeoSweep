package com.geoauto.app.map

import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView

/** MapLibre restores camera and UI settings instead of applying MapView options on recreation.
 * Enforce the same zoom policy before installing any style on a new or restored map. */
internal fun MapView.getViewportMapAsync(ready: (MapLibreMap) -> Unit) {
    getMapAsync { map ->
        map.setPrefetchZoomDelta(0)
        ready(map)
    }
}
