package com.geoauto.app.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.os.Looper
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.location.HeadingSensorFusion
import com.geoauto.app.offline.MapLayerConfig
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

private const val DEFAULT_OGC_BASE_URL = "https://api.weather.gc.ca"
private const val DEFAULT_EDR_BASE_URL = "https://api.weather.gc.ca"
private const val DEFAULT_EDR_COLLECTION_ID = "weather:rdpa:10km:24f"
private const val DEFAULT_OGC_TILE_TEMPLATE_URL =
    "https://satcorps.larc.nasa.gov/api/zarr/datasets/gcc_geo_leo_spatial/tiles/WebMercatorQuad/{z}/{y}/{x}" +
        "?variables=cloud_eff_particle_size&width=256&height=256&colorscalerange=0%2C100" +
        "&belowmincolor=%23ffffff&abovemaxcolor=%23ff00ff&style=raster%2Fcustom" +
        "&colormap=%7B%220%22%3A%22%23ffffff%22%2C%22255%22%3A%22%23ff00ff%22%7D"

data class LiveGeoState(
    val latitude: Double = 39.0707,
    val longitude: Double = -75.5602,
    val bearing: Float = 0f,
    val speedMps: Float = 0f,
    val hasGpsFix: Boolean = false,
    val fusedHeadingDegrees: Float = 0f,
    val headingSource: String = "COMPASS",
    val ogcTileTemplateUrl: String = DEFAULT_OGC_TILE_TEMPLATE_URL,
    val ogcBaseUrl: String = DEFAULT_OGC_BASE_URL,
    val ogcLayers: List<MapLayerConfig> = emptyList(),
    val edrBaseUrl: String = DEFAULT_EDR_BASE_URL,
    val edrCollectionId: String = DEFAULT_EDR_COLLECTION_ID,
    val lastIdentifySummary: String = "Tap map or press Identify Here",
    val lastIdentifyCoverage: CoverageJson? = null,
    val lastEdrResult: EdrResult? = null,
    val liveGeoJson: String = """{"type":"FeatureCollection","features":[]}"""
)

object LiveGeoRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(LiveGeoState())
    val state: StateFlow<LiveGeoState> = _state.asStateFlow()

    private val lock = Any()
    private val activeConsumers = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
    private val legacyConsumer = Any()
    private val identifyRequestId = AtomicLong()

    private var fusedClient: com.google.android.gms.location.FusedLocationProviderClient? = null
    private var locationCallback: LocationCallback? = null
    private var headingSensorFusion: HeadingSensorFusion? = null
    private var headingJob: Job? = null
    private var callbackGeneration = 0L
    private var lastAutoEdrLocation: Location? = null

    /**
     * Acquires one location/sensor lease for [consumer]. Identity-based leases make repeated
     * lifecycle notifications idempotent while still allowing phone and car screens to overlap.
     * Returns false when foreground location permission has not been granted.
     */
    fun acquireLocationUpdates(context: Context, consumer: Any): Boolean {
        val appContext = context.applicationContext
        if (!hasLocationPermission(appContext)) return false

        synchronized(lock) {
            activeConsumers.add(consumer)
            if (locationCallback == null && activeConsumers.isNotEmpty()) {
                startLocationUpdatesLocked(appContext)
            }
        }
        return true
    }

    fun releaseLocationUpdates(consumer: Any) {
        synchronized(lock) {
            activeConsumers.remove(consumer)
            if (activeConsumers.isEmpty()) stopLocationUpdatesLocked()
        }
    }

    /**
     * Compatibility entry point for older callers. New lifecycle owners should use the
     * acquire/release pair so their location lease is released when they stop.
     */
    fun startLocationUpdates(context: Context) {
        acquireLocationUpdates(context, legacyConsumer)
    }

    fun stopLocationUpdates() {
        releaseLocationUpdates(legacyConsumer)
    }

    private fun hasLocationPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun startLocationUpdatesLocked(context: Context) {
        if (!hasLocationPermission(context) || activeConsumers.isEmpty()) return

        val hasFinePermission = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val request = LocationRequest.Builder(
            if (hasFinePermission) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY,
            2000L
        )
            .setMinUpdateDistanceMeters(5f)
            .build()

        val generation = ++callbackGeneration
        val client = LocationServices.getFusedLocationProviderClient(context)
        val fusion = HeadingSensorFusion(context)
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val location = result.lastLocation ?: return
                val shouldIdentify = synchronized(lock) {
                    if (generation != callbackGeneration || activeConsumers.isEmpty()) {
                        return
                    }
                    fusion.onLocationUpdate(location)
                    val reading = fusion.heading.value
                    _state.update { current ->
                        current.copy(
                            latitude = location.latitude,
                            longitude = location.longitude,
                            bearing = if (location.hasBearing()) location.bearing else current.bearing,
                            speedMps = if (location.hasSpeed()) location.speed else 0f,
                            hasGpsFix = true,
                            fusedHeadingDegrees = reading.trueHeadingDegrees,
                            headingSource = reading.source
                        )
                    }

                    val previous = lastAutoEdrLocation
                    if (previous == null || location.distanceTo(previous) >= AUTO_EDR_DISTANCE_METERS) {
                        lastAutoEdrLocation = Location(location)
                        true
                    } else {
                        false
                    }
                }
                if (AppServicesContainer.isInitialized) {
                    val speedMps = if (location.hasSpeed()) location.speed else 0f
                    val headingDeg = _state.value.fusedHeadingDegrees
                    val timestampMs = location.time.takeIf { it > 0L } ?: System.currentTimeMillis()
                    scope.launch(Dispatchers.IO) {
                        AppServicesContainer.driveTrackLogging.recordLocationIfOptedIn(
                            latitude = location.latitude,
                            longitude = location.longitude,
                            bearingDegrees = headingDeg,
                            speedMps = speedMps,
                            timestampEpochMs = timestampMs
                        )
                    }
                }
                if (shouldIdentify) identifyAt(location.longitude, location.latitude)
            }
        }

        try {
            fusedClient = client
            locationCallback = callback
            headingSensorFusion = fusion.also { it.start() }
            headingJob = scope.launch {
                fusion.heading.collect { reading ->
                    synchronized(lock) {
                        if (generation != callbackGeneration || activeConsumers.isEmpty()) return@collect
                        _state.update {
                            it.copy(
                                fusedHeadingDegrees = reading.trueHeadingDegrees,
                                headingSource = reading.source
                            )
                        }
                    }
                }
            }
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
                .addOnFailureListener {
                    synchronized(lock) {
                        if (generation == callbackGeneration) {
                            stopLocationUpdatesLocked()
                        }
                    }
                }
        } catch (_: SecurityException) {
            stopLocationUpdatesLocked()
        }
    }

    private fun stopLocationUpdatesLocked() {
        callbackGeneration += 1
        val callback = locationCallback
        locationCallback = null
        fusedClient?.let { client ->
            callback?.let { client.removeLocationUpdates(it) }
        }
        fusedClient = null
        headingJob?.cancel()
        headingJob = null
        headingSensorFusion?.stop()
        headingSensorFusion = null
        lastAutoEdrLocation = null
        _state.update { it.copy(hasGpsFix = false) }
    }

    fun identifyAt(lon: Double, lat: Double) {
        val current = _state.value
        val requestId = identifyRequestId.incrementAndGet()
        val client = OgcEdrClient(
            httpClient = AppServicesContainer.httpClient,
            baseUrl = current.edrBaseUrl,
            credentialProvider = AppServicesContainer.credentialProvider
        )
        scope.launch {
            if (identifyRequestId.get() == requestId) {
                _state.update {
                    it.copy(lastIdentifySummary = String.format(Locale.US, "Querying EDR @ %.4f, %.4f...", lat, lon))
                }
            }
            val result = client.queryPositionResult(
                collectionId = current.edrCollectionId,
                lon = lon,
                lat = lat
            )
            if (identifyRequestId.get() == requestId) {
                _state.update { state ->
                    when (result) {
                        is EdrResult.Success -> state.copy(
                            lastIdentifySummary = result.summary,
                            lastIdentifyCoverage = result.coverage,
                            lastEdrResult = result
                        )
                        is EdrResult.RateLimited -> state.copy(
                            lastIdentifySummary = "Rate limited (${result.retryAfterSeconds}s): ${result.message}",
                            lastIdentifyCoverage = null,
                            lastEdrResult = result
                        )
                        is EdrResult.UpstreamError -> state.copy(
                            lastIdentifySummary = "EDR Error: ${result.message}",
                            lastIdentifyCoverage = null,
                            lastEdrResult = result
                        )
                        is EdrResult.Offline -> state.copy(
                            lastIdentifySummary = "Offline: ${result.message}",
                            lastIdentifyCoverage = null,
                            lastEdrResult = result
                        )
                    }
                }
            }
        }
    }

    fun identifyCurrentPosition() {
        val current = _state.value
        identifyAt(current.longitude, current.latitude)
    }

    fun configureOgcLayers(endpoint: String, layers: List<MapLayerConfig>) {
        require(endpoint.isNotBlank()) { "OGC endpoint cannot be blank" }
        _state.update { current ->
            current.copy(
                ogcBaseUrl = endpoint,
                ogcLayers = layers.toList()
            )
        }
    }

    private const val AUTO_EDR_DISTANCE_METERS = 500f
}
