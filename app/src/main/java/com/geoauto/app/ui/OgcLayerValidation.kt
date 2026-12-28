package com.geoauto.app.ui

import com.geoauto.app.BuildConfig
import com.geoauto.app.data.OgcCoordinateFormatter
import com.geoauto.app.data.network.OgcCollection
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI

internal fun isAllowedCleartextHost(host: String?, isDebugBuild: Boolean = BuildConfig.DEBUG): Boolean {
    val normalized = host?.lowercase() ?: return false
    return normalized == "127.0.0.1" || (isDebugBuild && normalized == "10.0.2.2")
}

internal fun validateEndpoint(value: String, isDebugBuild: Boolean = BuildConfig.DEBUG): String? {
    val url = value.trim().toHttpUrlOrNull() ?: return null
    if (url.scheme == "http" && !isAllowedCleartextHost(url.host, isDebugBuild)) return null
    if (url.scheme != "https" && url.scheme != "http") return null
    if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
    if (url.query != null || url.fragment != null) return null
    return url.toString().trimEnd('/')
}

internal fun credentialOriginForEndpoint(value: String): String? {
    val endpoint = validateEndpoint(value)?.toHttpUrlOrNull() ?: return null
    if (!endpoint.isHttps || endpoint.username.isNotEmpty() || endpoint.password.isNotEmpty()) {
        return null
    }
    return endpoint.newBuilder()
        .encodedPath("/")
        .query(null)
        .fragment(null)
        .build()
        .toString()
        .trimEnd('/')
}

internal fun inferTileTemplate(collection: OgcCollection, endpoint: String): String? {
    val tileLink = collection.links.firstOrNull { link ->
        val rel = link.rel.orEmpty().lowercase()
        rel.contains("tile") || link.href.contains("/tiles", ignoreCase = true)
    } ?: return null
    var href = tileLink.href
    if (!href.contains("{z}") && !href.contains("{tileMatrix}")) {
        href = when {
            href.endsWith("/") -> "${href}WebMercatorQuad/{z}/{y}/{x}"
            href.endsWith("/tiles", ignoreCase = true) ->
                "$href/WebMercatorQuad/{z}/{y}/{x}"
            href.endsWith("/{tileMatrixSetId}") ->
                "$href/{z}/{y}/{x}"
            else -> return null
        }
    }
    val resolved = runCatching {
        val safeHref = href.replace("{", "%7B").replace("}", "%7D")
        URI(endpoint.trimEnd('/') + "/").resolve(safeHref).toString()
            .replace("%7B", "{", ignoreCase = true)
            .replace("%7D", "}", ignoreCase = true)
    }.getOrNull() ?: return null
    return runCatching { normalizeTileTemplate(resolved) }.getOrNull()
}

private fun normalizeTileTemplate(value: String): String {
    val normalized = OgcCoordinateFormatter.normalizeTileTemplate(value)
    val isHttps = normalized.startsWith("https://", ignoreCase = true)
    val isLocalHttp = normalized.startsWith("http://", ignoreCase = true) && run {
        val host = runCatching { URI(normalized.replace("{", "%7B").replace("}", "%7D")).host?.lowercase() }.getOrNull()
        isAllowedCleartextHost(host)
    }
    require(isHttps || isLocalHttp) {
        "Tile URL template must use HTTPS (HTTP is permitted only for 127.0.0.1, or 10.0.2.2 in debug builds)."
    }
    val zCount = normalized.split("{z}").size - 1
    val yCount = normalized.split("{y}").size - 1
    val xCount = normalized.split("{x}").size - 1
    require(zCount == 1 && yCount == 1 && xCount == 1 && normalized.contains("{z}/{y}/{x}")) {
        "Tile template must preserve OGC tileMatrix/tileRow/tileCol ordering: {z}/{y}/{x}."
    }
    return normalized
}
