package com.geoauto.app.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import com.geoauto.app.offline.MapLayerConfig
import kotlinx.coroutines.CancellationException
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

internal fun hasLocationPermission(context: Context): Boolean =
    context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED ||
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

internal fun isValidGeoCoordinate(latitude: Double, longitude: Double): Boolean =
    latitude.isFinite() &&
        longitude.isFinite() &&
        latitude in -90.0..90.0 &&
        longitude in -180.0..180.0 &&
        !(latitude == 0.0 && longitude == 0.0)

internal fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val earthRadiusM = 6_371_000.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
        sin(dLon / 2) * sin(dLon / 2)
    return 2.0 * earthRadiusM * atan2(sqrt(a), sqrt(1.0 - a))
}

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

internal const val DEFAULT_OGC_BASE_URL = "https://edr.geosweep.app"
internal const val DEFAULT_EDR_BASE_URL = "https://edr.geosweep.app"
internal const val DEFAULT_EDR_COLLECTION_ID = "surface-weather"
internal const val DEFAULT_OGC_TILE_TEMPLATE_URL = ""
internal const val DEFAULT_LATITUDE = 39.0707
internal const val DEFAULT_LONGITUDE = -75.5602
internal const val DEFAULT_IDENTIFY_SUMMARY = "Tap map or press Identify Here"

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
        val lat = Double.fromBits(prefs.getLong(KEY_LAT_BITS, 0L))
        val lon = Double.fromBits(prefs.getLong(KEY_LON_BITS, 0L))
        return lat to lon
    }

    override fun save(latitude: Double, longitude: Double) {
        prefs.edit()
            .putLong(KEY_LAT_BITS, latitude.toRawBits())
            .putLong(KEY_LON_BITS, longitude.toRawBits())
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
