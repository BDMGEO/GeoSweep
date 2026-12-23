package com.geoauto.app.ui

import com.geoauto.app.map.RadarColorMode
import com.geoauto.app.networking.LocalNetworkGuard
import com.geoauto.app.networking.SafeRedirectAndSizeInterceptor
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

data class DeepLinkTarget(
    val latitude: Double? = null,
    val longitude: Double? = null,
    val zoom: Double? = null,
    val presetId: String? = null,
    val playbackMode: String? = null,
    val ogcEndpoint: String? = null,
    val radarColorMode: RadarColorMode? = null
)

/**
 * Safely parses `geosweep://preset?...`, `geosweep://open?...`, and `https://geosweep.app/open?...` deep links.
 * Rejects unsupported schemes, hosts, inline credentials, and out-of-range coordinates.
 */
object DeepLinkParser {

    private val PRESET_ID_REGEX = Regex("^[A-Za-z0-9._-]{1,64}$")

    fun parse(rawUri: String?): DeepLinkTarget? {
        val trimmed = rawUri?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (trimmed.length > 2_048) return null

        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        val path = uri.normalize().rawPath.orEmpty()

        val supported = when (scheme) {
            "geosweep" -> host == "preset" || host == "open"
            "https" -> host == "geosweep.app" && (path == "/open" || path.startsWith("/open/"))
            else -> false
        }
        if (!supported) return null
        if (uri.rawUserInfo != null) return null

        val params = parseQueryParams(uri.rawQuery)

        val lat = params["lat"]?.toDoubleOrNull()?.takeIf { it.isFinite() && it in -90.0..90.0 }
        val lon = params["lon"]?.toDoubleOrNull()?.takeIf { it.isFinite() && it in -180.0..180.0 }
        val validCoords = lat != null && lon != null

        val zoom = params["zoom"]?.toDoubleOrNull()?.takeIf { it.isFinite() && it in 1.0..20.0 }
        val presetId = (params["preset"] ?: params["layer"])
            ?.trim()
            ?.takeIf { PRESET_ID_REGEX.matches(it) }
        val playbackMode = params["mode"]
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?.takeIf { it in setOf("radar_live", "radar_historical", "observations") }
        val ogcEndpoint = params["endpoint"]?.let(::sanitizeOgcEndpoint)
        val radarColorMode = params["cud"]?.trim()?.lowercase(Locale.ROOT)?.let { flag ->
            when (flag) {
                "1", "true", "cud" -> RadarColorMode.CUD_COLORBLIND_SAFE
                "0", "false", "standard" -> RadarColorMode.STANDARD_NEXRAD
                else -> null
            }
        }

        if (!validCoords && presetId == null && playbackMode == null &&
            ogcEndpoint == null && radarColorMode == null
        ) {
            return null
        }

        return DeepLinkTarget(
            latitude = if (validCoords) lat else null,
            longitude = if (validCoords) lon else null,
            zoom = zoom,
            presetId = presetId,
            playbackMode = playbackMode,
            ogcEndpoint = ogcEndpoint,
            radarColorMode = radarColorMode
        )
    }

    private fun sanitizeOgcEndpoint(rawEndpoint: String): String? {
        val httpUrl = rawEndpoint.trim().toHttpUrlOrNull() ?: return null
        if (httpUrl.scheme != "https") return null
        if (httpUrl.username.isNotEmpty() || httpUrl.password.isNotEmpty()) return null
        if (httpUrl.query != null || httpUrl.fragment != null) return null
        val host = httpUrl.host.trim().trimStart('[').trimEnd(']').lowercase(Locale.ROOT)
        if (host.isEmpty()) return null
        if (host == "0.0.0.0" || host.startsWith("0.") || host == "::" || host == "0:0:0:0:0:0:0:0") {
            return null
        }
        if (SafeRedirectAndSizeInterceptor.isLoopbackHost(host)) return null
        if (LocalNetworkGuard.isLiteralLocalOrLanHost(host)) return null
        return httpUrl.toString().trimEnd('/')
    }

    private fun parseQueryParams(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isEmpty()) continue
            val idx = pair.indexOf('=')
            val rawKey = if (idx >= 0) pair.substring(0, idx) else pair
            val rawValue = if (idx >= 0) pair.substring(idx + 1) else ""
            val key = runCatching {
                URLDecoder.decode(rawKey, StandardCharsets.UTF_8.name())
            }.getOrNull()?.lowercase(Locale.ROOT) ?: continue
            val value = runCatching {
                URLDecoder.decode(rawValue, StandardCharsets.UTF_8.name())
            }.getOrNull() ?: continue
            if (key.isNotBlank() && key !in result) {
                result[key] = value
            }
        }
        return result
    }
}
