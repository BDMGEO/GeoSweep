package com.geoauto.app.data

import com.geoauto.app.data.network.NoOgcCredentialProvider
import com.geoauto.app.data.network.OgcCredentialProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.coroutines.resumeWithException

sealed interface EdrResult {
    data class Success(
        val summary: String,
        val timestampIso: String?,
        val rawJson: String,
        val coverage: CoverageJson? = null
    ) : EdrResult

    data class RateLimited(
        val retryAfterSeconds: Long,
        val message: String
    ) : EdrResult

    data class UpstreamError(
        val httpCode: Int,
        val message: String,
        val retryable: Boolean
    ) : EdrResult

    data class Offline(
        val message: String
    ) : EdrResult
}

data class EdrIdentifyResult(
    val lon: Double,
    val lat: Double,
    val valuesSummary: String,
    val rawJson: String,
    val coverage: CoverageJson? = null
)

data class CoverageJson(
    val domainType: String?,
    val axes: Map<String, CoverageAxis>,
    val parameters: Map<String, CoverageParameter>,
    val ranges: Map<String, CoverageRange>
)

data class CoverageAxis(
    val name: String,
    val values: List<CoverageValue>
)

data class CoverageParameter(
    val id: String,
    val description: String?,
    val unitSymbol: String?,
    val unitLabel: String?
)

data class CoverageRange(
    val parameterId: String,
    val axisNames: List<String>,
    val shape: List<Int>,
    val values: List<CoverageValue>
)

sealed class CoverageValue {
    data class NumberValue(val value: Double) : CoverageValue()
    data class TextValue(val value: String) : CoverageValue()
    data class BooleanValue(val value: Boolean) : CoverageValue()
    object Missing : CoverageValue()
}

object CoverageJsonParser {
    const val MAX_AXES = 16
    const val MAX_PARAMETERS = 64
    const val MAX_RANGES = 64
    const val MAX_VALUES_PER_RANGE = 256
    const val MAX_SUMMARY_CHARS = 2000

    fun parse(raw: String): CoverageJson {
        val root = JSONObject(raw)
        val domain = root.optJSONObject("domain")
        val axesObject = domain?.optJSONObject("axes")
        val axes = linkedMapOf<String, CoverageAxis>()
        axesObject?.let { objectValue ->
            val names = objectValue.keys()
            while (names.hasNext() && axes.size < MAX_AXES) {
                val name = names.next()
                val axis = objectValue.optJSONObject(name) ?: continue
                axes[name] = CoverageAxis(name, axis.optJSONArray("values").asCoverageValues())
            }
        }

        val parametersObject = root.optJSONObject("parameters")
        val parameters = linkedMapOf<String, CoverageParameter>()
        parametersObject?.let { objectValue ->
            val ids = objectValue.keys()
            while (ids.hasNext() && parameters.size < MAX_PARAMETERS) {
                val id = ids.next()
                val parameter = objectValue.optJSONObject(id) ?: continue
                val unit = parameter.optJSONObject("unit")
                parameters[id] = CoverageParameter(
                    id = id,
                    description = parameter.optStringOrNull("description"),
                    unitSymbol = unit?.unitText("symbol", "value"),
                    unitLabel = unit?.unitText("label", "en")
                )
            }
        }

        val rangesObject = root.optJSONObject("ranges")
        val ranges = linkedMapOf<String, CoverageRange>()
        rangesObject?.let { objectValue ->
            val ids = objectValue.keys()
            while (ids.hasNext() && ranges.size < MAX_RANGES) {
                val id = ids.next()
                val range = objectValue.optJSONObject(id) ?: continue
                ranges[id] = CoverageRange(
                    parameterId = id,
                    axisNames = range.optJSONArray("axisNames").asStrings(),
                    shape = range.optJSONArray("shape").asInts(),
                    values = range.optJSONArray("values").asCoverageValues()
                )
            }
        }

        return CoverageJson(
            domainType = domain?.optStringOrNull("type"),
            axes = axes,
            parameters = parameters,
            ranges = ranges
        )
    }

    private fun Double.isMissingSentinel(): Boolean =
        !isFinite() || this == -999.0 || this == -9999.0

    private fun JSONArray?.asCoverageValues(maxCount: Int = MAX_VALUES_PER_RANGE): List<CoverageValue> {
        if (this == null) return emptyList()
        val count = minOf(length(), maxCount)
        return (0 until count).map { index ->
            when (val value = opt(index)) {
                null, JSONObject.NULL -> CoverageValue.Missing
                is Number -> {
                    val number = value.toDouble()
                    if (number.isMissingSentinel()) CoverageValue.Missing else CoverageValue.NumberValue(number)
                }
                is Boolean -> CoverageValue.BooleanValue(value)
                is String -> if (value.equals("NaN", ignoreCase = true) ||
                    value.equals("null", ignoreCase = true)
                ) {
                    CoverageValue.Missing
                } else {
                    value.toDoubleOrNull()?.let {
                        if (it.isMissingSentinel()) CoverageValue.Missing else CoverageValue.NumberValue(it)
                    } ?: CoverageValue.TextValue(value)
                }
                else -> CoverageValue.TextValue(value.toString())
            }
        }
    }

    private fun JSONArray?.asStrings(maxCount: Int = MAX_AXES): List<String> {
        if (this == null) return emptyList()
        val count = minOf(length(), maxCount)
        return (0 until count).mapNotNull { index ->
            optString(index).takeIf { it.isNotBlank() }
        }
    }

    private fun JSONArray?.asInts(maxCount: Int = MAX_AXES): List<Int> {
        if (this == null) return emptyList()
        val count = minOf(length(), maxCount)
        return (0 until count).mapNotNull { index ->
            opt(index)?.toString()?.toIntOrNull()
        }
    }

    private fun JSONObject.optStringOrNull(key: String): String? =
        opt(key)?.takeUnless { it == JSONObject.NULL }?.toString()?.takeIf { it.isNotBlank() }

    private fun JSONObject.unitText(key: String, objectValueKey: String): String? {
        val value = opt(key)?.takeUnless { it == JSONObject.NULL } ?: return null
        return if (value is JSONObject) {
            value.optStringOrNull(objectValueKey)
        } else {
            value.toString().takeIf { it.isNotBlank() }
        }
    }
}

class OgcEdrClient(
    private val httpClient: OkHttpClient,
    private val baseUrl: String,
    private val credentialProvider: OgcCredentialProvider = NoOgcCredentialProvider
) {
    /**
     * Queries an OGC API - EDR collection at POINT(lon lat) in CRS84 and returns a structured
     * [EdrResult] distinguishing offline, rate-limited, and upstream errors.
     */
    suspend fun queryPositionResult(
        collectionId: String,
        lon: Double,
        lat: Double,
        parameters: List<String> = emptyList(),
        datetime: String? = null,
        z: String? = null
    ): EdrResult = withContext(Dispatchers.IO) {
        try {
            require(lon.isFinite() && lat.isFinite()) { "Coordinates must be finite" }
            require(lon in -180.0..180.0) { "Longitude must be between -180 and 180" }
            require(lat in -90.0..90.0) { "Latitude must be between -90 and 90" }
            require(parameters.all { it.isNotBlank() && ',' !in it }) {
                "Parameter names must be non-blank and cannot contain commas"
            }

            val url = buildPositionUrl(
                collectionId = collectionId,
                lon = lon,
                lat = lat,
                parameters = parameters,
                datetime = datetime,
                z = z
            )

            val requestBuilder = Request.Builder()
                .url(url)
                .header("Accept", "application/prs.coverage+json, application/json")
                .header("X-GeoAuto-Layer-Id", "edr-identify")
            applyCredentials(requestBuilder, url)

            executeCancellable(httpClient.newCall(requestBuilder.build())).use { response ->
                when {
                    response.code == 429 || response.code == 503 -> {
                        val retryAfter = parseRetryAfterSeconds(response.header("Retry-After")) ?: 10L
                        EdrResult.RateLimited(
                            retryAfterSeconds = retryAfter,
                            message = "EDR HTTP ${response.code}: ${response.message}"
                        )
                    }
                    !response.isSuccessful -> {
                        EdrResult.UpstreamError(
                            httpCode = response.code,
                            message = "EDR HTTP ${response.code}: ${response.message}",
                            retryable = response.code >= 500 || response.code == 408
                        )
                    }
                    else -> {
                        val contentType = response.header("Content-Type")?.lowercase().orEmpty()
                        if (contentType.contains("text/html")) {
                            return@use EdrResult.UpstreamError(
                                httpCode = response.code,
                                message = "Unexpected HTML response (possible captive portal)",
                                retryable = true
                            )
                        }
                        if (contentType.isNotBlank() && !contentType.contains("json")) {
                            return@use EdrResult.UpstreamError(
                                httpCode = response.code,
                                message = "Unexpected EDR content type: $contentType",
                                retryable = false
                            )
                        }
                        val responseBody = response.body
                            ?: return@use EdrResult.UpstreamError(response.code, "Empty EDR response", retryable = false)
                        val declaredLength = responseBody.contentLength()
                        if (declaredLength > MAX_EDR_BYTES) {
                            return@use EdrResult.UpstreamError(
                                httpCode = response.code,
                                message = "EDR response exceeded ${MAX_EDR_BYTES / 1024L} KiB limit",
                                retryable = false
                            )
                        }
                        val body = readBoundedUtf8(responseBody, MAX_EDR_BYTES)
                            ?: return@use EdrResult.UpstreamError(
                                httpCode = response.code,
                                message = "EDR response exceeded ${MAX_EDR_BYTES / 1024L} KiB limit",
                                retryable = false
                            )
                        if (body.isEmpty()) {
                            return@use EdrResult.UpstreamError(response.code, "Empty EDR response", retryable = false)
                        }
                        val coverage = CoverageJsonParser.parse(body)
                        val timestampIso = coverage.axes["t"]?.values?.lastOrNull()?.let { value ->
                            (value as? CoverageValue.TextValue)?.value
                        }
                        EdrResult.Success(
                            summary = coverage.toSummary(),
                            timestampIso = timestampIso,
                            rawJson = body,
                            coverage = coverage
                        )
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: IOException) {
            EdrResult.Offline(error.message ?: "Network unavailable")
        } catch (error: IllegalArgumentException) {
            EdrResult.UpstreamError(0, error.message ?: "Invalid EDR request", retryable = false)
        } catch (error: Exception) {
            EdrResult.UpstreamError(0, error.message ?: "Malformed EDR response", retryable = false)
        }
    }

    /**
     * Queries an OGC API - EDR collection at POINT(lon lat) in CRS84.
     * WKT coordinate order is longitude first, latitude second.
     */
    suspend fun queryPosition(
        collectionId: String,
        lon: Double,
        lat: Double,
        parameters: List<String> = emptyList(),
        datetime: String? = null,
        z: String? = null
    ): Result<EdrIdentifyResult> {
        return try {
            require(lon.isFinite() && lat.isFinite()) { "Coordinates must be finite" }
            require(lon in -180.0..180.0) { "Longitude must be between -180 and 180" }
            require(lat in -90.0..90.0) { "Latitude must be between -90 and 90" }
            require(parameters.all { it.isNotBlank() && ',' !in it }) {
                "Parameter names must be non-blank and cannot contain commas"
            }
            require(collectionId.isNotBlank()) { "Collection ID must not be blank" }

            val identify = when (val result = queryPositionResult(collectionId, lon, lat, parameters, datetime, z)) {
                is EdrResult.Success -> EdrIdentifyResult(
                    lon = lon,
                    lat = lat,
                    valuesSummary = result.summary,
                    rawJson = result.rawJson,
                    coverage = result.coverage
                )
                is EdrResult.RateLimited -> error(result.message)
                is EdrResult.UpstreamError -> error(result.message)
                is EdrResult.Offline -> error(result.message)
            }
            Result.success(identify)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Result.failure(error)
        }
    }

    private fun parseRetryAfterSeconds(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        header.trim().toLongOrNull()?.let { return it.coerceIn(1L, 300L) }
        return runCatching {
            val targetMs = ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant()
                .toEpochMilli()
            ((targetMs - System.currentTimeMillis()) / 1000L).coerceIn(1L, 300L)
        }.getOrNull()
    }

    companion object {
        const val MAX_EDR_BYTES = 512L * 1024L

        internal suspend fun executeCancellable(call: Call): Response =
            suspendCancellableCoroutine { continuation ->
                continuation.invokeOnCancellation {
                    runCatching { call.cancel() }
                }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(e)
                        }
                    }

                    override fun onResponse(call: Call, response: Response) {
                        if (continuation.isActive) {
                            continuation.resume(response) { _, value, _ ->
                                value.close()
                            }
                        } else {
                            response.close()
                        }
                    }
                })
            }

        internal fun readBoundedUtf8(body: ResponseBody, maxBytes: Long): String? {
            val declared = body.contentLength()
            if (declared > maxBytes) return null
            val initialCapacity = if (declared in 1L..maxBytes) {
                declared.toInt()
            } else {
                8192
            }
            val stream = body.byteStream()
            val out = ByteArrayOutputStream(initialCapacity)
            val buffer = ByteArray(8192)
            var total = 0L
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) return null
                out.write(buffer, 0, read)
            }
            return out.toString(Charsets.UTF_8.name())
        }
    }

    private fun collectionUrl(collectionId: String): HttpUrl.Builder {
        require(collectionId.isNotBlank()) { "Collection ID must not be blank" }
        return baseUrl.trimEnd('/').toHttpUrl().newBuilder()
            .addPathSegment("collections")
            .addPathSegment(collectionId)
    }

    internal fun buildPositionUrl(
        collectionId: String,
        lon: Double,
        lat: Double,
        parameters: List<String> = emptyList(),
        datetime: String? = null,
        z: String? = null
    ): HttpUrl = collectionUrl(collectionId)
        .addPathSegment("position")
        .addQueryParameter("coords", OgcCoordinateFormatter.formatCrs84Point(lon, lat))
        .apply {
            if (parameters.isNotEmpty()) {
                addQueryParameter("parameter-name", parameters.joinToString(","))
            }
            if (!datetime.isNullOrBlank()) addQueryParameter("datetime", datetime)
            if (!z.isNullOrBlank()) addQueryParameter("z", z)
            addQueryParameter("f", "json")
        }
        .build()

    private fun applyCredentials(builder: Request.Builder, url: HttpUrl) {
        try {
            credentialProvider.apply(builder, url)
        } catch (_: Exception) {
            throw IllegalStateException("Could not provide OGC credentials")
        }
    }
}

internal fun CoverageJson.toSummary(): String {
    if (ranges.isEmpty()) return "CoverageJSON received"
    val rawSummary = ranges.map { (id, range) ->
        val unit = parameters[id]?.let { it.unitSymbol ?: it.unitLabel }?.takeIf { it.isNotBlank() }
        val values = range.values.map { it.displayValue }
            .ifEmpty { listOf(CoverageValue.Missing.displayValue) }
        val axisValues = range.axisNames.firstOrNull()?.let(axes::get)?.values.orEmpty()
        val samples = values.mapIndexed { index, value ->
            val axisValue = axisValues.getOrNull(index)?.displayValue
            if (axisValue == null) value else "$axisValue: $value"
        }
        "$id: ${samples.joinToString(", ")}${unit?.let { " $it" } ?: ""}"
    }.joinToString(" | ")
    return if (rawSummary.length <= CoverageJsonParser.MAX_SUMMARY_CHARS) {
        rawSummary
    } else {
        rawSummary.take(CoverageJsonParser.MAX_SUMMARY_CHARS - 3) + "..."
    }
}

private val CoverageValue.displayValue: String
    get() = when (this) {
        is CoverageValue.NumberValue -> value.toString()
        is CoverageValue.TextValue -> value
        is CoverageValue.BooleanValue -> value.toString()
        CoverageValue.Missing -> "--"
    }
