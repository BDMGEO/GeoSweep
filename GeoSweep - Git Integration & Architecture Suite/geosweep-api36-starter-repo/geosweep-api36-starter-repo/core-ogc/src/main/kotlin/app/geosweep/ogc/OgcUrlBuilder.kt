package app.geosweep.ogc

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

data class HostScopeKey(
    val scheme: String,
    val host: String,
    val port: Int,
)

object OgcUrlBuilder {

    /**
     * F-01: OGC API - Tiles strictly uses WebMercatorQuad/{tileMatrix}/{tileRow}/{tileCol} -> {z}/{y}/{x}.
     */
    fun buildOgcTileUrl(
        baseCollectionUrl: String,
        z: Int,
        x: Int,
        y: Int,
        datetimeIso: String? = null,
        tileMatrixSetId: String = "WebMercatorQuad",
    ): HttpUrl {
        val base = requireSafeUrl(baseCollectionUrl, allowPrivateNetwork = true)
        val builder = base.newBuilder()
            .addPathSegment("tiles")
            .addPathSegment(tileMatrixSetId)
            .addPathSegment(z.toString())
            .addPathSegment(y.toString()) // tileRow
            .addPathSegment(x.toString()) // tileCol
        if (!datetimeIso.isNullOrBlank()) {
            builder.addQueryParameter("datetime", datetimeIso)
        }
        return builder.build()
    }

    /**
     * F-02 / S-05: OGC API - EDR CRS84 strictly uses longitude-first WKT POINT(lon lat) formatted with Locale.US.
     */
    fun buildEdrPositionUrl(
        baseCollectionUrl: String,
        lon: Double,
        lat: Double,
        datetimeIso: String? = null,
        parameterNames: List<String> = emptyList(),
    ): HttpUrl {
        val base = requireSafeUrl(baseCollectionUrl, allowPrivateNetwork = true)
        val wkt = String.format(Locale.US, "POINT(%.6f %.6f)", lon, lat)
        val builder = base.newBuilder()
            .addPathSegment("position")
            .addQueryParameter("coords", wkt)
            .addQueryParameter("crs", "CRS84")
            .addQueryParameter("f", "CoverageJSON")
        if (!datetimeIso.isNullOrBlank()) {
            builder.addQueryParameter("datetime", datetimeIso)
        }
        if (parameterNames.isNotEmpty()) {
            builder.addQueryParameter("parameter-name", parameterNames.joinToString(","))
        }
        return builder.build()
    }

    /**
     * S-14: WMS 1.3.0 axis ordering — EPSG:4326 uses (minLat,minLon,maxLat,maxLon),
     * whereas CRS:84 / EPSG:3857 uses (minX,minY,maxX,maxY).
     */
    fun formatWms130Bbox(
        crs: String,
        minLon: Double,
        minLat: Double,
        maxLon: Double,
        maxLat: Double,
    ): String {
        return if (crs.equals("EPSG:4326", ignoreCase = true)) {
            String.format(Locale.US, "%.6f,%.6f,%.6f,%.6f", minLat, minLon, maxLat, maxLon)
        } else {
            String.format(Locale.US, "%.6f,%.6f,%.6f,%.6f", minLon, minLat, maxLon, maxLat)
        }
    }

    /**
     * S-09: Preset & deep-link URI allowlist. Blocks non-HTTP(S) schemes and optionally blocks
     * private/loopback/Tailscale addresses unless explicitly confirmed by the user.
     */
    fun requireSafeUrl(rawUrl: String, allowPrivateNetwork: Boolean = false): HttpUrl {
        val parsed = rawUrl.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Invalid URL: $rawUrl")
        if (parsed.scheme != "https" && !(allowPrivateNetwork && parsed.scheme == "http")) {
            throw SecurityException("Blocked disallowed URL scheme: ${parsed.scheme}")
        }
        if (!allowPrivateNetwork && isPrivateOrLocalHost(parsed.host)) {
            throw SecurityException("Private/local host requires explicit user confirmation: ${parsed.host}")
        }
        return parsed
    }

    /**
     * S-09: Scope stored API keys strictly to (scheme, host, port) so presets cannot redirect secrets.
     */
    fun hostScopeKey(url: HttpUrl): HostScopeKey = HostScopeKey(
        scheme = url.scheme.lowercase(Locale.US),
        host = url.host.lowercase(Locale.US),
        port = url.port,
    )

    fun isPrivateOrLocalHost(host: String): Boolean {
        val h = host.lowercase(Locale.US)
        if (h == "localhost" || h == "::1" || h.endsWith(".local") || h.endsWith(".ts.net")) return true
        if (h.startsWith("127.") || h.startsWith("10.") || h.startsWith("192.168.")) return true
        // Tailscale CGNAT 100.64.0.0/10
        if (h.startsWith("100.")) {
            val second = h.split('.').getOrNull(1)?.toIntOrNull() ?: return false
            if (second in 64..127) return true
        }
        // RFC 1918 172.16.0.0/12
        if (h.startsWith("172.")) {
            val second = h.split('.').getOrNull(1)?.toIntOrNull() ?: return false
            if (second in 16..31) return true
        }
        return false
    }
}
