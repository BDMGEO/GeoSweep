package app.geosweep.ogc

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Builds the single shared OkHttpClient for all GeoSweep tile, EDR, STAC, and catalog traffic.
 * Register the same instance with MapLibre via HttpRequestUtil.setOkHttpClient(client).
 */
object GeoSweepHttpFactory {
    private const val USER_AGENT = "GeoSweep/1.0 (+https://geosweep.app; open-ogc-client)"
    private const val CACHE_SIZE_BYTES = 250L * 1024L * 1024L // Tier 2: 250 MB volatile cache

    fun create(
        cacheDir: File,
        authHeaderProvider: (host: String) -> Pair<String, String>?,
        onTelemetry: (host: String, latencyMs: Long, bytes: Long, cacheHit: Boolean, code: Int) -> Unit
    ): OkHttpClient {
        val dispatcher = Dispatcher().apply {
            maxRequests = 24
            maxRequestsPerHost = 6 // Fair-use cap for NOAA, IEM, OpenFreeMap, pygeoapi
        }

        return OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .cache(Cache(File(cacheDir, "geosweep_tier2_http_cache"), CACHE_SIZE_BYTES))
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .addInterceptor(UserAgentAndAuthInterceptor(authHeaderProvider))
            .addInterceptor(RateLimitBackoffInterceptor())
            .addInterceptor(TelemetryInterceptor(onTelemetry))
            .build()
    }

    private class UserAgentAndAuthInterceptor(
        private val authHeaderProvider: (String) -> Pair<String, String>?
    ) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val orig = chain.request()
            val builder = orig.newBuilder().header("User-Agent", USER_AGENT)
            authHeaderProvider(orig.url.host)?.let { (k, v) -> builder.header(k, v) }
            return chain.proceed(builder.build())
        }
    }

    private class RateLimitBackoffInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val response = chain.proceed(chain.request())
            if (response.code == 429) {
                val retryAfterSec = response.header("Retry-After")?.toLongOrNull()?.coerceIn(1L, 30L) ?: 3L
                response.close()
                Thread.sleep(retryAfterSec * 1000L)
                return chain.proceed(chain.request())
            }
            return response
        }
    }

    private class TelemetryInterceptor(
        private val onTelemetry: (String, Long, Long, Boolean, Int) -> Unit
    ) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val startNs = System.nanoTime()
            val req = chain.request()
            val res = chain.proceed(req)
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            val bytes = res.body?.contentLength()?.coerceAtLeast(0L) ?: 0L
            val hit = res.cacheResponse != null && res.networkResponse == null
            onTelemetry(req.url.host, elapsedMs, bytes, hit, res.code)
            return res
        }
    }
}

data class EdrMeasurement(
    val parameter: String,
    val latestValue: String,
    val unit: String,
    val series: List<String> = emptyList()
)

data class EdrQueryResult(
    val queryType: String, // "position" or "corridor"
    val measurements: List<EdrMeasurement>,
    val summary: String,
    val rawJson: String
)

/**
 * Pure-Kotlin OGC API - EDR client supporting:
 * 1. /position (POINT(lon lat) in CRS84)
 * 2. /corridor (LINESTRING projected N miles ahead along vehicle heading)
 * 3. Optional vertical z-level & ISO-8601 UTC datetime intervals
 */
class OgcEdrClient(private val httpClient: OkHttpClient) {

    fun formatCrs84Point(lon: Double, lat: Double): String {
        require(lon in -180.0..180.0 && lat in -90.0..90.0) { "Invalid CRS84 coords: $lon, $lat" }
        return String.format(Locale.US, "POINT(%.6f %.6f)", lon, lat)
    }

    /**
     * Projects a geodesic destination point [distanceMiles] ahead along [bearingDeg] and returns
     * a CRS84 WKT LINESTRING for OGC API - EDR /corridor queries.
     */
    fun buildCorridorAheadWkt(
        lon: Double,
        lat: Double,
        bearingDeg: Double,
        distanceMiles: Double
    ): String {
        val earthRadiusMiles = 3958.7613
        val dR = distanceMiles / earthRadiusMiles
        val brng = Math.toRadians(bearingDeg)
        val lat1 = Math.toRadians(lat)
        val lon1 = Math.toRadians(lon)

        val lat2 = asin(sin(lat1) * cos(dR) + cos(lat1) * sin(dR) * cos(brng))
        val lon2 = lon1 + atan2(
            sin(brng) * sin(dR) * cos(lat1),
            cos(dR) - sin(lat1) * sin(lat2)
        )
        val destLat = Math.toDegrees(lat2)
        val destLon = ((Math.toDegrees(lon2) + 540.0) % 360.0) - 180.0
        return String.format(Locale.US, "LINESTRING(%.6f %.6f, %.6f %.6f)", lon, lat, destLon, destLat)
    }

    suspend fun queryPosition(
        baseUrl: String,
        collectionId: String,
        lon: Double,
        lat: Double,
        parameters: List<String> = emptyList(),
        datetimeUtc: String? = null,
        verticalZ: String? = null
    ): Result<EdrQueryResult> = executeEdr(
        url = "$baseUrl/collections/$collectionId/position",
        coordsWkt = formatCrs84Point(lon, lat),
        queryType = "position",
        parameters = parameters,
        datetimeUtc = datetimeUtc,
        verticalZ = verticalZ,
        extraParams = emptyMap()
    )

    suspend fun queryCorridorAhead(
        baseUrl: String,
        collectionId: String,
        lon: Double,
        lat: Double,
        bearingDeg: Double,
        distanceMiles: Double = 15.0,
        corridorWidthKm: Double = 5.0,
        parameters: List<String> = emptyList(),
        datetimeUtc: String? = null,
        verticalZ: String? = null
    ): Result<EdrQueryResult> = executeEdr(
        url = "$baseUrl/collections/$collectionId/corridor",
        coordsWkt = buildCorridorAheadWkt(lon, lat, bearingDeg, distanceMiles),
        queryType = "corridor",
        parameters = parameters,
        datetimeUtc = datetimeUtc,
        verticalZ = verticalZ,
        extraParams = mapOf(
            "corridor-width" to corridorWidthKm.toString(),
            "width-units" to "km",
            "corridor-height" to "1",
            "height-units" to "km"
        )
    )

    private suspend fun executeEdr(
        url: String,
        coordsWkt: String,
        queryType: String,
        parameters: List<String>,
        datetimeUtc: String?,
        verticalZ: String?,
        extraParams: Map<String, String>
    ): Result<EdrQueryResult> = withContext(Dispatchers.IO) {
        runCatching {
            val httpUrl = url.toHttpUrl().newBuilder()
                .addQueryParameter("coords", coordsWkt)
                .addQueryParameter("f", "CoverageJSON")
                .apply {
                    if (parameters.isNotEmpty()) addQueryParameter("parameter-name", parameters.joinToString(","))
                    if (!datetimeUtc.isNullOrBlank()) addQueryParameter("datetime", datetimeUtc)
                    if (!verticalZ.isNullOrBlank()) addQueryParameter("z", verticalZ)
                    extraParams.forEach { (k, v) -> addQueryParameter(k, v) }
                }
                .build()

            val request = Request.Builder()
                .url(httpUrl)
                .header("Accept", "application/prs.coverage+json, application/json")
                .build()

            httpClient.newCall(request).execute().use { res ->
                if (!res.isSuccessful) error("EDR HTTP ${res.code}: ${res.message}")
                val raw = res.body?.string() ?: error("Empty EDR body")
                parseCoverageJson(queryType, raw)
            }
        }
    }

    internal fun parseCoverageJson(queryType: String, raw: String): EdrQueryResult {
        val root = JSONObject(raw)
        val ranges = root.optJSONObject("ranges")
        val params = root.optJSONObject("parameters")
        val measurements = mutableListOf<EdrMeasurement>()

        if (ranges != null) {
            val keys = ranges.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val arr = ranges.optJSONObject(key)?.optJSONArray("values")
                val series = buildList {
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val v = arr.opt(i)
                            add(if (v == null || v == JSONObject.NULL || v.toString() == "NaN") "--" else v.toString())
                        }
                    }
                }
                val latest = series.lastOrNull() ?: "--"
                val unitObj = params?.optJSONObject(key)?.optJSONObject("unit")
                val unit = unitObj?.optString("symbol")?.takeIf { it.isNotBlank() }
                    ?: unitObj?.optJSONObject("symbol")?.optString("value")?.takeIf { it.isNotBlank() }
                    ?: ""
                measurements.add(EdrMeasurement(key, latest, unit, series))
            }
        }

        val summary = if (measurements.isEmpty()) {
            "No EDR values"
        } else {
            measurements.joinToString(" | ") { m ->
                if (m.unit.isNotEmpty()) "${m.parameter}: ${m.latestValue} ${m.unit}" else "${m.parameter}: ${m.latestValue}"
            }
        }
        return EdrQueryResult(queryType, measurements, summary, raw)
    }
}
