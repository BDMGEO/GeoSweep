package com.geoauto.app.data

import com.geoauto.app.networking.SharedOkHttpFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

internal data class PointTelemetryResponse(
    val result: EdrResult,
    val attribution: String
)

/**
 * Resolves live atmospheric point telemetry from NOAA / National Weather Service (`api.weather.gov`)
 * into a standard [CoverageJson] + [EdrResult] model for [com.geoauto.app.ui.identify.OgcPointIdentifySheet],
 * falling back to the GeoSweep OGC API - EDR CoverageJSON bridge (`surface-weather`) for marine or
 * international coordinates outside NWS grid coverage.
 */
internal class NwsPointTelemetryClient(
    private val httpClient: OkHttpClient,
    private val pointsBaseUrl: String = EdrEndpointResolverAndFallback.NOAA_NWS_BASE_URL,
    private val fallbackEdrBaseUrl: String = DEFAULT_EDR_BASE_URL,
    private val fallbackCollectionId: String = DEFAULT_EDR_COLLECTION_ID,
    private val nowProvider: () -> java.time.Instant = {
        SharedOkHttpFactory.serverClockInterceptor.estimatedServerNow()
    }
) {

    suspend fun queryPoint(lon: Double, lat: Double): PointTelemetryResponse = withContext(Dispatchers.IO) {
        if (!lon.isFinite() || !lat.isFinite() || lon !in -180.0..180.0 || lat !in -90.0..90.0) {
            return@withContext PointTelemetryResponse(
                result = EdrResult.UpstreamError(0, "Coordinates out of range", retryable = false),
                attribution = NWS_ATTRIBUTION
            )
        }

        val coordPath = String.format(Locale.US, "%.4f,%.4f", lat, lon)
        val pointsUrl = "${pointsBaseUrl.trimEnd('/')}/points/$coordPath"

        try {
            val pointsFetch = executeJsonGet(pointsUrl)
            when (pointsFetch) {
                is JsonFetch.RateLimited -> return@withContext PointTelemetryResponse(
                    EdrResult.RateLimited(pointsFetch.retryAfterSeconds, pointsFetch.message),
                    NWS_ATTRIBUTION
                )
                is JsonFetch.HttpError -> {
                    if (pointsFetch.code == 404) {
                        return@withContext queryEdrBridgeFallback(lon = lon, lat = lat)
                    }
                    if (pointsFetch.code >= 500) {
                        return@withContext queryEdrBridgeFallback(lon = lon, lat = lat)
                    }
                    return@withContext PointTelemetryResponse(
                        EdrResult.UpstreamError(
                            httpCode = pointsFetch.code,
                            message = pointsFetch.message,
                            retryable = pointsFetch.code == 408
                        ),
                        NWS_ATTRIBUTION
                    )
                }
                is JsonFetch.Ok -> {
                    val props = pointsFetch.json.optJSONObject("properties")
                    val stationsUrl = props?.optString("observationStations").orEmpty()
                    val forecastHourlyUrl = props?.optString("forecastHourly").orEmpty()

                    val stationResult = tryStationObservation(stationsUrl)
                    if (stationResult != null) {
                        return@withContext stationResult
                    }

                    val forecastResult = tryHourlyForecast(forecastHourlyUrl)
                    if (forecastResult != null) {
                        return@withContext forecastResult
                    }

                    return@withContext queryEdrBridgeFallback(lon = lon, lat = lat)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (io: IOException) {
            PointTelemetryResponse(
                result = EdrResult.Offline(io.message ?: "Network unavailable"),
                attribution = NWS_ATTRIBUTION
            )
        } catch (err: Exception) {
            PointTelemetryResponse(
                result = EdrResult.UpstreamError(0, err.message ?: "Telemetry parse error", retryable = false),
                attribution = NWS_ATTRIBUTION
            )
        }
    }

    private suspend fun tryStationObservation(stationsUrl: String): PointTelemetryResponse? {
        if (!isTrustedNwsUrl(stationsUrl)) return null
        val stationsFetch = executeJsonGet(stationsUrl) as? JsonFetch.Ok ?: return null
        val features = stationsFetch.json.optJSONArray("features") ?: return null
        if (features.length() == 0) return null

        for (idx in 0 until minOf(2, features.length())) {
            val stationObj = features.optJSONObject(idx) ?: continue
            val stationUrl = stationObj.optString("id")
            if (!isTrustedNwsUrl(stationUrl)) continue
            val stationId = stationObj.optJSONObject("properties")?.optString("stationIdentifier")
                ?.takeIf { it.isNotBlank() }

            val obsFetch = executeJsonGet("${stationUrl.trimEnd('/')}/observations/latest") as? JsonFetch.Ok
                ?: continue
            val obsProps = obsFetch.json.optJSONObject("properties") ?: continue

            val tempC = readQuantitativeCelsius(obsProps.optJSONObject("temperature"))
            val dewC = readQuantitativeCelsius(obsProps.optJSONObject("dewpoint"))
            val windMps = readQuantitativeMps(obsProps.optJSONObject("windSpeed"))
            val windDirDeg = readQuantitativeNumber(obsProps.optJSONObject("windDirection")).inRange(0.0, 360.0)
            val rhPct = readQuantitativeNumber(obsProps.optJSONObject("relativeHumidity")).inRange(0.0, 100.0)
            val precipMm = readQuantitativeMillimeters(obsProps.optJSONObject("precipitationLastHour"))
            val timestamp = obsProps.optString("timestamp").takeIf { it.isNotBlank() }
            if (timestamp != null) {
                val observed = runCatching { java.time.OffsetDateTime.parse(timestamp).toInstant() }.getOrNull()
                    ?: continue
                val ageSeconds = java.time.Duration.between(observed, nowProvider()).seconds
                if (ageSeconds < -MAX_FUTURE_SKEW_SECONDS || ageSeconds > MAX_OBSERVATION_AGE_SECONDS) continue
            }

            if (tempC == null && windMps == null && dewC == null && rhPct == null) continue

            val coverage = buildAtmosphericCoverage(
                timestampIso = timestamp,
                tempCelsius = tempC,
                dewpointCelsius = dewC,
                windSpeedMps = windMps,
                windFromDegrees = windDirDeg,
                precipMm = precipMm,
                humidityPercent = rhPct
            )
            val attribution = if (stationId != null) {
                "NOAA / NWS ($stationId)"
            } else {
                NWS_ATTRIBUTION
            }
            return PointTelemetryResponse(
                result = EdrResult.Success(
                    summary = buildConciseSummary(tempC, windMps, rhPct),
                    timestampIso = timestamp,
                    rawJson = obsFetch.raw,
                    coverage = coverage
                ),
                attribution = attribution
            )
        }
        return null
    }

    private suspend fun tryHourlyForecast(forecastHourlyUrl: String): PointTelemetryResponse? {
        if (!isTrustedNwsUrl(forecastHourlyUrl)) return null
        val forecastFetch = executeJsonGet(forecastHourlyUrl) as? JsonFetch.Ok ?: return null
        val periods = forecastFetch.json.optJSONObject("properties")?.optJSONArray("periods") ?: return null
        if (periods.length() == 0) return null
        val first = periods.optJSONObject(0) ?: return null

        val rawTemp = first.optDouble("temperature")
        val tempUnit = first.optString("temperatureUnit", "F")
        val tempC = if (rawTemp.isFinite()) {
            if (tempUnit.equals("C", ignoreCase = true)) rawTemp else (rawTemp - 32.0) * 5.0 / 9.0
        } else {
            null
        }
        val dewC = readQuantitativeCelsius(first.optJSONObject("dewpoint"))
        val rhPct = readQuantitativeNumber(first.optJSONObject("relativeHumidity")).inRange(0.0, 100.0)
        val windSpeedText = first.optString("windSpeed")
        val windMps = parseForecastWindMps(windSpeedText)
        val windDirDeg = cardinalToDegrees(first.optString("windDirection"))
        val startTime = first.optString("startTime").takeIf { it.isNotBlank() }

        if (tempC == null && windMps == null && rhPct == null) return null

        val coverage = buildAtmosphericCoverage(
            timestampIso = startTime,
            tempCelsius = tempC,
            dewpointCelsius = dewC,
            windSpeedMps = windMps,
            windFromDegrees = windDirDeg,
            precipMm = null,
            humidityPercent = rhPct
        )
        return PointTelemetryResponse(
            result = EdrResult.Success(
                summary = buildConciseSummary(tempC, windMps, rhPct),
                timestampIso = startTime,
                rawJson = forecastFetch.raw,
                coverage = coverage
            ),
            attribution = "NOAA / NWS Grid Forecast"
        )
    }

    private suspend fun queryEdrBridgeFallback(lon: Double, lat: Double): PointTelemetryResponse {
        val safeBaseUrl = if (EdrEndpointResolverAndFallback.isLegacyBrokenDefault(fallbackEdrBaseUrl)) {
            DEFAULT_EDR_BASE_URL
        } else {
            fallbackEdrBaseUrl
        }
        val safeCollectionId = if (EdrEndpointResolverAndFallback.isLegacyBrokenDefault(fallbackCollectionId) ||
            fallbackCollectionId.equals("icoads-sst", ignoreCase = true)
        ) {
            DEFAULT_EDR_COLLECTION_ID
        } else {
            fallbackCollectionId
        }
        val edrClient = OgcEdrClient(
            httpClient = httpClient,
            baseUrl = safeBaseUrl
        )
        val rawResult = edrClient.queryPositionResult(
            collectionId = safeCollectionId,
            lon = lon,
            lat = lat
        )
        val safeResult = when (rawResult) {
            is EdrResult.UpstreamError -> {
                val mapped = EdrEndpointResolverAndFallback.mapHttpFailure(rawResult.httpCode)
                when (mapped) {
                    is EdrEndpointResolverAndFallback.SafeIdentifyOutcome.OutOfCoverage ->
                        EdrResult.UpstreamError(rawResult.httpCode, mapped.message, retryable = false)
                    is EdrEndpointResolverAndFallback.SafeIdentifyOutcome.UpstreamError ->
                        EdrResult.UpstreamError(rawResult.httpCode, mapped.userMessage, retryable = rawResult.retryable)
                    is EdrEndpointResolverAndFallback.SafeIdentifyOutcome.Success -> rawResult
                }
            }
            else -> rawResult
        }
        return PointTelemetryResponse(
            result = safeResult,
            attribution = GEO_EDR_BRIDGE_ATTRIBUTION
        )
    }

    private fun buildAtmosphericCoverage(
        timestampIso: String?,
        tempCelsius: Double?,
        dewpointCelsius: Double?,
        windSpeedMps: Double?,
        windFromDegrees: Double?,
        precipMm: Double?,
        humidityPercent: Double?
    ): CoverageJson {
        val axes = linkedMapOf<String, CoverageAxis>()
        if (!timestampIso.isNullOrBlank()) {
            axes["t"] = CoverageAxis("t", listOf(CoverageValue.TextValue(timestampIso)))
        }
        val parameters = linkedMapOf<String, CoverageParameter>()
        val ranges = linkedMapOf<String, CoverageRange>()

        fun putScalar(id: String, description: String, unitSymbol: String, value: Double) {
            parameters[id] = CoverageParameter(
                id = id,
                description = description,
                unitSymbol = unitSymbol,
                unitLabel = unitSymbol
            )
            ranges[id] = CoverageRange(
                parameterId = id,
                axisNames = if (axes.containsKey("t")) listOf("t") else emptyList(),
                shape = listOf(1),
                values = listOf(CoverageValue.NumberValue(value))
            )
        }

        if (tempCelsius != null && tempCelsius.isFinite()) {
            putScalar("temp", "Air Temperature", "C", tempCelsius)
        }
        if (windSpeedMps != null && windSpeedMps.isFinite()) {
            if (windFromDegrees != null && windFromDegrees.isFinite()) {
                val rad = Math.toRadians(windFromDegrees)
                val u = -windSpeedMps * sin(rad)
                val v = -windSpeedMps * cos(rad)
                putScalar("uwnd", "Eastward Wind", "m/s", u)
                putScalar("vwnd", "Northward Wind", "m/s", v)
            } else {
                putScalar("wspd", "Wind Speed", "m/s", windSpeedMps)
            }
        }
        if (precipMm != null && precipMm.isFinite()) {
            putScalar("precip", "Precipitation", "mm/h", precipMm)
        }
        if (dewpointCelsius != null && dewpointCelsius.isFinite()) {
            putScalar("dew", "Dewpoint", "C", dewpointCelsius)
        }
        if (humidityPercent != null && humidityPercent.isFinite()) {
            putScalar("rh", "Humidity", "%", humidityPercent)
        }

        return CoverageJson(
            domainType = "Point",
            axes = axes,
            parameters = parameters,
            ranges = ranges
        )
    }

    private fun buildConciseSummary(tempC: Double?, windMps: Double?, rhPct: Double?): String {
        val parts = mutableListOf<String>()
        if (tempC != null) parts += String.format(Locale.US, "temp: %.1f C", tempC)
        if (windMps != null) parts += String.format(Locale.US, "wind: %.1f m/s", windMps)
        if (rhPct != null) parts += String.format(Locale.US, "rh: %.0f %%", rhPct)
        return parts.ifEmpty { listOf("Telemetry received") }.joinToString(" | ")
    }

    private fun isTrustedNwsUrl(rawUrl: String): Boolean {
        val parsed = rawUrl.toHttpUrlOrNull() ?: return false
        val baseHost = pointsBaseUrl.toHttpUrlOrNull()?.host
        return parsed.isHttps && (parsed.host.equals(DefaultEndpoints.NOAA_NWS_HOST, ignoreCase = true) ||
            (baseHost != null && parsed.host.equals(baseHost, ignoreCase = true)))
    }

    private sealed interface JsonFetch {
        data class Ok(val json: JSONObject, val raw: String) : JsonFetch
        data class RateLimited(val retryAfterSeconds: Long, val message: String) : JsonFetch
        data class HttpError(val code: Int, val message: String) : JsonFetch
    }

    private suspend fun executeJsonGet(url: String): JsonFetch {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/geo+json, application/json")
            .header("X-GeoAuto-Layer-Id", "edr-identify")
            .build()
        OgcEdrClient.executeCancellable(httpClient.newCall(request)).use { response ->
            if (response.code == 429 || response.code == 503) {
                val retry = response.header("Retry-After")?.trim()?.toLongOrNull()?.coerceIn(1L, 300L) ?: 10L
                return JsonFetch.RateLimited(retry, "HTTP ${response.code}: ${response.message}")
            }
            if (!response.isSuccessful) {
                return JsonFetch.HttpError(response.code, "HTTP ${response.code}: ${response.message}")
            }
            val contentType = response.header("Content-Type")?.lowercase().orEmpty()
            if (contentType.contains("text/html")) {
                return JsonFetch.HttpError(response.code, "Unexpected HTML response (possible captive portal)")
            }
            if (contentType.isNotBlank() && !contentType.contains("json")) {
                return JsonFetch.HttpError(response.code, "Unexpected telemetry content type: $contentType")
            }
            val responseBody = response.body
            if (responseBody.contentLength() > OgcEdrClient.MAX_EDR_BYTES) {
                return JsonFetch.HttpError(response.code, "Invalid telemetry payload size")
            }
            val body = OgcEdrClient.readBoundedUtf8(responseBody, OgcEdrClient.MAX_EDR_BYTES)
                ?: return JsonFetch.HttpError(response.code, "Invalid telemetry payload size")
            if (body.isBlank()) {
                return JsonFetch.HttpError(response.code, "Invalid telemetry payload size")
            }
            return JsonFetch.Ok(JSONObject(body), body)
        }
    }

    private fun readQuantitativeNumber(obj: JSONObject?): Double? {
        if (obj == null || obj.isNull("value")) return null
        val v = obj.optDouble("value").takeIf { it.isFinite() } ?: return null
        // Legacy missing-data sentinels.
        if (v == -999.0 || v == -9999.0 || v == 9999.0) return null
        return v
    }

    private fun Double?.inRange(min: Double, max: Double): Double? =
        this?.takeIf { it in min..max }

    private fun readQuantitativeCelsius(obj: JSONObject?): Double? {
        val raw = readQuantitativeNumber(obj) ?: return null
        val unit = obj?.optString("unitCode").orEmpty().lowercase(Locale.ROOT)
        return when {
            unit.endsWith("degf") || unit.endsWith("fahrenheit") -> (raw - 32.0) * 5.0 / 9.0
            unit.endsWith("k") || unit.endsWith("kelvin") -> raw - 273.15
            else -> raw
        }.inRange(-90.0, 60.0)
    }

    private fun readQuantitativeMps(obj: JSONObject?): Double? {
        val raw = readQuantitativeNumber(obj) ?: return null
        val unit = obj?.optString("unitCode").orEmpty().trim().lowercase(Locale.ROOT)
        val mps = when {
            unit.isEmpty() || unit.endsWith(":m_s-1") || unit == "m_s-1" || unit == "m/s" || unit == "m s-1" -> raw
            "km_h-1" in unit || "km/h" in unit -> raw / 3.6
            "mi_h-1" in unit || "mph" in unit -> raw * 0.44704
            unit.endsWith(":kt") || unit == "kt" || unit.endsWith(":kn") || unit == "kn" -> raw * 0.514444
            else -> return null
        }
        return mps.inRange(0.0, 120.0)
    }

    private fun readQuantitativeMillimeters(obj: JSONObject?): Double? {
        val raw = readQuantitativeNumber(obj) ?: return null
        val unit = obj?.optString("unitCode").orEmpty().lowercase(Locale.ROOT)
        return when {
            unit.endsWith(":m") -> raw * 1_000.0
            unit.endsWith(":cm") -> raw * 10.0
            else -> raw
        }.inRange(0.0, 2_000.0)
    }

    private fun parseForecastWindMps(text: String): Double? {
        val numbers = Regex("""\d+(?:\.\d+)?""").findAll(text)
            .mapNotNull { it.value.toDoubleOrNull() }
            .toList()
        if (numbers.isEmpty()) return null
        val avg = numbers.average()
        val lower = text.lowercase(Locale.ROOT)
        val mps = when {
            "m/s" in lower || "m_s-1" in lower -> avg
            "mph" in lower -> avg * 0.44704
            "km/h" in lower || "kph" in lower || "km" in lower -> avg / 3.6
            "kt" in lower || "kn" in lower -> avg * 0.514444
            else -> return null
        }
        return mps.inRange(0.0, 120.0)
    }

    private fun cardinalToDegrees(cardinal: String): Double? = when (cardinal.trim().uppercase(Locale.ROOT)) {
        "N" -> 0.0
        "NNE" -> 22.5
        "NE" -> 45.0
        "ENE" -> 67.5
        "E" -> 90.0
        "ESE" -> 112.5
        "SE" -> 135.0
        "SSE" -> 157.5
        "S" -> 180.0
        "SSW" -> 202.5
        "SW" -> 225.0
        "WSW" -> 247.5
        "W" -> 270.0
        "WNW" -> 292.5
        "NW" -> 315.0
        "NNW" -> 337.5
        else -> null
    }

    companion object {
        const val MAX_OBSERVATION_AGE_SECONDS = 2L * 60L * 60L
        const val MAX_FUTURE_SKEW_SECONDS = 5L * 60L
        const val NWS_ATTRIBUTION = "NOAA / NWS Live Observation"
        const val GEO_EDR_BRIDGE_ATTRIBUTION = "GeoSweep OGC API - EDR"
        private val DEFAULT_EDR_BASE_URL =
            EdrEndpointResolverAndFallback.DEFAULT_GEOSWEEP_EDR_COLLECTION_URL.substringBefore("/collections/")
        private val DEFAULT_EDR_COLLECTION_ID =
            EdrEndpointResolverAndFallback.DEFAULT_GEOSWEEP_EDR_COLLECTION_URL
                .substringAfter("/collections/")
                .trimEnd('/')
    }
}
