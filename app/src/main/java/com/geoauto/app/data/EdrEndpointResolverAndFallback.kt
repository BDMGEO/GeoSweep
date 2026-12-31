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
        data class Success(val sourceLabel: String, val summaryLines: List<String>, val observedUtc: String?) : SafeIdentifyOutcome()
        data class OutOfCoverage(val message: String, val suggestedAction: String) : SafeIdentifyOutcome()
        data class UpstreamError(val httpCode: Int?, val userMessage: String, val retryAfterSeconds: Long? = null) : SafeIdentifyOutcome()
    }

    fun isLegacyBrokenDefault(url: String?): Boolean {
        if (url.isNullOrBlank()) return true
        val parsed = url.trim().toHttpUrlOrNull() ?: return false
        if (!parsed.isHttps || parsed.username.isNotEmpty() || parsed.password.isNotEmpty() || parsed.port != 443 || parsed.query != null || parsed.fragment != null) return false
        val path = parsed.encodedPath.trimEnd('/')
        return (parsed.host == "edr.geosweep.app" && (path.isEmpty() || path == "/collections/surface-weather")) ||
            (parsed.host == "demo.pygeoapi.io" && path == "/master/collections/icoads-sst") ||
            (parsed.host == "api.weather.gc.ca" && (path.equals("/collections/weather:rdpa:10km:24f", true) ||
                path.equals("/collections/weather%3Ardpa%3A10km%3A24f", true))) ||
            (parsed.host == "api.open-meteo.com" && (path.isEmpty() || path == "/v1/forecast"))
    }

    fun isWithinUsNwsBounds(lat: Double, lon: Double): Boolean = UsIdentifyBoundary.contains(lat, lon)
    fun isBoundaryAvailable(): Boolean = UsIdentifyBoundary.isAvailable()

    fun formatCrs84PointWkt(lon: Double, lat: Double): String {
        require(lon in -180.0..180.0 && lat in -90.0..90.0)
        return String.format(Locale.US, "POINT(%.5f %.5f)", lon, lat)
    }

    fun buildPositionQueryUrl(baseCollectionUrl: String, lon: Double, lat: Double): String =
        "${baseCollectionUrl.trim().trimEnd('/')}/position?coords=${formatCrs84PointWkt(lon, lat).replace(" ", "%20")}&f=json"

    fun resolvePlan(
        configuredCollectionUrl: String?, lon: Double, lat: Double,
        spatialExtent: List<Double>? = null,
    ): ResolvedIdentifyPlan {
        val wkt = formatCrs84PointWkt(lon, lat)
        val configured = configuredCollectionUrl?.trim()?.trimEnd('/')
        val custom = !configured.isNullOrBlank() && !isLegacyBrokenDefault(configured) &&
            !configured.equals(NOAA_NWS_BASE_URL.trimEnd('/'), true)
        if (custom && spatialExtentContains(spatialExtent, lon, lat)) {
            return ResolvedIdentifyPlan(IdentifyStrategy.CUSTOM_OGC_EDR, buildPositionQueryUrl(configured, lon, lat), normalizedCoordsWkt = wkt)
        }
        if (!isBoundaryAvailable() || !isWithinUsNwsBounds(lat, lon)) return unsupported(wkt)
        return ResolvedIdentifyPlan(IdentifyStrategy.NWS_ONLY, String.format(Locale.US, "%s/points/%.4f,%.4f", NOAA_NWS_BASE_URL, lat, lon), normalizedCoordsWkt = wkt)
    }

    fun spatialExtentContains(extent: List<Double>?, lon: Double, lat: Double): Boolean {
        if (extent == null) return true
        if (extent.size != 4 || extent.any { !it.isFinite() }) return false
        val (west, south, east, north) = extent
        if (west !in -180.0..180.0 || east !in -180.0..180.0 || south !in -90.0..90.0 || north !in -90.0..90.0 || south > north) return false
        return lat in south..north && if (west <= east) lon in west..east else lon >= west || lon <= east
    }

    private fun unsupported(wkt: String) = ResolvedIdentifyPlan(IdentifyStrategy.UNSUPPORTED_REGION, "", normalizedCoordsWkt = wkt)

    fun mapHttpFailure(httpCode: Int, retryAfterSeconds: Long? = null): SafeIdentifyOutcome = when (httpCode) {
        404 -> SafeIdentifyOutcome.OutOfCoverage("No point telemetry available at this coordinate.", "Add a regional OGC API - EDR server in Map Layers.")
        429, 503 -> SafeIdentifyOutcome.UpstreamError(httpCode, if (retryAfterSeconds != null) "Telemetry server cooling down (${retryAfterSeconds}s). Retry shortly." else "Telemetry server temporarily busy. Retry shortly.", retryAfterSeconds)
        400 -> SafeIdentifyOutcome.UpstreamError(400, "Endpoint rejected EDR position query. Confirm the collection supports OGC API - EDR /position.")
        else -> SafeIdentifyOutcome.UpstreamError(httpCode, "Telemetry request failed (HTTP $httpCode). Tap Retry or check Network Diagnostics.")
    }
}
