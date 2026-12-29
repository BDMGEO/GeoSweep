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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.net.URI
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// Keep approximate permission usable. With a precise fix, retain the last
// position if a later sample has more than 250 m of horizontal uncertainty.
internal fun shouldRetainPosition(fine: Boolean, hasFix: Boolean, accuracyMeters: Float?): Boolean =
    accuracyMeters != null && (!accuracyMeters.isFinite() || accuracyMeters < 0f ||
        (fine && hasFix && accuracyMeters > 250f))

internal fun shouldStopForCallbackFailure(
    failureGeneration: Long,
    currentGeneration: Long
): Boolean = failureGeneration == currentGeneration

internal fun shouldClearIdentifyingOnFailure(
    cause: Throwable?,
    requestId: Long,
    activeRequestId: Long
): Boolean = cause != null && cause !is CancellationException && requestId == activeRequestId

internal fun isLocationSampleFresh(
    sampleElapsedRealtimeMs: Long,
    nowElapsedRealtimeMs: Long,
    maxAgeMs: Long = 30_000L,
    futureToleranceMs: Long = 2_000L
): Boolean = sampleElapsedRealtimeMs > 0L &&
    nowElapsedRealtimeMs >= 0L &&
    nowElapsedRealtimeMs - sampleElapsedRealtimeMs <= maxAgeMs &&
    sampleElapsedRealtimeMs - nowElapsedRealtimeMs <= futureToleranceMs

enum class GnssProfile(val intervalMs: Long, val minDistanceMeters: Float) {
    DRIVING(intervalMs = 2_000L, minDistanceMeters = 0f),
    STATIONARY(intervalMs = 10_000L, minDistanceMeters = 0f)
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
private const val DEFAULT_OGC_TILE_TEMPLATE_URL = ""
private const val DEFAULT_LATITUDE = 39.0707
private const val DEFAULT_LONGITUDE = -75.5602
private const val DEFAULT_IDENTIFY_SUMMARY = "Tap map or press Identify Here"

sealed interface LocationState {
    val latitude: Double
    val longitude: Double

    data class Fallback(
        override val latitude: Double = DEFAULT_LATITUDE,
        override val longitude: Double = DEFAULT_LONGITUDE,
    ) : LocationState

    data class Cached(
        override val latitude: Double,
        override val longitude: Double,
    ) : LocationState

    data class Live(
        override val latitude: Double,
        override val longitude: Double,
        val bearing: Float = 0f,
        val speedMps: Float = 0f,
        val fixTimestampMs: Long = 0L,
        val gnssProfile: GnssProfile = GnssProfile.DRIVING,
    ) : LocationState

    data class Stale(
        override val latitude: Double,
        override val longitude: Double,
        val bearing: Float = 0f,
        val speedMps: Float = 0f,
        val lastFixTimestampMs: Long = 0L,
    ) : LocationState
}

sealed interface IdentifyState {
    val requestId: Long
    val attribution: String?
    val summary: String

    data class Idle(
        override val summary: String = DEFAULT_IDENTIFY_SUMMARY,
    ) : IdentifyState {
        override val requestId: Long = 0L
        override val attribution: String? = null
    }

    data class Loading(
        override val requestId: Long,
        override val attribution: String?,
        override val summary: String,
    ) : IdentifyState

    data class Succeeded(
        override val requestId: Long,
        override val attribution: String?,
        override val summary: String,
        val coverage: CoverageJson?,
        val result: EdrResult.Success,
    ) : IdentifyState

    data class RateLimited(
        override val requestId: Long,
        override val attribution: String?,
        override val summary: String,
        val result: EdrResult.RateLimited,
    ) : IdentifyState

    data class Failed(
        override val requestId: Long,
        override val attribution: String?,
        override val summary: String,
        val result: EdrResult.UpstreamError? = null,
    ) : IdentifyState

    data class Offline(
        override val requestId: Long,
        override val attribution: String?,
        override val summary: String,
        val result: EdrResult.Offline,
    ) : IdentifyState
}

data class LiveGeoState(
    val location: LocationState = LocationState.Fallback(),
    val identify: IdentifyState = IdentifyState.Idle(),
    val fusedHeadingDegrees: Float = 0f,
    val headingSource: String = "COMPASS",
    val ogcTileTemplateUrl: String = DEFAULT_OGC_TILE_TEMPLATE_URL,
    val ogcBaseUrl: String = DEFAULT_OGC_BASE_URL,
    val ogcLayers: List<MapLayerConfig> = emptyList(),
    val edrBaseUrl: String = DEFAULT_EDR_BASE_URL,
    val edrCollectionId: String = DEFAULT_EDR_COLLECTION_ID,
    val liveGeoJson: String = """{"type":"FeatureCollection","features":[]}"""
) {
    val latitude: Double
        get() = location.latitude

    val longitude: Double
        get() = location.longitude

    val bearing: Float
        get() = when (val loc = location) {
            is LocationState.Live -> loc.bearing
            is LocationState.Stale -> loc.bearing
            is LocationState.Fallback,
            is LocationState.Cached -> 0f
        }

    val speedMps: Float
        get() = when (val loc = location) {
            is LocationState.Live -> loc.speedMps
            is LocationState.Stale -> loc.speedMps
            is LocationState.Fallback,
            is LocationState.Cached -> 0f
        }

    val hasGpsFix: Boolean
        get() = location is LocationState.Live || location is LocationState.Stale

    val hasCachedLocation: Boolean
        get() = location !is LocationState.Fallback

    val lastFixTimestampMs: Long
        get() = when (val loc = location) {
            is LocationState.Live -> loc.fixTimestampMs
            is LocationState.Stale -> loc.lastFixTimestampMs
            is LocationState.Fallback,
            is LocationState.Cached -> 0L
        }

    val locationStale: Boolean
        get() = location is LocationState.Stale

    val gnssProfile: GnssProfile
        get() = when (val loc = location) {
            is LocationState.Live -> loc.gnssProfile
            is LocationState.Fallback,
            is LocationState.Cached,
            is LocationState.Stale -> GnssProfile.DRIVING
        }

    val isIdentifying: Boolean
        get() = identify is IdentifyState.Loading

    val identifyRequestId: Long
        get() = identify.requestId

    val identifyAttribution: String?
        get() = identify.attribution

    val lastIdentifySummary: String
        get() = identify.summary

    val lastIdentifyCoverage: CoverageJson?
        get() = (identify as? IdentifyState.Succeeded)?.coverage

    val lastEdrResult: EdrResult?
        get() = when (val id = identify) {
            is IdentifyState.Succeeded -> id.result
            is IdentifyState.RateLimited -> id.result
            is IdentifyState.Failed -> id.result
            is IdentifyState.Offline -> id.result
            is IdentifyState.Idle,
            is IdentifyState.Loading -> null
        }
}

object LiveGeoRepository {
    private val exceptionHandler = CoroutineExceptionHandler { _, error ->
        // Individual coroutines own their state cleanup so an unrelated failure
        // (heading sensor, watchdog, drive track logging) cannot clear isIdentifying.
        runCatching {
            android.util.Log.w(
                "LiveGeoRepository",
                "Uncaught coroutine failure (${error::class.java.simpleName})",
                error
            )
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + exceptionHandler)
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
    private var locationWatchdog: Job? = null
    private var identifyJob: Job? = null
    private var callbackGeneration = 0L
    private var lastFinePermission = false
    private var lastKnownLocationStore: LastKnownLocationStore? = null
    private var lastPersistedLatLon: Pair<Double, Double>? = null
    private var latestAcceptedFixElapsedRealtimeMs: Long = 0L

    /**
     * Hydrates the initial map coordinates from the locally persisted last valid fix (if any)
     * so cold starts open near the user's real area instead of the hardcoded fallback.
     * Does not overwrite an active live GPS fix and does not mark [LiveGeoState.hasGpsFix] true.
     */
    fun initializePersistence(context: Context) {
        initializePersistence(SharedPreferencesLastKnownLocationStore(context))
    }

    internal fun initializePersistence(store: LastKnownLocationStore) {
        val saved = runCatching { store.load() }.getOrNull()
        synchronized(lock) {
            lastKnownLocationStore = store
            if (saved != null && isValidCoordinate(saved.first, saved.second)) {
                lastPersistedLatLon = saved
                applySeedLocationLocked(saved.first, saved.second)
            }
        }
    }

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
        _state.update { current ->
            val loc = current.location
            if (loc is LocationState.Live) {
                current.copy(location = loc.copy(gnssProfile = initialProfile))
            } else {
                current
            }
        }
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
                val elapsedMs = location.elapsedRealtimeNanos.takeIf { it > 0L }
                    ?.div(1_000_000L) ?: SystemClock.elapsedRealtime()
                if (!isLocationSampleFresh(elapsedMs, SystemClock.elapsedRealtime())) return
                var profileChangedTo: GnssProfile? = null
                var isValidFix = false
                var headingDeg = 0f
                var latLonToPersist: Pair<Double, Double>? = null
                synchronized(lock) {
                    if (generation != callbackGeneration || activeConsumers.isEmpty()) {
                        return
                    }
                    if (isOutOfOrderFixLocked(elapsedMs)) return
                    if (shouldRetainPosition(lastFinePermission, _state.value.hasGpsFix,
                            location.accuracy.takeIf { location.hasAccuracy() })) {
                        markLocationStaleLocked()
                        return
                    }
                    val prevProfile = gnssProfileTracker.currentProfile
                    val valid = isValidCoordinate(location.latitude, location.longitude)
                    isValidFix = valid
                    if (valid) {
                        fusion.onLocationUpdate(location)
                    }
                    val reading = fusion.heading.value
                    headingDeg = reading.trueHeadingDegrees
                    applyFixLocked(
                        latitude = location.latitude,
                        longitude = location.longitude,
                        bearingDegrees = if (location.hasBearing()) location.bearing else null,
                        speedMps = speedMps,
                        elapsedRealtimeMs = elapsedMs,
                        fusedHeadingDegrees = reading.trueHeadingDegrees,
                        headingSource = reading.source
                    )
                    if (valid) {
                        latLonToPersist = selectLocationToPersistLocked(location.latitude, location.longitude)
                    }
                    if (gnssProfileTracker.currentProfile != prevProfile) {
                        profileChangedTo = gnssProfileTracker.currentProfile
                    }
                }
                latLonToPersist?.let { (lat, lon) -> persistLastKnownLocation(lat, lon) }
                profileChangedTo?.let { newProfile ->
                    reconfigureLocationRequest(newProfile)
                }
                if (isValidFix &&
                    AppServicesContainer.isInitialized &&
                    AppServicesContainer.driveTrackLogging.state.value.enabled
                ) {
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
            locationWatchdog = scope.launch {
                while (isActive) {
                    delay(1_000L)
                    synchronized(lock) {
                        if (generation != callbackGeneration || activeConsumers.isEmpty()) return@launch
                        if (_state.value.hasGpsFix && !isLocationSampleFresh(
                                latestAcceptedFixElapsedRealtimeMs, SystemClock.elapsedRealtime()
                            )) {
                            markLocationStaleLocked()
                        }
                    }
                }
            }
            client.lastLocation.addOnSuccessListener { lastLoc ->
                if (lastLoc == null || !isValidCoordinate(lastLoc.latitude, lastLoc.longitude)) {
                    return@addOnSuccessListener
                }
                val latLonToPersist = synchronized(lock) {
                    if (generation != callbackGeneration || activeConsumers.isEmpty()) {
                        return@addOnSuccessListener
                    }
                    if (!applySeedLocationLocked(lastLoc.latitude, lastLoc.longitude)) {
                        return@addOnSuccessListener
                    }
                    selectLocationToPersistLocked(lastLoc.latitude, lastLoc.longitude)
                }
                latLonToPersist?.let { (lat, lon) -> persistLastKnownLocation(lat, lon) }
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
        } catch (_: RuntimeException) {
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
        locationWatchdog?.cancel()
        locationWatchdog = null
        headingSensorFusion?.stop()
        headingSensorFusion = null
        gnssProfileTracker.reset()
        latestAcceptedFixElapsedRealtimeMs = 0L
        _state.update { current ->
            val nextLocation = when (val loc = current.location) {
                is LocationState.Live -> LocationState.Cached(loc.latitude, loc.longitude)
                is LocationState.Stale -> LocationState.Cached(loc.latitude, loc.longitude)
                is LocationState.Cached,
                is LocationState.Fallback -> loc
            }
            current.copy(location = nextLocation)
        }
    }

    private fun buildLocationRequest(hasFinePermission: Boolean, profile: GnssProfile): LocationRequest =
        LocationRequest.Builder(
            if (hasFinePermission) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY,
            profile.intervalMs
        )
            // Keep a periodic heartbeat even when the receiver is stationary.
            .setMinUpdateDistanceMeters(profile.minDistanceMeters)
            .build()

    @SuppressLint("MissingPermission")
    private fun reconfigureLocationRequest(profile: GnssProfile) {
        synchronized(lock) {
            val client = fusedClient ?: return
            val callback = locationCallback ?: return
            val fine = lastFinePermission
            val generation = callbackGeneration
            try {
                client.requestLocationUpdates(
                    buildLocationRequest(fine, profile),
                    callback,
                    Looper.getMainLooper()
                ).addOnFailureListener {
                    synchronized(lock) {
                        if (shouldStopForCallbackFailure(generation, callbackGeneration)) {
                            stopLocationUpdatesLocked()
                        }
                    }
                }
            } catch (_: SecurityException) {
                if (shouldStopForCallbackFailure(generation, callbackGeneration)) {
                    stopLocationUpdatesLocked()
                }
            } catch (_: RuntimeException) {
                if (shouldStopForCallbackFailure(generation, callbackGeneration)) {
                    stopLocationUpdatesLocked()
                }
            }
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
    ) {
        var latLonToPersist: Pair<Double, Double>? = null
        synchronized(lock) {
            val accepted = applyFixLocked(
                latitude = latitude,
                longitude = longitude,
                bearingDegrees = bearingDegrees,
                speedMps = speedMps,
                elapsedRealtimeMs = elapsedRealtimeMs,
                fusedHeadingDegrees = _state.value.fusedHeadingDegrees,
                headingSource = _state.value.headingSource
            )
            if (accepted && isValidCoordinate(latitude, longitude)) {
                latLonToPersist = selectLocationToPersistLocked(latitude, longitude)
            }
        }
        latLonToPersist?.let { (lat, lon) -> persistLastKnownLocation(lat, lon) }
    }

    internal fun seedLocationForTests(latitude: Double, longitude: Double): Boolean {
        val latLonToPersist = synchronized(lock) {
            if (!applySeedLocationLocked(latitude, longitude)) return false
            selectLocationToPersistLocked(latitude, longitude)
        }
        latLonToPersist?.let { (lat, lon) -> persistLastKnownLocation(lat, lon) }
        return true
    }

    internal fun markLocationStale() {
        synchronized(lock) {
            markLocationStaleLocked()
        }
    }

    internal fun resetForTests() {
        synchronized(lock) {
            stopLocationUpdatesLocked()
            lastKnownLocationStore = null
            lastPersistedLatLon = null
            latestAcceptedFixElapsedRealtimeMs = 0L
            gnssProfileTracker.reset()
            _state.value = LiveGeoState()
        }
    }

    private fun applySeedLocationLocked(latitude: Double, longitude: Double): Boolean {
        if (!isValidCoordinate(latitude, longitude) || _state.value.hasGpsFix) {
            return false
        }
        _state.update { current ->
            current.copy(location = LocationState.Cached(latitude, longitude))
        }
        return true
    }

    private fun selectLocationToPersistLocked(latitude: Double, longitude: Double): Pair<Double, Double>? {
        if (lastKnownLocationStore == null || !isValidCoordinate(latitude, longitude)) {
            return null
        }
        val previous = lastPersistedLatLon
        if (previous != null &&
            haversineMeters(previous.first, previous.second, latitude, longitude) < PERSIST_MIN_DISTANCE_METERS
        ) {
            return null
        }
        val next = latitude to longitude
        lastPersistedLatLon = next
        return next
    }

    private fun persistLastKnownLocation(latitude: Double, longitude: Double) {
        val store = synchronized(lock) { lastKnownLocationStore } ?: return
        val coarseLat = kotlin.math.round(latitude * 1_000.0) / 1_000.0
        val coarseLon = kotlin.math.round(longitude * 1_000.0) / 1_000.0
        runCatching { store.save(coarseLat, coarseLon) }
    }

    /** Clears any locally persisted last-known coordinates from disk and memory. */
    fun clearLastKnownLocation() {
        val store = synchronized(lock) {
            lastPersistedLatLon = null
            lastKnownLocationStore
        }
        runCatching { store?.clear() }
        _state.update { current ->
            if (current.location is LocationState.Cached) {
                current.copy(location = LocationState.Fallback(current.latitude, current.longitude))
            } else {
                current
            }
        }
    }

    private fun markLocationStaleLocked() {
        _state.update { current ->
            val loc = current.location
            if (loc is LocationState.Live) {
                current.copy(
                    location = LocationState.Stale(
                        latitude = loc.latitude,
                        longitude = loc.longitude,
                        bearing = loc.bearing,
                        speedMps = loc.speedMps,
                        lastFixTimestampMs = loc.fixTimestampMs,
                    )
                )
            } else {
                current
            }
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
        if (isOutOfOrderFixLocked(elapsedRealtimeMs)) return false
        if (!isValidCoordinate(latitude, longitude)) {
            markLocationStaleLocked()
            return false
        }
        val nextProfile = gnssProfileTracker.update(speedMps, elapsedRealtimeMs)
        if (elapsedRealtimeMs > 0L) {
            latestAcceptedFixElapsedRealtimeMs = maxOf(latestAcceptedFixElapsedRealtimeMs, elapsedRealtimeMs)
        }
        val safeSpeed = if (speedMps.isFinite() && speedMps >= 0f) speedMps else 0f
        _state.update { current ->
            current.copy(
                location = LocationState.Live(
                    latitude = latitude,
                    longitude = longitude,
                    bearing = bearingDegrees?.takeIf { it.isFinite() } ?: current.bearing,
                    speedMps = safeSpeed,
                    fixTimestampMs = System.currentTimeMillis(),
                    gnssProfile = nextProfile,
                ),
                fusedHeadingDegrees = fusedHeadingDegrees,
                headingSource = headingSource
            )
        }
        return true

    }

    private fun isOutOfOrderFixLocked(sampleElapsedRealtimeMs: Long): Boolean =
        sampleElapsedRealtimeMs > 0L &&
            latestAcceptedFixElapsedRealtimeMs > 0L &&
            sampleElapsedRealtimeMs < latestAcceptedFixElapsedRealtimeMs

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

    fun identifyAt(lon: Double, lat: Double): Long = synchronized(lock) {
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
                identify = IdentifyState.Loading(
                    requestId = requestId,
                    attribution = initialAttribution,
                    summary = String.format(Locale.US, "Querying OGC API - EDR @ %.4f, %.4f...", lat, lon),
                )
            )
        }
        val previousJob = synchronized(lock) {
            identifyJob.also { identifyJob = null }
        }
        previousJob?.cancel()
        val launched = scope.launch {
            val (result, attribution) = try {
                when (plan.strategy) {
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
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                EdrResult.UpstreamError(
                    httpCode = 0,
                    message = error.message ?: "Identify request failed",
                    retryable = true
                ) to initialAttribution
            }
            if (identifyRequestId.get() == requestId) {
                _state.update { state ->
                    if (state.identifyRequestId != requestId) return@update state
                    val nextIdentify = when (result) {
                        is EdrResult.Success -> IdentifyState.Succeeded(
                            requestId = requestId,
                            attribution = attribution,
                            summary = result.summary,
                            coverage = result.coverage,
                            result = result,
                        )
                        is EdrResult.RateLimited -> IdentifyState.RateLimited(
                            requestId = requestId,
                            attribution = attribution,
                            summary = "Rate limited (${result.retryAfterSeconds}s): ${result.message}",
                            result = result,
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
                            IdentifyState.Failed(
                                requestId = requestId,
                                attribution = attribution,
                                summary = if (result.httpCode > 0) calmMessage else "EDR Error: ${result.message}",
                                result = result,
                            )
                        }
                        is EdrResult.Offline -> IdentifyState.Offline(
                            requestId = requestId,
                            attribution = attribution,
                            summary = "Offline: ${result.message}",
                            result = result,
                        )
                    }
                    state.copy(identify = nextIdentify)
                }
            }
        }
        launched.invokeOnCompletion { cause ->
            if (shouldClearIdentifyingOnFailure(cause, requestId, identifyRequestId.get())) {
                _state.update { state ->
                    val currentIdentify = state.identify
                    if (currentIdentify is IdentifyState.Loading && currentIdentify.requestId == requestId) {
                        state.copy(
                            identify = IdentifyState.Failed(
                                requestId = requestId,
                                attribution = currentIdentify.attribution,
                                summary = "EDR Error: ${cause?.message ?: "Identify request failed"}",
                                result = null,
                            )
                        )
                    } else {
                        state
                    }
                }
            }
        }
        synchronized(lock) {
            if (identifyRequestId.get() == requestId) {
                identifyJob = launched
            } else {
                launched.cancel()
            }
        }
        requestId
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

    private const val PERSIST_MIN_DISTANCE_METERS = 250.0
}

internal interface LastKnownLocationStore {
    fun load(): Pair<Double, Double>?
    fun save(latitude: Double, longitude: Double)
    fun clear()
}

internal class SharedPreferencesLastKnownLocationStore(
    context: Context
) : LastKnownLocationStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun load(): Pair<Double, Double>? {
        if (!prefs.contains(KEY_LAT_BITS) || !prefs.contains(KEY_LON_BITS)) return null
        val lat = java.lang.Double.longBitsToDouble(prefs.getLong(KEY_LAT_BITS, 0L))
        val lon = java.lang.Double.longBitsToDouble(prefs.getLong(KEY_LON_BITS, 0L))
        return lat to lon
    }

    override fun save(latitude: Double, longitude: Double) {
        prefs.edit()
            .putLong(KEY_LAT_BITS, java.lang.Double.doubleToRawLongBits(latitude))
            .putLong(KEY_LON_BITS, java.lang.Double.doubleToRawLongBits(longitude))
            .apply()
    }

    override fun clear() {
        prefs.edit()
            .remove(KEY_LAT_BITS)
            .remove(KEY_LON_BITS)
            .apply()
    }

    companion object {
        const val PREFS_NAME = "geosweep_last_location"
        private const val KEY_LAT_BITS = "last_lat_bits"
        private const val KEY_LON_BITS = "last_lon_bits"
    }
}
