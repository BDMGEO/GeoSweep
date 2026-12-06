package com.geoauto.app.data

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.os.Looper
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class LiveGeoState(
    val latitude: Double = 39.0707,
    val longitude: Double = -75.5602,
    val bearing: Float = 0f,
    val speedMps: Float = 0f,
    val hasGpsFix: Boolean = false,
    val ogcTileTemplateUrl: String = "https://demo.pygeoapi.io/master/collections/obs/tiles/WebMercatorQuad/{z}/{y}/{x}",
    val edrBaseUrl: String = "https://demo.pygeoapi.io/master",
    val edrCollectionId: String = "icoads-sst",
    val lastIdentifySummary: String = "Tap map or press Identify Here",
    val liveGeoJson: String = """{"type":"FeatureCollection","features":[]}"""
)

object LiveGeoRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(LiveGeoState())
    val state: StateFlow<LiveGeoState> = _state.asStateFlow()

    private var lastAutoEdrLocation: Location? = null
    private var locationStarted = false

    @SuppressLint("MissingPermission")
    fun startLocationUpdates(context: Context) {
        if (locationStarted) return
        locationStarted = true

        val fusedClient = LocationServices.getFusedLocationProviderClient(context.applicationContext)
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2000L)
            .setMinUpdateDistanceMeters(5f)
            .build()

        fusedClient.requestLocationUpdates(
            request,
            object : LocationCallback() {
                override fun onLocationResult(result: LocationResult) {
                    val loc = result.lastLocation ?: return
                    _state.value = _state.value.copy(
                        latitude = loc.latitude,
                        longitude = loc.longitude,
                        bearing = if (loc.hasBearing()) loc.bearing else _state.value.bearing,
                        speedMps = if (loc.hasSpeed()) loc.speed else 0f,
                        hasGpsFix = true
                    )

                    val prev = lastAutoEdrLocation
                    if (prev == null || loc.distanceTo(prev) >= 500f) {
                        lastAutoEdrLocation = loc
                        identifyAt(loc.longitude, loc.latitude)
                    }
                }
            },
            Looper.getMainLooper()
        )
    }

    fun identifyAt(lon: Double, lat: Double) {
        val current = _state.value
        val client = OgcEdrClient(baseUrl = current.edrBaseUrl)
        scope.launch {
            _state.value = _state.value.copy(
                lastIdentifySummary = "Querying EDR @ %.4f, %.4f...".format(lat, lon)
            )
            val result = client.queryPosition(
                collectionId = current.edrCollectionId,
                lon = lon,
                lat = lat
            )
            _state.value = _state.value.copy(
                lastIdentifySummary = result.fold(
                    onSuccess = { it.valuesSummary },
                    onFailure = { "EDR Error: ${it.message}" }
                )
            )
        }
    }

    fun identifyCurrentPosition() {
        val current = _state.value
        identifyAt(current.longitude, current.latitude)
    }
}
