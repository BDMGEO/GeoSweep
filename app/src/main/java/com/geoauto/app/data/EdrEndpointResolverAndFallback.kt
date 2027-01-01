package com.geoauto.app.data

import java.util.Locale
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Explicit point-query routing. Custom sources are never silently failed over. */
object EdrEndpointResolverAndFallback {
    const val NOAA_NWS_BASE_URL = DefaultEndpoints.NOAA_NWS_BASE_URL

    enum class IdentifyStrategy { CUSTOM_OGC_EDR, NWS_ONLY, UNSUPPORTED_REGION }

    data class ResolvedIdentifyPlan(
        val strategy: IdentifyStrategy,
        val primaryUrl: String,
        val fallbackUrl: String? = null,
        val normalizedCoordsWkt: String,
    )

    sealed class SafeIdentifyOutcome {
        data class Success(
            val sourceLabel: String,
            val summaryLines: List<String>,
            val observedUtc: String?,
        ) : SafeIdentifyOutcome()

        data class OutOfCoverage(
            val message: String,
            val suggestedAction: String,
        ) : SafeIdentifyOutcome()

        data class UpstreamError(
            val httpCode: Int?,
            val userMessage: String,
            val retryAfterSeconds: Long? = null,
        ) : SafeIdentifyOutcome()
    }

    private const val HTTPS_DEFAULT_PORT = 443
    private const val SPATIAL_EXTENT_SIZE = 4
    private const val NORTH_INDEX = 3
    private const val MIN_LAT = -90.0
    private const val MAX_LAT = 90.0
    private const val MIN_LON = -180.0
    private const val MAX_LON = 180.0

    fun isLegacyBrokenDefault(url: String?): Boolean {
        if (url.isNullOrBlank()) return true
        val parsed = url.trim().toHttpUrlOrNull() ?: return false
        val isCleanHttps = parsed.isHttps &&
            parsed.username.isEmpty() &&
            parsed.password.isEmpty() &&
            parsed.port == HTTPS_DEFAULT_PORT &&
            parsed.query == null &&
            parsed.fragment == null
        if (!isCleanHttps) return false
        val path = parsed.encodedPath.trimEnd('/')
        return (parsed.host == "edr.geosweep.app" && (path.isEmpty() || path == "/collections/surface-weather")) ||
            (parsed.host == "demo.pygeoapi.io" && path == "/master/collections/icoads-sst") ||
            (
                parsed.host == "api.weather.gc.ca" && (
                    path.equals("/collections/weather:rdpa:10km:24f", true) ||
                        path.equals("/collections/weather%3Ardpa%3A10km%3A24f", true)
                    )
                ) ||
            (parsed.host == "api.open-meteo.com" && (path.isEmpty() || path == "/v1/forecast"))
    }

    fun isWithinUsNwsBounds(lat: Double, lon: Double): Boolean = UsIdentifyBoundary.contains(lat, lon)
    fun isBoundaryAvailable(): Boolean = UsIdentifyBoundary.isAvailable()

    fun formatCrs84PointWkt(lon: Double, lat: Double): String {
        require(lon in MIN_LON..MAX_LON && lat in MIN_LAT..MAX_LAT)
        return String.format(Locale.US, "POINT(%.5f %.5f)", lon, lat)
    }

    fun buildPositionQueryUrl(baseCollectionUrl: String, lon: Double, lat: Double): String {
        val coords = formatCrs84PointWkt(lon, lat).replace(" ", "%20")
        return "${baseCollectionUrl.trim().trimEnd('/')}/position?coords=$coords&f=json"
    }

    fun resolvePlan(
        configuredCollectionUrl: String?,
        lon: Double,
        lat: Double,
        spatialExtent: List<Double>? = null,
    ): ResolvedIdentifyPlan {
        val wkt = formatCrs84PointWkt(lon, lat)
        val configured = configuredCollectionUrl?.trim()?.trimEnd('/')
        val custom = !configured.isNullOrBlank() && !isLegacyBrokenDefault(configured) &&
            !configured.equals(NOAA_NWS_BASE_URL.trimEnd('/'), true)
        return when {
            custom && spatialExtentContains(spatialExtent, lon, lat) -> ResolvedIdentifyPlan(
                IdentifyStrategy.CUSTOM_OGC_EDR,
                buildPositionQueryUrl(configured, lon, lat),
                normalizedCoordsWkt = wkt,
            )
            !isBoundaryAvailable() || !isWithinUsNwsBounds(lat, lon) -> unsupported(wkt)
            else -> ResolvedIdentifyPlan(
                IdentifyStrategy.NWS_ONLY,
                String.format(Locale.US, "%s/points/%.4f,%.4f", NOAA_NWS_BASE_URL, lat, lon),
                normalizedCoordsWkt = wkt,
            )
        }
    }

    @Suppress("ReturnCount")
    fun spatialExtentContains(extent: List<Double>?, lon: Double, lat: Double): Boolean {
        if (extent == null) return true
        if (extent.size != SPATIAL_EXTENT_SIZE || extent.any { !it.isFinite() }) return false
        val west = extent[0]
        val south = extent[1]
        val east = extent[2]
        val north = extent[NORTH_INDEX]
        val boundsValid = west in MIN_LON..MAX_LON &&
            east in MIN_LON..MAX_LON &&
            south in MIN_LAT..MAX_LAT &&
            north in MIN_LAT..MAX_LAT &&
            south <= north
        return boundsValid && lat in south..north && if (west <= east) lon in west..east else lon >= west || lon <= east
    }

    private fun unsupported(wkt: String) =
        ResolvedIdentifyPlan(IdentifyStrategy.UNSUPPORTED_REGION, "", normalizedCoordsWkt = wkt)

    fun mapHttpFailure(httpCode: Int, retryAfterSeconds: Long? = null): SafeIdentifyOutcome = when (httpCode) {
        404 -> SafeIdentifyOutcome.OutOfCoverage(
            "No point telemetry available at this coordinate.",
            "Add a regional OGC API - EDR server in Map Layers.",
        )
        429, 503 -> SafeIdentifyOutcome.UpstreamError(
            httpCode,
            if (retryAfterSeconds != null) {
                "Telemetry server cooling down (${retryAfterSeconds}s). Retry shortly."
            } else {
                "Telemetry server temporarily busy. Retry shortly."
            },
            retryAfterSeconds,
        )
        400 -> SafeIdentifyOutcome.UpstreamError(
            400,
            "Endpoint rejected EDR position query. Confirm the collection supports OGC API - EDR /position.",
        )
        else -> SafeIdentifyOutcome.UpstreamError(
            httpCode,
            "Telemetry request failed (HTTP $httpCode). Tap Retry or check Network Diagnostics.",
        )
    }
}
