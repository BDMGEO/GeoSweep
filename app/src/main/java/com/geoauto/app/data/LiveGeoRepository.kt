package com.geoauto.app.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.os.Looper
import android.os.SystemClock
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.location.HeadingSensorFusion
import com.geoauto.app.offline.MapLayerConfig
import com.google.android.gms.location.LocationAvailability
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
import java.net.URI
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class GnssProfile(val intervalMs: Long, val minDistanceMeters: Float) {
    DRIVING(intervalMs = 2_000L, minDistanceMeters = 5f),
    STATIONARY(intervalMs = 10_000L, minDistanceMeters = 15f)
}

internal class GnssProfileTracker(
    initialProfile: GnssProfile = GnssProfile.DRIVING
) {
    var currentProfile: GnssProfile = initialProfile
        private set
    private var lowSpeedSinceElapsedMs: Long? = null

    fun update(speedMps: Float, elapsedRealtimeMs: Long): GnssProfile {
        val safeSpeed = if (speedMps.isFinite() && speedMps >= 0f) speedMps else 0f
        when (currentProfile) {
            GnssProfile.DRIVING -> {
                if (safeSpeed < STATIONARY_SPEED_THRESHOLD_MPS) {
                    val since = lowSpeedSinceElapsedMs
                    if (since == null) {
                        lowSpeedSinceElapsedMs = elapsedRealtimeMs
                    } else if (elapsedRealtimeMs - since >= STATIONARY_DWELL_MS) {
                        currentProfile = GnssProfile.STATIONARY
                    }
                } else {
                    lowSpeedSinceElapsedMs = null
                }
            }
            GnssProfile.STATIONARY -> {
                if (safeSpeed > DRIVING_PROMOTE_SPEED_MPS) {
                    currentProfile = GnssProfile.DRIVING
                    lowSpeedSinceElapsedMs = null
                }
            }
        }
        return currentProfile
    }

    fun reset() {
        currentProfile = GnssProfile.DRIVING
        lowSpeedSinceElapsedMs = null
    }

    companion object {
        const val STATIONARY_SPEED_THRESHOLD_MPS = 1.0f
        const val DRIVING_PROMOTE_SPEED_MPS = 1.5f
        const val STATIONARY_DWELL_MS = 30_000L
    }
}

private const val DEFAULT_OGC_BASE_URL = "https://edr.geosweep.app"
private const val DEFAULT_EDR_BASE_URL = "https://edr.geosweep.app"
private const val DEFAULT_EDR_COLLECTION_ID = "surface-weather"
private const val DEFAULT_OGC_TILE_TEMPLATE_URL =
    "https://satcorps.larc.nasa.gov/api/zarr/datasets/gcc_geo_leo_spatial/tiles/WebMercatorQuad/{z}/{y}/{x}" +
        "?variables=cloud_eff_particle_size&width=256&height=256&colorscalerange=2%2C60" +
        "&belowmincolor=%2300000000&abovemaxcolor=%23fde725&style=raster%2Fcustom" +
        "&colormap=%7B%220%22%3A%22%2300000000%22%2C%2240%22%3A%22%23440154%22%2C%22110%22%3A%22%2331688e%22%2C%22185%22%3A%22%2335b779%22%2C%22255%22%3A%22%23fde725%22%7D"

data class LiveGeoState(
    val latitude: Double = 39.0707,
    val longitude: Double = -75.5602,
    val bearing: Float = 0f,
    val speedMps: Float = 0f,
    val hasGpsFix: Boolean = false,
    val locationStale: Boolean = false,
    val gnssProfile: GnssProfile = GnssProfile.DRIVING,
    val autoIdentifyWhileDrivingEnabled: Boolean = false,
    val fusedHeadingDegrees: Float = 0f,
    val headingSource: String = "COMPASS",
    val ogcTileTemplateUrl: String = DEFAULT_OGC_TILE_TEMPLATE_URL,
    val ogcBaseUrl: String = DEFAULT_OGC_BASE_URL,
    val ogcLayers: List<MapLayerConfig> = emptyList(),
    val edrBaseUrl: String = DEFAULT_EDR_BASE_URL,
    val edrCollectionId: String = DEFAULT_EDR_COLLECTION_ID,
    val isIdentifying: Boolean = false,
    val identifyAttribution: String? = null,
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
    private val gnssProfileTracker = GnssProfileTracker()

    private var fusedClient: com.google.android.gms.location.FusedLocationProviderClient? = null
    private var locationCallback: LocationCallback? = null
    private var headingSensorFusion: HeadingSensorFusion? = null
    private var headingJob: Job? = null
    private var callbackGeneration = 0L
    private var lastAutoEdrLatLon: Pair<Double, Double>? = null
    private var lastFinePermission = false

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
        lastFinePermission = hasFinePermission
        gnssProfileTracker.reset()
        val initialProfile = gnssProfileTracker.currentProfile
        _state.update { it.copy(gnssProfile = initialProfile) }
        val request = buildLocationRequest(hasFinePermission, initialProfile)

        val generation = ++callbackGeneration
        val client = LocationServices.getFusedLocationProviderClient(context)
        val fusion = HeadingSensorFusion(context)
        val callback = object : LocationCallback() {
            override fun onLocationAvailability(availability: LocationAvailability) {
                if (!availability.isLocationAvailable) {
                    synchronized(lock) {
                        if (generation != callbackGeneration || activeConsumers.isEmpty()) return
                        markLocationStaleLocked()
                    }
                }
            }

            override fun onLocationResult(result: LocationResult) {
                val location = result.lastLocation ?: return
                // Accept both hardware and mock locations so external Bluetooth/USB RTK GNSS receivers work.
                val speedMps = if (location.hasSpeed()) location.speed else 0f
                val elapsedMs = SystemClock.elapsedRealtime()
                var profileChangedTo: GnssProfile? = null
                var isValidFix = false
                val shouldIdentify = synchronized(lock) {
                    if (generation != callbackGeneration || activeConsumers.isEmpty()) {
                        return
                    }
                    val prevProfile = gnssProfileTracker.currentProfile
                    val valid = isValidCoordinate(location.latitude, location.longitude)
                    isValidFix = valid
                    if (valid) {
                        fusion.onLocationUpdate(location)
                    }
                    val reading = fusion.heading.value
                    val triggered = applyFixLocked(
                        latitude = location.latitude,
                        longitude = location.longitude,
                        bearingDegrees = if (location.hasBearing()) location.bearing else null,
                        speedMps = speedMps,
                        elapsedRealtimeMs = elapsedMs,
                        fusedHeadingDegrees = reading.trueHeadingDegrees,
                        headingSource = reading.source
                    )
                    if (gnssProfileTracker.currentProfile != prevProfile) {
                        profileChangedTo = gnssProfileTracker.currentProfile
                    }
                    triggered
                }
                profileChangedTo?.let { newProfile ->
                    reconfigureLocationRequest(newProfile)
                }
                if (isValidFix && AppServicesContainer.isInitialized) {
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
        lastAutoEdrLatLon = null
        gnssProfileTracker.reset()
        _state.update { it.copy(hasGpsFix = false, gnssProfile = GnssProfile.DRIVING) }
    }

    private fun buildLocationRequest(hasFinePermission: Boolean, profile: GnssProfile): LocationRequest =
        LocationRequest.Builder(
            if (hasFinePermission) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY,
            profile.intervalMs
        )
            .setMinUpdateDistanceMeters(profile.minDistanceMeters)
            .build()

    @SuppressLint("MissingPermission")
    private fun reconfigureLocationRequest(profile: GnssProfile) {
        val client: com.google.android.gms.location.FusedLocationProviderClient
        val callback: LocationCallback
        val fine: Boolean
        synchronized(lock) {
            client = fusedClient ?: return
            callback = locationCallback ?: return
            fine = lastFinePermission
        }
        try {
            client.requestLocationUpdates(
                buildLocationRequest(fine, profile),
                callback,
                Looper.getMainLooper()
            )
        } catch (_: SecurityException) {
            synchronized(lock) { stopLocationUpdatesLocked() }
        }
    }

    fun setAutoIdentifyWhileDrivingEnabled(enabled: Boolean) {
        synchronized(lock) {
            if (!enabled) {
                lastAutoEdrLatLon = null
            }
            _state.update { it.copy(autoIdentifyWhileDrivingEnabled = enabled) }
        }
    }

    fun identifyExplicitlyAt(lon: Double, lat: Double) {
        identifyAt(lon, lat)
    }

    internal fun processFixForState(
        latitude: Double,
        longitude: Double,
        bearingDegrees: Float? = null,
        speedMps: Float = 0f,
        elapsedRealtimeMs: Long = 0L,
        triggerEdr: (Double, Double) -> Unit = { lon, lat -> identifyAt(lon, lat) }
    ): Boolean {
        val shouldIdentify = synchronized(lock) {
            applyFixLocked(
                latitude = latitude,
                longitude = longitude,
                bearingDegrees = bearingDegrees,
                speedMps = speedMps,
                elapsedRealtimeMs = elapsedRealtimeMs,
                fusedHeadingDegrees = _state.value.fusedHeadingDegrees,
                headingSource = _state.value.headingSource
            )
        }
        if (shouldIdentify) {
            triggerEdr(longitude, latitude)
        }
        return shouldIdentify
    }

    internal fun markLocationStale() {
        synchronized(lock) {
            markLocationStaleLocked()
        }
    }

    internal fun resetForTests() {
        synchronized(lock) {
            stopLocationUpdatesLocked()
            lastAutoEdrLatLon = null
            gnssProfileTracker.reset()
            _state.value = LiveGeoState()
        }
    }

    private fun markLocationStaleLocked() {
        _state.update { current ->
            current.copy(locationStale = true)
        }
    }

    private fun applyFixLocked(
        latitude: Double,
        longitude: Double,
        bearingDegrees: Float?,
        speedMps: Float,
        elapsedRealtimeMs: Long,
        fusedHeadingDegrees: Float,
        headingSource: String
    ): Boolean {
        if (!isValidCoordinate(latitude, longitude)) {
            markLocationStaleLocked()
            return false
        }
        val nextProfile = gnssProfileTracker.update(speedMps, elapsedRealtimeMs)
        val safeSpeed = if (speedMps.isFinite() && speedMps >= 0f) speedMps else 0f
        _state.update { current ->
            current.copy(
                latitude = latitude,
                longitude = longitude,
                bearing = bearingDegrees?.takeIf { it.isFinite() } ?: current.bearing,
                speedMps = safeSpeed,
                hasGpsFix = true,
                locationStale = false,
                gnssProfile = nextProfile,
                fusedHeadingDegrees = fusedHeadingDegrees,
                headingSource = headingSource
            )
        }

        if (!_state.value.autoIdentifyWhileDrivingEnabled) {
            return false
        }
        val previous = lastAutoEdrLatLon
        return if (previous == null ||
            haversineMeters(previous.first, previous.second, latitude, longitude) >= AUTO_EDR_DISTANCE_METERS
        ) {
            lastAutoEdrLatLon = latitude to longitude
            true
        } else {
            false
        }
    }

    private fun isValidCoordinate(latitude: Double, longitude: Double): Boolean =
        latitude.isFinite() &&
            longitude.isFinite() &&
            latitude in -90.0..90.0 &&
            longitude in -180.0..180.0 &&
            !(latitude == 0.0 && longitude == 0.0)

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val earthRadiusM = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        return 2.0 * earthRadiusM * atan2(sqrt(a), sqrt(1.0 - a))
    }

    fun identifyAt(lon: Double, lat: Double) {
        val current = _state.value
        val requestId = identifyRequestId.incrementAndGet()
        val configuredCollectionUrl = if (current.edrBaseUrl.trimEnd('/').equals(
                EdrEndpointResolverAndFallback.NOAA_NWS_BASE_URL,
                ignoreCase = true
            )
        ) {
            EdrEndpointResolverAndFallback.NOAA_NWS_BASE_URL
        } else {
            "${current.edrBaseUrl.trimEnd('/')}/collections/${current.edrCollectionId.trim()}"
        }
        val plan = EdrEndpointResolverAndFallback.resolvePlan(
            configuredCollectionUrl = configuredCollectionUrl,
            lon = lon,
            lat = lat
        )
        val initialAttribution = when (plan.strategy) {
            EdrEndpointResolverAndFallback.IdentifyStrategy.CUSTOM_OGC_EDR ->
                runCatching { URI(current.edrBaseUrl).host }.getOrNull() ?: current.edrBaseUrl
            EdrEndpointResolverAndFallback.IdentifyStrategy.NWS_PRIMARY_THEN_EDR_BRIDGE -> null
            EdrEndpointResolverAndFallback.IdentifyStrategy.GLOBAL_EDR_BRIDGE_DIRECT ->
                NwsPointTelemetryClient.GEO_EDR_BRIDGE_ATTRIBUTION
        }
        // Publish the in-flight state synchronously so the UI never treats the previous
        // result as the answer for this new point while the request is being launched.
        _state.update {
            it.copy(
                isIdentifying = true,
                identifyAttribution = initialAttribution,
                lastIdentifySummary = String.format(Locale.US, "Querying OGC API - EDR @ %.4f, %.4f...", lat, lon),
                lastIdentifyCoverage = null
            )
        }
        scope.launch {
            val (result, attribution) = when (plan.strategy) {
                EdrEndpointResolverAndFallback.IdentifyStrategy.NWS_PRIMARY_THEN_EDR_BRIDGE -> {
                    val response = NwsPointTelemetryClient(
                        httpClient = AppServicesContainer.httpClient
                    ).queryPoint(lon = lon, lat = lat)
                    response.result to response.attribution
                }
                EdrEndpointResolverAndFallback.IdentifyStrategy.GLOBAL_EDR_BRIDGE_DIRECT -> {
                    val client = OgcEdrClient(
                        httpClient = AppServicesContainer.httpClient,
                        baseUrl = "https://edr.geosweep.app",
                        credentialProvider = com.geoauto.app.data.network.NoOgcCredentialProvider
                    )
                    val edrResult = client.queryPositionResult(
                        collectionId = DEFAULT_EDR_COLLECTION_ID,
                        lon = lon,
                        lat = lat
                    )
                    edrResult to NwsPointTelemetryClient.GEO_EDR_BRIDGE_ATTRIBUTION
                }
                EdrEndpointResolverAndFallback.IdentifyStrategy.CUSTOM_OGC_EDR -> {
                    val client = OgcEdrClient(
                        httpClient = AppServicesContainer.httpClient,
                        baseUrl = current.edrBaseUrl,
                        credentialProvider = AppServicesContainer.credentialProvider
                    )
                    val edrResult = client.queryPositionResult(
                        collectionId = current.edrCollectionId,
                        lon = lon,
                        lat = lat
                    )
                    edrResult to initialAttribution
                }
            }
            if (identifyRequestId.get() == requestId) {
                _state.update { state ->
                    when (result) {
                        is EdrResult.Success -> state.copy(
                            isIdentifying = false,
                            identifyAttribution = attribution,
                            lastIdentifySummary = result.summary,
                            lastIdentifyCoverage = result.coverage,
                            lastEdrResult = result
                        )
                        is EdrResult.RateLimited -> state.copy(
                            isIdentifying = false,
                            identifyAttribution = attribution,
                            lastIdentifySummary = "Rate limited (${result.retryAfterSeconds}s): ${result.message}",
                            lastIdentifyCoverage = null,
                            lastEdrResult = result
                        )
                        is EdrResult.UpstreamError -> {
                            val mapped = EdrEndpointResolverAndFallback.mapHttpFailure(result.httpCode)
                            val calmMessage = when (mapped) {
                                is EdrEndpointResolverAndFallback.SafeIdentifyOutcome.OutOfCoverage ->
                                    "${mapped.message} ${mapped.suggestedAction}"
                                is EdrEndpointResolverAndFallback.SafeIdentifyOutcome.UpstreamError ->
                                    mapped.userMessage
                                is EdrEndpointResolverAndFallback.SafeIdentifyOutcome.Success ->
                                    result.message
                            }
                            state.copy(
                                isIdentifying = false,
                                identifyAttribution = attribution,
                                lastIdentifySummary = if (result.httpCode > 0) calmMessage else "EDR Error: ${result.message}",
                                lastIdentifyCoverage = null,
                                lastEdrResult = result
                            )
                        }
                        is EdrResult.Offline -> state.copy(
                            isIdentifying = false,
                            identifyAttribution = attribution,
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

    fun configureEdrEndpoint(baseUrl: String, collectionId: String) {
        require(baseUrl.isNotBlank()) { "EDR base URL cannot be blank" }
        require(collectionId.isNotBlank()) { "EDR collection ID cannot be blank" }
        _state.update { current ->
            current.copy(
                edrBaseUrl = baseUrl.trim(),
                edrCollectionId = collectionId.trim()
            )
        }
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
