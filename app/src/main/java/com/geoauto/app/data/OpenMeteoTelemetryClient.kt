package com.geoauto.app.data

import com.geoauto.app.geo.GeoPoint
import com.geoauto.app.networking.ServerClockInterceptor
import com.geoauto.app.networking.SharedOkHttpFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Locale

/**
 * Direct, privacy-aligned global surface weather client backed by Open-Meteo
 * (`https://api.open-meteo.com/v1/forecast`) for non-US coordinates and NOAA/NWS fallbacks.
 *
 * Uses the caller's shared [OkHttpClient] (timeouts, fair-use backoff, redirects, and size caps)
 * and marks requests with `X-GeoAuto-Layer-Id: edr-identify` so `SafeRedirectAndSizeInterceptor`
 * applies the 512 KiB cap and cache interceptors enforce `Cache-Control: no-store`.
 */
internal class OpenMeteoTelemetryClient(
    private val httpClient: OkHttpClient,
    private val baseUrl: String = DefaultEndpoints.OPEN_METEO_BASE_URL,
    private val nowEpochMs: () -> Long = { SharedOkHttpFactory.serverClockInterceptor.estimatedServerNowMs() },
) {

    suspend fun queryPoint(lon: Double, lat: Double): PointTelemetryResponse = withContext(Dispatchers.IO) {
        if (!GeoPoint.inBounds(lat, lon)) {
            return@withContext PointTelemetryResponse(
                result = EdrResult.UpstreamError(0, "Coordinates out of range", retryable = false),
                attribution = ATTRIBUTION,
            )
        }

        val url = buildForecastUrl(baseUrl = baseUrl, lon = lon, lat = lat)
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("X-GeoAuto-Layer-Id", "edr-identify")
            .build()

        try {
            OgcEdrClient.executeCancellable(httpClient.newCall(request)).use { response ->
                when {
                    response.code == 429 || response.code == 503 -> {
                        val retryAfter = parseRetryAfterSeconds(response.header("Retry-After"), nowEpochMs())
                        PointTelemetryResponse(
                            result = EdrResult.RateLimited(
                                retryAfterSeconds = retryAfter,
                                message = "HTTP ${response.code}: ${response.message}",
                            ),
                            attribution = ATTRIBUTION,
                        )
                    }
                    !response.isSuccessful -> {
                        PointTelemetryResponse(
                            result = EdrResult.UpstreamError(
                                httpCode = response.code,
                                message = "HTTP ${response.code}: ${response.message}",
                                retryable = response.code >= 500 || response.code == 408,
                            ),
                            attribution = ATTRIBUTION,
                        )
                    }
                    else -> {
                        val contentType = response.header("Content-Type")?.lowercase(Locale.ROOT).orEmpty()
                        if (contentType.contains("text/html")) {
                            return@use PointTelemetryResponse(
                                result = EdrResult.UpstreamError(
                                    httpCode = response.code,
                                    message = "Unexpected HTML response (possible captive portal)",
                                    retryable = true,
                                ),
                                attribution = ATTRIBUTION,
                            )
                        }
                        if (contentType.isNotBlank() && !contentType.contains("json")) {
                            return@use PointTelemetryResponse(
                                result = EdrResult.UpstreamError(
                                    httpCode = response.code,
                                    message = "Unexpected telemetry content type: $contentType",
                                    retryable = false,
                                ),
                                attribution = ATTRIBUTION,
                            )
                        }
                        val responseBody = response.body
                        if (responseBody.contentLength() > OgcEdrClient.MAX_EDR_BYTES) {
                            return@use PointTelemetryResponse(
                                result = EdrResult.UpstreamError(
                                    httpCode = response.code,
                                    message = "Invalid telemetry payload size",
                                    retryable = false,
                                ),
                                attribution = ATTRIBUTION,
                            )
                        }
                        val body = OgcEdrClient.readBoundedUtf8(responseBody, OgcEdrClient.MAX_EDR_BYTES)
                            ?: return@use PointTelemetryResponse(
                                result = EdrResult.UpstreamError(
                                    httpCode = response.code,
                                    message = "Invalid telemetry payload size",
                                    retryable = false,
                                ),
                                attribution = ATTRIBUTION,
                            )
                        if (body.isBlank()) {
                            return@use PointTelemetryResponse(
                                result = EdrResult.UpstreamError(
                                    httpCode = response.code,
                                    message = "Empty telemetry response",
                                    retryable = false,
                                ),
                                attribution = ATTRIBUTION,
                            )
                        }
                        parseForecastResponse(body)
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (io: IOException) {
            PointTelemetryResponse(
                result = EdrResult.Offline(io.message ?: "Network unavailable"),
                attribution = ATTRIBUTION,
            )
        } catch (err: Exception) {
            PointTelemetryResponse(
                result = EdrResult.UpstreamError(
                    httpCode = 0,
                    message = err.message ?: "Telemetry parse error",
                    retryable = false,
                ),
                attribution = ATTRIBUTION,
            )
        }
    }

    internal fun parseForecastResponse(rawJson: String): PointTelemetryResponse {
        val root = JSONObject(rawJson)
        val cur = root.optJSONObject("current")
            ?: return PointTelemetryResponse(
                result = EdrResult.UpstreamError(
                    httpCode = 0,
                    message = "Missing current telemetry payload",
                    retryable = false,
                ),
                attribution = ATTRIBUTION,
            )
        val units = root.optJSONObject("current_units")

        val tempC = toCelsius(
            value = readFiniteNumber(cur, "temperature_2m"),
            unit = units?.optString("temperature_2m"),
        )?.let { roundTo(it, 1) }
        val windMps = toMetersPerSecond(
            value = readFiniteNumber(cur, "wind_speed_10m"),
            unit = units?.optString("wind_speed_10m"),
        )?.let { roundTo(it, 1) }
        val rhPct = cleanNumber(
            value = readFiniteNumber(cur, "relative_humidity_2m"),
            min = 0.0,
            max = 100.0,
        )?.let { roundTo(it, 0) }
        val pressureHpa = toHectopascals(
            value = readFiniteNumber(cur, "surface_pressure"),
            unit = units?.optString("surface_pressure"),
        )?.let { roundTo(it, 1) }

        if (tempC == null && windMps == null && rhPct == null && pressureHpa == null) {
            return PointTelemetryResponse(
                result = EdrResult.UpstreamError(
                    httpCode = 0,
                    message = "No valid point telemetry available at this coordinate.",
                    retryable = false,
                ),
                attribution = ATTRIBUTION,
            )
        }

        val observedAt = normalizeUtcIso(
            if (cur.has("time") && !cur.isNull("time")) cur.opt("time") as? String else null
        )

        val coverage = buildCoverage(
            timestampIso = observedAt,
            tempC = tempC,
            windMps = windMps,
            rhPct = rhPct,
            pressureHpa = pressureHpa,
        )
        return PointTelemetryResponse(
            result = EdrResult.Success(
                summary = buildConciseSummary(tempC, windMps, rhPct, pressureHpa),
                timestampIso = observedAt,
                rawJson = rawJson,
                coverage = coverage,
            ),
            attribution = ATTRIBUTION,
        )
    }

    private fun buildCoverage(
        timestampIso: String?,
        tempC: Double?,
        windMps: Double?,
        rhPct: Double?,
        pressureHpa: Double?,
    ): CoverageJson {
        val axes = linkedMapOf<String, CoverageAxis>()
        if (!timestampIso.isNullOrBlank()) {
            axes["t"] = CoverageAxis("t", listOf(CoverageValue.TextValue(timestampIso)))
        }
        val axisNames = if (axes.containsKey("t")) listOf("t") else emptyList()
        val parameters = linkedMapOf<String, CoverageParameter>()
        val ranges = linkedMapOf<String, CoverageRange>()

        fun putScalar(id: String, description: String, unitSymbol: String, value: Double) {
            parameters[id] = CoverageParameter(
                id = id,
                description = description,
                unitSymbol = unitSymbol,
                unitLabel = unitSymbol,
            )
            ranges[id] = CoverageRange(
                parameterId = id,
                axisNames = axisNames,
                shape = listOf(1),
                values = listOf(CoverageValue.NumberValue(value)),
            )
        }

        if (tempC != null) putScalar("air_temperature", "Temperature", "C", tempC)
        if (windMps != null) putScalar("wind_speed", "Wind Speed", "m/s", windMps)
        if (rhPct != null) putScalar("relative_humidity", "Humidity", "%", rhPct)
        if (pressureHpa != null) putScalar("surface_pressure", "Pressure", "hPa", pressureHpa)

        return CoverageJson(
            domainType = "Point",
            axes = axes,
            parameters = parameters,
            ranges = ranges,
        )
    }

    private fun buildConciseSummary(
        tempC: Double?,
        windMps: Double?,
        rhPct: Double?,
        pressureHpa: Double?,
    ): String {
        val parts = mutableListOf<String>()
        if (tempC != null) parts += String.format(Locale.US, "temp: %.1f C", tempC)
        if (windMps != null) parts += String.format(Locale.US, "wind: %.1f m/s", windMps)
        if (rhPct != null) parts += String.format(Locale.US, "rh: %.0f %%", rhPct)
        if (pressureHpa != null) parts += String.format(Locale.US, "pressure: %.1f hPa", pressureHpa)
        return parts.joinToString(" | ")
    }

    companion object {
        const val ATTRIBUTION = "Open-Meteo Global Surface Model"
        const val CURRENT_FIELDS = "temperature_2m,relative_humidity_2m,surface_pressure,wind_speed_10m"

        private val ISO_MINUTE_RE = Regex("""^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$""")
        private val ISO_SECOND_RE = Regex("""^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$""")

        fun buildForecastUrl(
            baseUrl: String = DefaultEndpoints.OPEN_METEO_BASE_URL,
            lon: Double,
            lat: Double,
        ): HttpUrl {
            val gridLat = EdrEndpointResolverAndFallback.formatGridCoord(lat)
            val gridLon = EdrEndpointResolverAndFallback.formatGridCoord(lon)
            return baseUrl.trimEnd('/').toHttpUrl().newBuilder()
                .addPathSegment("v1")
                .addPathSegment("forecast")
                .addQueryParameter("latitude", gridLat)
                .addQueryParameter("longitude", gridLon)
                .addQueryParameter("current", CURRENT_FIELDS)
                .addQueryParameter("wind_speed_unit", "ms")
                .addQueryParameter("timezone", "UTC")
                .build()
        }

        internal fun normalizeUtcIso(rawTime: String?): String? {
            if (rawTime.isNullOrBlank()) return null
            var normalized = rawTime.trim()
            if (ISO_MINUTE_RE.matches(normalized)) {
                normalized += ":00Z"
            } else if (ISO_SECOND_RE.matches(normalized)) {
                normalized += "Z"
            }
            return runCatching { OffsetDateTime.parse(normalized).toInstant().toString() }
                .recoverCatching { Instant.parse(normalized).toString() }
                .getOrNull()
        }

        internal fun cleanNumber(
            value: Double?,
            min: Double = Double.NEGATIVE_INFINITY,
            max: Double = Double.POSITIVE_INFINITY,
        ): Double? {
            if (value == null || !value.isFinite()) return null
            if (value == -999.0 || value == -9999.0 || value == 9999.0) return null
            if (value < min || value > max) return null
            return value
        }

        internal fun toCelsius(value: Double?, unit: String?): Double? {
            val n = cleanNumber(value) ?: return null
            val u = unit?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val c = when {
                u.endsWith(":degf") || u == "degf" || u == "f" || u == "°f" || u.contains("fahrenheit") ->
                    (n - 32.0) * (5.0 / 9.0)
                u.endsWith(":k") || u == "k" || u.contains("kelvin") ->
                    n - 273.15
                u.isEmpty() || u == "c" || u == "°c" || u == "degc" ||
                    u.endsWith(":degc") || u == "celsius" -> n
                else -> return null
            }
            return c.takeIf { it in -90.0..65.0 }
        }

        internal fun toMetersPerSecond(value: Double?, unit: String?): Double? {
            val n = cleanNumber(value) ?: return null
            val u = unit?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val mps = when {
                u.isEmpty() || u.endsWith(":m_s-1") || u == "m/s" || u == "m s-1" || u == "m_s-1" || u == "mps" -> n
                u.endsWith(":km_h-1") || u == "km/h" || u == "km_h-1" || u == "kph" || u == "kmh" -> n / 3.6
                u.endsWith(":kt") || u == "kt" || u == "kts" || u == "kn" || u == "knots" -> n * 0.514444
                u.endsWith(":mi_h-1") || u == "mph" || u == "mi_h-1" || u == "mi/h" -> n * 0.44704
                else -> return null
            }
            return mps.takeIf { it in 0.0..150.0 }
        }

        internal fun toHectopascals(value: Double?, unit: String?): Double? {
            val n = cleanNumber(value) ?: return null
            val u = unit?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val hpa = when {
                u.contains("kpa") -> n * 10.0
                u.isEmpty() || u.contains("hpa") || u.contains("mbar") || u.contains("mb") -> n
                u.contains("inhg") -> n * 33.8639
                u.contains("pa") -> n / 100.0
                else -> return null
            }
            return hpa.takeIf { it in 800.0..1100.0 }
        }

        private fun readFiniteNumber(obj: JSONObject, key: String): Double? {
            if (!obj.has(key) || obj.isNull(key)) return null
            val raw = obj.opt(key) as? Number ?: return null
            return raw.toDouble().takeIf { it.isFinite() }
        }

        internal fun parseRetryAfterSeconds(header: String?, nowEpochMs: Long): Long {
            val trimmed = header?.trim().orEmpty()
            if (trimmed.isEmpty()) return 10L
            trimmed.toLongOrNull()?.let { return it.coerceIn(1L, 300L) }
            if (trimmed.matches(Regex("[+]?[0-9]+"))) return 300L
            if (trimmed.matches(Regex("-[0-9]+"))) return 1L
            val epochMs = ServerClockInterceptor.parseRfc1123EpochMs(trimmed) ?: return 10L
            val deltaSeconds = (epochMs - nowEpochMs + 999L) / 1000L
            return deltaSeconds.coerceIn(1L, 300L)
        }

        private fun roundTo(value: Double, decimals: Int): Double =
            String.format(Locale.US, "%.${decimals}f", value).toDouble()
    }
}
