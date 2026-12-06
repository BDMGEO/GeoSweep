package app.geosweep.map

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class MapUiState(
    val cameraLat: Double = 39.8283,
    val cameraLon: Double = -98.5795,
    val cameraZoom: Double = 4.5,
    val followGps: Boolean = false,
    val locationPermissionGranted: Boolean = false,
    val activeTimestampIso: String? = null,
    val attributionText: String = "© OpenStreetMap • NOAA/IEM",
)

/**
 * ADR-005 (S-16) & ADR-006 (S-07):
 * Persists viewport/timeline across process death and supports denied-GPS zero-state operation.
 */
class MapViewModel(
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        MapUiState(
            cameraLat = savedStateHandle[KEY_LAT] ?: 39.8283,
            cameraLon = savedStateHandle[KEY_LON] ?: -98.5795,
            cameraZoom = savedStateHandle[KEY_ZOOM] ?: 4.5,
            followGps = savedStateHandle[KEY_FOLLOW] ?: false,
            activeTimestampIso = savedStateHandle[KEY_TS],
        )
    )
    val uiState: StateFlow<MapUiState> = _uiState.asStateFlow()

    fun onCameraMoved(lat: Double, lon: Double, zoom: Double) {
        savedStateHandle[KEY_LAT] = lat
        savedStateHandle[KEY_LON] = lon
        savedStateHandle[KEY_ZOOM] = zoom
        _uiState.value = _uiState.value.copy(cameraLat = lat, cameraLon = lon, cameraZoom = zoom)
    }

    fun onLocationPermissionResult(granted: Boolean) {
        savedStateHandle[KEY_FOLLOW] = granted
        _uiState.value = _uiState.value.copy(
            locationPermissionGranted = granted,
            followGps = granted,
        )
    }

    companion object {
        private const val KEY_LAT = "cam_lat"
        private const val KEY_LON = "cam_lon"
        private const val KEY_ZOOM = "cam_zoom"
        private const val KEY_FOLLOW = "follow_gps"
        private const val KEY_TS = "active_ts"
    }
}
