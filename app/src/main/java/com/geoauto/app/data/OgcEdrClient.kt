package com.geoauto.app.data

import com.geoauto.app.data.network.NoOgcCredentialProvider
import com.geoauto.app.data.network.OgcCredentialProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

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
    fun parse(raw: String): CoverageJson {
        val root = JSONObject(raw)
        val domain = root.optJSONObject("domain")
        val axesObject = domain?.optJSONObject("axes")
        val axes = linkedMapOf<String, CoverageAxis>()
        axesObject?.let { objectValue ->
            val names = objectValue.keys()
            while (names.hasNext()) {
                val name = names.next()
                val axis = objectValue.optJSONObject(name) ?: continue
                axes[name] = CoverageAxis(name, axis.optJSONArray("values").asCoverageValues())
            }
        }

        val parametersObject = root.optJSONObject("parameters")
        val parameters = linkedMapOf<String, CoverageParameter>()
        parametersObject?.let { objectValue ->
            val ids = objectValue.keys()
            while (ids.hasNext()) {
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
            while (ids.hasNext()) {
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

    private fun JSONArray?.asCoverageValues(): List<CoverageValue> {
        if (this == null) return emptyList()
        return (0 until length()).map { index ->
            when (val value = opt(index)) {
                null, JSONObject.NULL -> CoverageValue.Missing
                is Number -> {
                    val number = value.toDouble()
                    if (number.isFinite()) CoverageValue.NumberValue(number) else CoverageValue.Missing
                }
                is Boolean -> CoverageValue.BooleanValue(value)
                is String -> if (value.equals("NaN", ignoreCase = true) ||
                    value.equals("null", ignoreCase = true)
                ) {
                    CoverageValue.Missing
                } else {
                    value.toDoubleOrNull()?.let {
                        if (it.isFinite()) CoverageValue.NumberValue(it) else CoverageValue.Missing
                    } ?: CoverageValue.TextValue(value)
                }
                else -> CoverageValue.TextValue(value.toString())
            }
        }
    }

    private fun JSONArray?.asStrings(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { index ->
            optString(index).takeIf { it.isNotBlank() }
        }
    }

    private fun JSONArray?.asInts(): List<Int> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { index ->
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
    private val httpClient: OkHttpClient = OkHttpClient(),
    private val baseUrl: String,
    private val credentialProvider: OgcCredentialProvider = NoOgcCredentialProvider
) {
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
    ): Result<EdrIdentifyResult> = withContext(Dispatchers.IO) {
        runCatching {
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

            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    error("EDR HTTP ${response.code}: ${response.message}")
                }
                val body = response.body?.string() ?: error("Empty EDR response")
                val coverage = CoverageJsonParser.parse(body)
                EdrIdentifyResult(
                    lon = lon,
                    lat = lat,
                    valuesSummary = coverage.toSummary(),
                    rawJson = body,
                    coverage = coverage
                )
            }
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

private fun CoverageJson.toSummary(): String {
    if (ranges.isEmpty()) return "CoverageJSON received"
    return ranges.map { (id, range) ->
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
}

private val CoverageValue.displayValue: String
    get() = when (this) {
        is CoverageValue.NumberValue -> value.toString()
        is CoverageValue.TextValue -> value
        is CoverageValue.BooleanValue -> value.toString()
        CoverageValue.Missing -> "--"
    }
