package com.geoauto.app.data

import java.util.Locale

/**
 * Fix for TR-001 & TR-002:
 * Eliminates the inland HTTP 500 trap caused by falling back to demo.pygeoapi.io icoads-sst
 * when api.weather.gov returns HTTP 404 outside US coverage, and blocks known non-EDR endpoints
 * (such as api.weather.gc.ca OGC Coverages GRIB2 collections) from silently breaking first-run Identify.
 *
 * Integration point:
 *   Wire inside LiveGeoRepository.identifyAt(lon, lat) and NwsPointTelemetryClient.
 */
object EdrEndpointResolverAndFallback {

    const val DEFAULT_GEOSWEEP_EDR_COLLECTION_URL =
        "https://edr.geosweep.app/collections/surface-weather"

    const val NOAA_NWS_BASE_URL = "https://api.weather.gov"

    /** Legacy endpoints known to fail /position queries in default catalog builds. */
    private val LEGACY_BROKEN_DEFAULT_SUBSTRINGS = listOf(
        "demo.pygeoapi.io/master/collections/icoads-sst",
        "api.weather.gc.ca/collections/weather:rdpa:10km:24f",
    )

    enum class IdentifyStrategy {
        /** User explicitly configured a custom OGC API - EDR collection URL. */
        CUSTOM_OGC_EDR,
        /** US / Territories coordinate: query NOAA/NWS first, fallback to GeoSweep EDR Bridge. */
        NWS_PRIMARY_THEN_EDR_BRIDGE,
        /** Non-US coordinate: query GeoSweep Global EDR Bridge directly (never icoads-sst). */
        GLOBAL_EDR_BRIDGE_DIRECT,
    }

    data class ResolvedIdentifyPlan(
        val strategy: IdentifyStrategy,
        val primaryUrl: String,
        val fallbackUrl: String?,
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

    fun isLegacyBrokenDefault(url: String?): Boolean {
        if (url.isNullOrBlank()) return true
        val lower = url.trim().lowercase(Locale.US)
        return LEGACY_BROKEN_DEFAULT_SUBSTRINGS.any { lower.contains(it) }
    }

    fun isWithinUsNwsBounds(lat: Double, lon: Double): Boolean {
        if (!lat.isFinite() || !lon.isFinite()) return false
        val inConus = lat in 24.3..49.4 && lon in -125.0..-66.8
        val inAlaskaWest = lat in 51.2..71.5 && lon in -180.0..-129.9
        val inAlaskaEast = lat in 51.2..55.5 && lon in 172.0..180.0
        val inHawaii = lat in 18.8..22.3 && lon in -160.3..-154.7
        val inPrUsvi = lat in 17.6..18.6 && lon in -67.3..-64.5
        val inGuamCnmi = lat in 13.1..20.6 && lon in 144.5..146.2
        val inAmericanSamoa = lat in -14.6..-11.0 && lon in -171.2..-168.0
        return inConus || inAlaskaWest || inAlaskaEast || inHawaii || inPrUsvi || inGuamCnmi || inAmericanSamoa
    }

    fun formatCrs84PointWkt(lon: Double, lat: Double): String {
        require(lon in -180.0..180.0) { "Longitude out of CRS84 range: $lon" }
        require(lat in -90.0..90.0) { "Latitude out of CRS84 range: $lat" }
        // Strict Locale.US prevents comma decimal separators in European locales
        return String.format(Locale.US, "POINT(%.5f %.5f)", lon, lat)
    }

    fun buildPositionQueryUrl(baseCollectionUrl: String, lon: Double, lat: Double): String {
        val trimmed = baseCollectionUrl.trim().trimEnd('/')
        val wkt = formatCrs84PointWkt(lon, lat).replace(" ", "%20")
        return "$trimmed/position?coords=$wkt&f=json"
    }

    /**
     * Resolves a deterministic, non-500 Identify plan for any coordinate on Earth.
     */
    fun resolvePlan(
        configuredCollectionUrl: String?,
        lon: Double,
        lat: Double,
    ): ResolvedIdentifyPlan {
        val wkt = formatCrs84PointWkt(lon, lat)
        val trimmedConfigured = configuredCollectionUrl?.trim()?.trimEnd('/')
        val hasCustomUserEndpoint = !trimmedConfigured.isNullOrBlank() &&
            !isLegacyBrokenDefault(trimmedConfigured) &&
            !trimmedConfigured.equals(NOAA_NWS_BASE_URL.trimEnd('/'), ignoreCase = true) &&
            !trimmedConfigured.equals(DEFAULT_GEOSWEEP_EDR_COLLECTION_URL.trimEnd('/'), ignoreCase = true)

        if (hasCustomUserEndpoint) {
            return ResolvedIdentifyPlan(
                strategy = IdentifyStrategy.CUSTOM_OGC_EDR,
                primaryUrl = buildPositionQueryUrl(trimmedConfigured, lon, lat),
                fallbackUrl = null,
                normalizedCoordsWkt = wkt,
            )
        }

        val bridgeUrl = buildPositionQueryUrl(DEFAULT_GEOSWEEP_EDR_COLLECTION_URL, lon, lat)
        return if (isWithinUsNwsBounds(lat, lon)) {
            ResolvedIdentifyPlan(
                strategy = IdentifyStrategy.NWS_PRIMARY_THEN_EDR_BRIDGE,
                primaryUrl = String.format(Locale.US, "%s/points/%.4f,%.4f", NOAA_NWS_BASE_URL, lat, lon),
                fallbackUrl = bridgeUrl,
                normalizedCoordsWkt = wkt,
            )
        } else {
            ResolvedIdentifyPlan(
                strategy = IdentifyStrategy.GLOBAL_EDR_BRIDGE_DIRECT,
                primaryUrl = bridgeUrl,
                fallbackUrl = null,
                normalizedCoordsWkt = wkt,
            )
        }
    }

    /**
     * Maps raw HTTP errors into calm, bounded instrument copy (never raw stack traces or provider dumps).
     */
    fun mapHttpFailure(httpCode: Int, retryAfterSeconds: Long? = null): SafeIdentifyOutcome {
        return when (httpCode) {
            404 -> SafeIdentifyOutcome.OutOfCoverage(
                message = "No point telemetry available at this coordinate.",
                suggestedAction = "Try another point or configure a regional OGC API - EDR server in Map Layers.",
            )
            429, 503 -> SafeIdentifyOutcome.UpstreamError(
                httpCode = httpCode,
                userMessage = if (retryAfterSeconds != null) {
                    "Telemetry server cooling down (${retryAfterSeconds}s). Retry shortly."
                } else {
                    "Telemetry server temporarily busy. Retry shortly."
                },
                retryAfterSeconds = retryAfterSeconds,
            )
            400 -> SafeIdentifyOutcome.UpstreamError(
                httpCode = 400,
                userMessage = "Endpoint rejected EDR position query. Confirm the collection supports OGC API - EDR /position.",
            )
            else -> SafeIdentifyOutcome.UpstreamError(
                httpCode = httpCode,
                userMessage = "Telemetry request failed (HTTP $httpCode). Tap Retry or check Network Diagnostics.",
            )
        }
    }
}
