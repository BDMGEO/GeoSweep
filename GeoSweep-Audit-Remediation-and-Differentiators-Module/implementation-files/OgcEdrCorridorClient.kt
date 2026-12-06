package app.geosweep.data.ogc

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

data class EdrCorridorResult(
    val wktLineString: String,
    val verticalLevel: String?,
    val summary: String,
    val rawCoverageJson: String
)

class OgcEdrCorridorClient(
    private val httpClient: OkHttpClient
) {
    suspend fun queryCorridorAhead(
        baseUrl: String,
        collectionId: String,
        originLat: Double,
        originLon: Double,
        bearingDeg: Double,
        distanceMiles: Double = 15.0,
        corridorWidthMiles: Double = 4.0,
        verticalLevelZ: String? = null,
        parameters: List<String> = emptyList(),
        datetimeIso: String? = null
    ): Result<EdrCorridorResult> = withContext(Dispatchers.IO) {
        runCatching {
            val (destLat, destLon) = projectDestination(originLat, originLon, bearingDeg, distanceMiles)
            val wkt = "LINESTRING(%.5f %.5f, %.5f %.5f)".format(originLon, originLat, destLon, destLat)

            val url = "$baseUrl/collections/$collectionId/corridor".toHttpUrl().newBuilder()
                .addQueryParameter("coords", wkt)
                .addQueryParameter("corridor-width", corridorWidthMiles.toString())
                .addQueryParameter("width-units", "mi")
                .addQueryParameter("corridor-height", "0")
                .addQueryParameter("height-units", "m")
                .addQueryParameter("f", "CoverageJSON")
                .apply {
                    if (!verticalLevelZ.isNullOrBlank()) addQueryParameter("z", verticalLevelZ)
                    if (parameters.isNotEmpty()) addQueryParameter("parameter-name", parameters.joinToString(","))
                    if (!datetimeIso.isNullOrBlank()) addQueryParameter("datetime", datetimeIso)
                }
                .build()

            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/prs.coverage+json, application/json")
                .build()

            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) error("EDR Corridor HTTP ${resp.code}: ${resp.message}")
                val body = resp.body?.string() ?: error("Empty EDR Corridor response")
                EdrCorridorResult(
                    wktLineString = wkt,
                    verticalLevel = verticalLevelZ,
                    summary = summarizeCoverage(body),
                    rawCoverageJson = body
                )
            }
        }
    }

    private fun projectDestination(latDeg: Double, lonDeg: Double, bearingDeg: Double, miles: Double): Pair<Double, Double> {
        val earthRadiusMiles = 3958.7613
        val dByR = miles / earthRadiusMiles
        val lat1 = Math.toRadians(latDeg)
        val lon1 = Math.toRadians(lonDeg)
        val brng = Math.toRadians(bearingDeg)

        val lat2 = asin(sin(lat1) * cos(dByR) + cos(lat1) * sin(dByR) * cos(brng))
        val lon2 = lon1 + atan2(
            sin(brng) * sin(dByR) * cos(lat1),
            cos(dByR) - sin(lat1) * sin(lat2)
        )
        return Math.toDegrees(lat2) to Math.toDegrees(lon2)
    }

    private fun summarizeCoverage(raw: String): String {
        return try {
            val root = JSONObject(raw)
            val ranges = root.optJSONObject("ranges") ?: return "Corridor CoverageJSON received"
            val parts = mutableListOf<String>()
            val keys = ranges.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val arr = ranges.optJSONObject(k)?.optJSONArray("values")
                if (arr != null && arr.length() > 0) {
                    val nums = (0 until arr.length()).mapNotNull { arr.optDouble(it).takeIf { v -> !v.isNaN() } }
                    if (nums.isNotEmpty()) {
                        parts.add("$k: max %.1f".format(nums.max()))
                    }
                }
            }
            if (parts.isEmpty()) "No numeric corridor values" else parts.joinToString(" | ")
        } catch (_: Exception) {
            "Corridor response (${raw.length} bytes)"
        }
    }
}
