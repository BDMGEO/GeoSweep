package com.geoauto.app.data

import java.util.Locale
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Fix for TR-001 & TR-002:
 * Eliminates the inland HTTP 500 trap caused by falling back to demo.pygeoapi.io icoads-sst
 * when api.weather.gov returns HTTP 404 outside US coverage, removes the undeployed
 * edr.geosweep.app bridge dependency in favor of direct Open-Meteo global fallback, and blocks
 * known non-EDR endpoints (such as api.weather.gc.ca OGC Coverages GRIB2 collections) from
 * silently breaking first-run Identify.
 *
 * Integration point:
 *   Wire inside LiveGeoRepository.identifyAt(lon, lat), PointIdentifyService, and NwsPointTelemetryClient.
 */
object EdrEndpointResolverAndFallback {

    const val NOAA_NWS_BASE_URL = DefaultEndpoints.NOAA_NWS_BASE_URL
    const val OPEN_METEO_BASE_URL = DefaultEndpoints.OPEN_METEO_BASE_URL
    const val OPEN_METEO_FORECAST_URL = DefaultEndpoints.OPEN_METEO_FORECAST_URL

    enum class IdentifyStrategy {
        /** User explicitly configured a custom OGC API - EDR collection URL. */
        CUSTOM_OGC_EDR,
        /** US / Territories coordinate: query NOAA/NWS first, fallback to Open-Meteo directly. */
        NWS_PRIMARY_THEN_OPEN_METEO,
        /** Non-US coordinate: query Open-Meteo directly (never icoads-sst). */
        OPEN_METEO_DIRECT,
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
        val parsed = url.trim().toHttpUrlOrNull() ?: return false
        if (!parsed.isHttps || parsed.username.isNotEmpty() || parsed.password.isNotEmpty() ||
            parsed.port != 443 || parsed.query != null || parsed.fragment != null) return false
        val path = parsed.encodedPath.trimEnd('/')
        return when (parsed.host) {
            "edr.geosweep.app" -> path.isEmpty() || path == "/collections/surface-weather"
            "demo.pygeoapi.io" -> path == "/master/collections/icoads-sst"
            "api.weather.gc.ca" -> path.equals("/collections/weather:rdpa:10km:24f", ignoreCase = true) ||
                path.equals("/collections/weather%3Ardpa%3A10km%3A24f", ignoreCase = true)
            else -> false
        }
    }

    fun isWithinUsNwsBounds(lat: Double, lon: Double): Boolean = UsIdentifyBoundary.contains(lat, lon)

    fun formatGridCoord(value: Double): String {
        val formatted = String.format(Locale.US, "%.2f", value)
        return if (formatted == "-0.00") "0.00" else formatted
    }

    fun buildOpenMeteoForecastUrl(lon: Double, lat: Double): String {
        require(lon in -180.0..180.0) { "Longitude out of CRS84 range: $lon" }
        require(lat in -90.0..90.0) { "Latitude out of CRS84 range: $lat" }
        val gridLat = formatGridCoord(lat)
        val gridLon = formatGridCoord(lon)
        return "$OPEN_METEO_FORECAST_URL?latitude=$gridLat&longitude=$gridLon&current=temperature_2m,relative_humidity_2m,surface_pressure,wind_speed_10m&wind_speed_unit=ms&timezone=UTC"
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
            !trimmedConfigured.equals(OPEN_METEO_BASE_URL.trimEnd('/'), ignoreCase = true) &&
            !trimmedConfigured.equals(OPEN_METEO_FORECAST_URL.trimEnd('/'), ignoreCase = true)

        if (hasCustomUserEndpoint) {
            return ResolvedIdentifyPlan(
                strategy = IdentifyStrategy.CUSTOM_OGC_EDR,
                primaryUrl = buildPositionQueryUrl(trimmedConfigured, lon, lat),
                fallbackUrl = null,
                normalizedCoordsWkt = wkt,
            )
        }

        val openMeteoUrl = buildOpenMeteoForecastUrl(lon, lat)
        if (trimmedConfigured.equals(OPEN_METEO_BASE_URL, ignoreCase = true) ||
            trimmedConfigured.equals(OPEN_METEO_FORECAST_URL, ignoreCase = true)) {
            return ResolvedIdentifyPlan(IdentifyStrategy.OPEN_METEO_DIRECT, openMeteoUrl, null, wkt)
        }
        return if (isWithinUsNwsBounds(lat, lon)) {
            ResolvedIdentifyPlan(
                strategy = IdentifyStrategy.NWS_PRIMARY_THEN_OPEN_METEO,
                primaryUrl = String.format(Locale.US, "%s/points/%.4f,%.4f", NOAA_NWS_BASE_URL, lat, lon),
                fallbackUrl = openMeteoUrl,
                normalizedCoordsWkt = wkt,
            )
        } else {
            ResolvedIdentifyPlan(
                strategy = IdentifyStrategy.OPEN_METEO_DIRECT,
                primaryUrl = openMeteoUrl,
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
