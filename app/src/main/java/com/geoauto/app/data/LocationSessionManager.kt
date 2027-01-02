package com.geoauto.app.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import com.geoauto.app.location.LocationPowerProfile
import com.geoauto.app.location.PlatformLocationSource
import com.geoauto.app.location.HeadingSensorFusion
import com.geoauto.app.location.GnssSessionTracker
import com.geoauto.app.location.LocationTelemetry
import com.geoauto.app.location.locationTelemetry
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import timber.log.Timber
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Snapshot of GNSS location and fused heading sensor state.
 */
data class LocationSessionState(
    val location: LocationState = LocationState.Fallback(),
    val fusedHeadingDegrees: Float = 0f,
    val headingSource: String = "COMPASS",
    val locationTelemetry: LocationTelemetry? = null,
) {
    val latitude: Double get() = location.latitude
    val longitude: Double get() = location.longitude
    val hasGpsFix: Boolean get() = location is LocationState.Live || location is LocationState.Stale
    val hasCachedLocation: Boolean get() = location !is LocationState.Fallback
    val locationStale: Boolean get() = location is LocationState.Stale
    val bearing: Float
        get() = when (val loc = location) {
            is LocationState.Live -> loc.bearing
            is LocationState.Stale -> loc.bearing
            is LocationState.Fallback,
            is LocationState.Cached -> 0f
        }
}

/**
 * Manages GNSS location leases, heading sensor fusion, staleness detection, and
 * coarse last-known location persistence with zero coupling to networking or EDR identify.
 */
class LocationSessionManager(
    private val onValidFix: ((latitude: Double, longitude: Double, headingDeg: Float, speedMps: Float, timestampEpochMs: Long) -> Unit)? = null,
) {
    private val exceptionHandler = CoroutineExceptionHandler { _, error ->
        runCatching {
            Timber.tag("LocationSessionManager").w(
                error, "Uncaught coroutine failure (%s)", error::class.java.simpleName,
            )
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + exceptionHandler)
    private val _state = MutableStateFlow(LocationSessionState())
    val state: StateFlow<LocationSessionState> = _state.asStateFlow()

    private val lock = Any()
    private val activeConsumers = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
    private val legacyConsumer = Any()
    private val gnssProfileTracker = GnssProfileTracker()

    private var locationJob: Job? = null
    private var platformSource: PlatformLocationSource? = null
    private var gnssSessionTracker: GnssSessionTracker? = null
    private var headingSensorFusion: HeadingSensorFusion? = null
    private var headingJob: Job? = null
    private var locationWatchdog: Job? = null
    private var callbackGeneration = 0L
    private var lastFinePermission = false
    private var lastKnownLocationStore: LastKnownLocationStore? = null
    private var lastPersistedLatLon: Pair<Double, Double>? = null
    private var latestAcceptedFixElapsedRealtimeMs: Long = 0L

    /**
     * Hydrates the initial map coordinates from the locally persisted last valid fix (if any)
     * so cold starts open near the user's real area instead of the hardcoded fallback.
     * Does not overwrite an active live GPS fix and does not mark [LocationSessionState.hasGpsFix] true.
     */
    fun initializePersistence(context: Context) {
        initializePersistence(SharedPreferencesLastKnownLocationStore(context))
    }

    internal fun initializePersistence(store: LastKnownLocationStore) {
        val saved = runCatching { store.load() }.getOrNull()
        synchronized(lock) {
            lastKnownLocationStore = store
            if (saved != null && isValidGeoCoordinate(saved.first, saved.second)) {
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
            if (locationJob == null && activeConsumers.isNotEmpty()) {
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

    fun startLocationUpdates(context: Context) {
        acquireLocationUpdates(context, legacyConsumer)
    }

    fun stopLocationUpdates() {
        releaseLocationUpdates(legacyConsumer)
    }

    @Suppress("LongMethod", "CyclomaticComplexMethod", "NestedBlockDepth")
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
        val generation = ++callbackGeneration
        try {
            val source = PlatformLocationSource(context)
            platformSource = source
            gnssSessionTracker = GnssSessionTracker(context).also { it.start() }
            val fusion = HeadingSensorFusion(context)
            headingSensorFusion = fusion.also { it.start() }
            headingJob = scope.launch {
                fusion.heading.collect { reading ->
                    synchronized(lock) {
                        if (generation != callbackGeneration || activeConsumers.isEmpty()) return@collect
                        _state.update {
                            it.copy(
                                fusedHeadingDegrees = reading.trueHeadingDegrees,
                                headingSource = reading.source,
                            )
                        }
                    }
                }
            }
            source.getBestLastKnownLocation()?.let { cached ->
                val elapsedMs = cached.elapsedRealtimeNanos.takeIf { it > 0L }?.div(NANOS_PER_MILLI) ?: 0L
                if (isValidGeoCoordinate(cached.latitude, cached.longitude) &&
                    elapsedMs > 0L && isLocationSampleFresh(elapsedMs, SystemClock.elapsedRealtime())
                ) {
                    val toPersist = synchronized(lock) {
                        if (generation != callbackGeneration || activeConsumers.isEmpty() ||
                            !applySeedLocationLocked(cached.latitude, cached.longitude)
                        ) return@synchronized null
                        selectLocationToPersistLocked(cached.latitude, cached.longitude)
                    }
                    toPersist?.let { (lat, lon) -> persistLastKnownLocation(lat, lon) }
                }
            }
            observeLocations(source, initialProfile, generation, fusion)
            locationWatchdog = scope.launch {
                while (isActive) {
                    delay(1_000L)
                    synchronized(lock) {
                        if (generation != callbackGeneration || activeConsumers.isEmpty()) return@launch
                        if (_state.value.hasGpsFix &&
                            !isLocationSampleFresh(latestAcceptedFixElapsedRealtimeMs, SystemClock.elapsedRealtime())
                        ) {
                            markLocationStaleLocked()
                        }
                    }
                }
            }
        } catch (_: SecurityException) {
            stopLocationUpdatesLocked()
        } catch (_: RuntimeException) {
            stopLocationUpdatesLocked()
        }
    }

    private fun observeLocations(
        source: PlatformLocationSource,
        profile: GnssProfile,
        generation: Long,
        fusion: HeadingSensorFusion,
    ) {
        locationJob = scope.launch {
            try {
                source.observeLocation(profile.toLocationPowerProfile())
                    .collect { applyLocationSample(it, generation, fusion) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: SecurityException) {
                synchronized(lock) { if (generation == callbackGeneration) stopLocationUpdatesLocked() }
            } catch (_: RuntimeException) {
                synchronized(lock) {
                    if (generation == callbackGeneration && activeConsumers.isNotEmpty()) {
                        locationJob = null
                        markLocationStaleLocked()
                    }
                }
            }
        }
    }

    @Suppress("LongMethod", "CyclomaticComplexMethod", "ReturnCount")
    private fun applyLocationSample(
        location: android.location.Location,
        generation: Long,
        fusion: HeadingSensorFusion,
    ) {
                // Accept both hardware and mock locations so external Bluetooth/USB RTK GNSS receivers work.
                val speedMps = if (location.hasSpeed()) location.speed else 0f
                val elapsedMs = location.elapsedRealtimeNanos.takeIf { it > 0L }
                    ?.div(NANOS_PER_MILLI) ?: SystemClock.elapsedRealtime()
                if (!isLocationSampleFresh(elapsedMs, SystemClock.elapsedRealtime())) return
                var profileChangedTo: GnssProfile? = null
                var isValidFix = false
                var headingDeg = 0f
                var latLonToPersist: Pair<Double, Double>? = null
                synchronized(lock) {
                    if (generation != callbackGeneration || activeConsumers.isEmpty()) return
                    if (isOutOfOrderFixLocked(elapsedMs)) return
                    if (shouldRetainPosition(
                            lastFinePermission,
                            _state.value.hasGpsFix,
                            location.accuracy.takeIf { location.hasAccuracy() },
                        )
                    ) {
                        markLocationStaleLocked()
                        return
                    }
                    val prevProfile = gnssProfileTracker.currentProfile
                    val valid = isValidGeoCoordinate(location.latitude, location.longitude)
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
                        headingSource = reading.source,
                    )
                    if (valid) {
                        _state.update { current ->
                            val live = current.location as? LocationState.Live ?: return@update current
                            current.copy(location = live.copy(
                                accuracyMeters = location.accuracy.takeIf { location.hasAccuracy() && it.isFinite() },
                                provider = location.provider,
                            ), locationTelemetry = locationTelemetry(location).copy(
                                cadenceHz = current.locationTelemetry?.fixElapsedMs
                                    ?.takeIf { it > 0 && elapsedMs > it }
                                    ?.let { MILLIS_PER_SECOND / (elapsedMs - it) },
                            ))
                        }
                    }
                    if (valid) {
                        latLonToPersist = selectLocationToPersistLocked(location.latitude, location.longitude)
                    }
                    if (gnssProfileTracker.currentProfile != prevProfile) {
                        profileChangedTo = gnssProfileTracker.currentProfile
                    }
                }
                latLonToPersist?.let { (lat, lon) -> persistLastKnownLocation(lat, lon) }
                profileChangedTo?.let { newProfile ->
                    synchronized(lock) {
                        if (generation == callbackGeneration && activeConsumers.isNotEmpty()) {
                            locationJob?.cancel()
                            platformSource?.let { observeLocations(it, newProfile, generation, fusion) }
                        }
                    }
                }
                if (isValidFix && onValidFix != null) {
                    val timestampMs = location.time.takeIf { it > 0L } ?: System.currentTimeMillis()
                    scope.launch(Dispatchers.IO) {
                        onValidFix.invoke(
                            location.latitude,
                            location.longitude,
                            headingDeg,
                            speedMps,
                            timestampMs,
                        )
                    }
                }
    }

    private fun stopLocationUpdatesLocked() {
        callbackGeneration += 1
        locationJob?.cancel()
        locationJob = null
        platformSource = null
        gnssSessionTracker?.stop()
        gnssSessionTracker = null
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
            current.copy(location = nextLocation, locationTelemetry = null)
        }
    }

    private fun GnssProfile.toLocationPowerProfile() = when (this) {
        GnssProfile.DRIVING -> LocationPowerProfile.ACTIVE_HUD
        GnssProfile.STATIONARY -> LocationPowerProfile.BALANCED
    }

    internal fun processPlatformLocationForTests(location: android.location.Location) {
        synchronized(lock) {
            val fusion = headingSensorFusion ?: return
            applyLocationSample(location, callbackGeneration, fusion)
        }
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
                headingSource = _state.value.headingSource,
            )
            if (accepted && isValidGeoCoordinate(latitude, longitude)) {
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
            _state.value = LocationSessionState()
        }
    }

    private fun applySeedLocationLocked(latitude: Double, longitude: Double): Boolean {
        if (!isValidGeoCoordinate(latitude, longitude) || _state.value.hasGpsFix) {
            return false
        }
        _state.update { current ->
            current.copy(location = LocationState.Cached(latitude, longitude))
        }
        return true
    }

    private fun selectLocationToPersistLocked(latitude: Double, longitude: Double): Pair<Double, Double>? {
        if (lastKnownLocationStore == null || !isValidGeoCoordinate(latitude, longitude)) {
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
        headingSource: String,
    ): Boolean {
        if (isOutOfOrderFixLocked(elapsedRealtimeMs)) return false
        if (!isValidGeoCoordinate(latitude, longitude)) {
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
                headingSource = headingSource,
            )
        }
        return true
    }

    private fun isOutOfOrderFixLocked(sampleElapsedRealtimeMs: Long): Boolean =
        sampleElapsedRealtimeMs > 0L &&
            latestAcceptedFixElapsedRealtimeMs > 0L &&
            sampleElapsedRealtimeMs < latestAcceptedFixElapsedRealtimeMs

    private companion object {
        const val PERSIST_MIN_DISTANCE_METERS = 250.0
        const val MILLIS_PER_SECOND = 1_000.0
        const val NANOS_PER_MILLI = 1_000_000L
    }
}
