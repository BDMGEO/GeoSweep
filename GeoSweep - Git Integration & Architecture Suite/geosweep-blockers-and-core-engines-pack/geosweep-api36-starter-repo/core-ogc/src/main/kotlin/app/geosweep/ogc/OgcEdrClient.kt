package app.geosweep.ogc

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale

data class EdrParameterReading(
    val key: String,
    val label: String,
    val unitSymbol: String,
    val latestValue: Float,
    val seriesValues: List<Float>,
) {
    fun formattedLatest(): String {
        val num = if (latestValue.isNaN()) "--" else String.format(Locale.US, "%.1f", latestValue)
        return if (unitSymbol.isNotEmpty()) "$label: $num $unitSymbol" else "$label: $num"
    }
}

data class EdrIdentifyResult(
    val lon: Double,
    val lat: Double,
    val readings: List<EdrParameterReading>,
    val summary: String,
    val rawJson: String,
)

/**
 * Pure-Kotlin OGC API - EDR client & CoverageJSON parser (G-03, F-18, S-05, Pillar 6):
 * - Enforces CRS84 POINT(lon lat) with Locale.US via OgcUrlBuilder.
 * - Supports optional 6-hour datetime intervals and vertical z levels.
 * - Extracts parameter units and converts null / NaN / -999 / -9999 sentinels to Float.NaN ("--").
 */
class OgcEdrClient(
    private val httpClient: OkHttpClient,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun queryPosition(
        baseCollectionUrl: String,
        lon: Double,
        lat: Double,
        parameters: List<String> = emptyList(),
        datetimeIsoOrInterval: String? = null,
        verticalZ: String? = null,
    ): Result<EdrIdentifyResult> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = OgcUrlBuilder.buildEdrPositionUrl(
                baseCollectionUrl = baseCollectionUrl,
                lon = lon,
                lat = lat,
                datetimeIso = datetimeIsoOrInterval,
                parameterNames = parameters,
            )
            val finalUrl = if (!verticalZ.isNullOrBlank()) {
                baseUrl.newBuilder().addQueryParameter("z", verticalZ).build()
            } else {
                baseUrl
            }

            val req = Request.Builder()
                .url(finalUrl)
                .header("Accept", "application/prs.coverage+json, application/json")
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("EDR HTTP ${resp.code}: ${resp.message}")
                }
                val body = resp.body?.string() ?: error("Empty EDR CoverageJSON body")
                parseCoverageJson(lon = lon, lat = lat, rawJson = body)
            }
        }
    }

    fun parseCoverageJson(lon: Double, lat: Double, rawJson: String): EdrIdentifyResult {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val ranges = root["ranges"] as? JsonObject
        val params = root["parameters"] as? JsonObject

        if (ranges == null || ranges.isEmpty()) {
            return EdrIdentifyResult(
                lon = lon,
                lat = lat,
                readings = emptyList(),
                summary = "No EDR parameter values",
                rawJson = rawJson,
            )
        }

        val readings = ranges.entries.map { (key, rangeElem) ->
            val rangeObj = rangeElem as? JsonObject
            val valuesArr = rangeObj?.get("values") as? JsonArray
            val paramObj = params?.get(key) as? JsonObject

            val label = extractLabel(paramObj) ?: key
            val unitSymbol = extractUnitSymbol(paramObj)
            val series = valuesArr?.map { sanitizeSentinel(it) } ?: emptyList()
            val latest = series.lastOrNull() ?: Float.NaN

            EdrParameterReading(
                key = key,
                label = label,
                unitSymbol = unitSymbol,
                latestValue = latest,
                seriesValues = series,
            )
        }

        val summary = readings.joinToString(" | ") { it.formattedLatest() }
        return EdrIdentifyResult(
            lon = lon,
            lat = lat,
            readings = readings,
            summary = summary,
            rawJson = rawJson,
        )
    }

    private fun extractLabel(paramObj: JsonObject?): String? {
        val obsProp = paramObj?.get("observedProperty") as? JsonObject
        val labelObj = obsProp?.get("label") as? JsonObject ?: paramObj?.get("label") as? JsonObject
        return labelObj?.get("en")?.jsonPrimitive?.content
            ?: labelObj?.values?.firstOrNull()?.jsonPrimitive?.content
    }

    private fun extractUnitSymbol(paramObj: JsonObject?): String {
        val unitObj = paramObj?.get("unit") as? JsonObject ?: return ""
        val symbolElem = unitObj["symbol"] ?: return ""
        return when (symbolElem) {
            is JsonPrimitive -> symbolElem.content
            is JsonObject -> symbolElem["value"]?.jsonPrimitive?.content.orEmpty()
            else -> ""
        }
    }

    private fun sanitizeSentinel(elem: kotlinx.serialization.json.JsonElement): Float {
        if (elem is JsonNull) return Float.NaN
        val prim = elem as? JsonPrimitive ?: return Float.NaN
        val d = prim.doubleOrNull ?: return Float.NaN
        if (!d.isFinite()) return Float.NaN
        // Pillar 6: Convert common meteorological missing-data sentinels to Float.NaN
        if (d <= -999.0 || d == -9999.0 || d == 9999.0) return Float.NaN
        return d.toFloat()
    }
}
