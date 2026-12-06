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

/**
 * Result of an OGC API - EDR `/corridor` query projected ahead of the vehicle.
 *
 * @property wktLineString The CRS84 WKT LINESTRING sent to the server (lon first!).
 * @property verticalLevel Optional 4D vertical level (`z`) queried (e.g. "surface", "850").
 * @property summary Human-readable summary of peak values along the corridor.
 * @property rawCoverageJson Full CoverageJSON payload for detailed inspection/sparklines.
 */
data class EdrCorridorResult(
    val wktLineString: String,
    val verticalLevel: String?,
    val summary: String,
    val rawCoverageJson: String
)

/**
 * =============================================================================
 * Differentiator #1: OGC API - EDR Corridor-Ahead & 4D (X, Y, Z, T) Client
 * =============================================================================
 * WHAT THIS DOES:
 * Instead of only identifying the single pixel underneath the car, GeoSweep
 * projects a great-circle line 5–25 miles ahead along the driver's current GPS
 * bearing and queries OGC API - EDR `/collections/{id}/corridor` with an
 * optional vertical level (`z`, e.g., surface, 850 hPa, 500 hPa).
 *
 * CRITICAL OGC GOTCHA (DO NOT BREAK):
 * OGC CRS84 WKT coordinates are STRICTLY **longitude first, latitude second**:
 *   `LINESTRING(lon1 lat1, lon2 lat2)`
 * Android `Location` and MapLibre `LatLng` expose `latitude` first. Swapping
 * them will silently query the wrong hemisphere or fail with HTTP 400.
 *
 * DEPENDENCY INJECTION:
 * Always pass the shared `GeoSweepServices.okHttpClient` — never `OkHttpClient()`.
 * =============================================================================
 */
class OgcEdrCorridorClient(
    private val httpClient: OkHttpClient
) {
    /**
     * Pure helper exposed as internal/public so JVM unit tests can assert exact
     * CRS84 WKT formatting and spherical projection without making network calls.
     */
    fun buildCorridorWkt(
        originLat: Double,
        originLon: Double,
        bearingDeg: Double,
        distanceMiles: Double
    ): String {
        val (destLat, destLon) = projectDestination(originLat, originLon, bearingDeg, distanceMiles)
        // STRICT CRS84 AXIS ORDER: lon first, lat second
        return "LINESTRING(%.5f %.5f, %.5f %.5f)".format(originLon, originLat, destLon, destLat)
    }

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
            val wkt = buildCorridorWkt(originLat, originLon, bearingDeg, distanceMiles)

            val url = "${baseUrl.trimEnd('/')}/collections/$collectionId/corridor"
                .toHttpUrl()
                .newBuilder()
                .addQueryParameter("coords", wkt)
                .addQueryParameter("corridor-width", corridorWidthMiles.toString())
                .addQueryParameter("width-units", "mi")
                .addQueryParameter("corridor-height", "0")
                .addQueryParameter("height-units", "m")
                .addQueryParameter("f", "CoverageJSON")
                .apply {
                    if (!verticalLevelZ.isNullOrBlank()) {
                        addQueryParameter("z", verticalLevelZ)
                    }
                    if (parameters.isNotEmpty()) {
                        addQueryParameter("parameter-name", parameters.joinToString(","))
                    }
                    if (!datetimeIso.isNullOrBlank()) {
                        addQueryParameter("datetime", datetimeIso)
                    }
                }
                .build()

            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/prs.coverage+json, application/json")
                .build()

            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("EDR Corridor HTTP ${resp.code}: ${resp.message}")
                }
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

    /**
     * Spherical great-circle destination formula (WGS84 mean Earth radius in miles).
     */
    private fun projectDestination(
        latDeg: Double,
        lonDeg: Double,
        bearingDeg: Double,
        miles: Double
    ): Pair<Double, Double> {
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

    /**
     * Extracts the peak numeric value per CoverageJSON parameter range for a
     * concise, driver-scannable summary (e.g., "wind_kt: max 46.2 | precip: max 1.4").
     */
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
                    val nums = (0 until arr.length())
                        .mapNotNull { arr.optDouble(it).takeIf { v -> !v.isNaN() } }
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
