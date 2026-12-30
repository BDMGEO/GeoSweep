package com.geoauto.app.tiles

import com.geoauto.app.data.OgcCoordinateFormatter
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

object TileTemplate {
    fun normalize(raw: String): String = OgcCoordinateFormatter.normalizeTileTemplate(raw.trim())

    fun supportsRaster(raw: String): Boolean {
        val template = normalize(raw)
        return "{z}" in template && "{x}" in template && "{y}" in template
    }

    fun expand(normalized: String, zoom: Int, x: Int, y: Int): String =
        normalized.replace("{z}", zoom.toString())
            .replace("{y}", y.toString()).replace("{x}", x.toString())

    /** Configured OGC layers require a single contiguous matrix/row/column path. */
    fun validOgc(normalized: String, allowEmulator: Boolean): Boolean {
        if ("{z}/{y}/{x}" !in normalized) return false
        val rest = normalized.replaceFirst("{z}/{y}/{x}", "")
        if ("{z}" in rest || "{y}" in rest || "{x}" in rest) return false
        val url = expand(normalized, 0, 0, 0).toHttpUrlOrNull() ?: return false
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return false
        return url.isHttps || url.host == "127.0.0.1" || (allowEmulator && url.host == "10.0.2.2")
    }
}
