package com.geoauto.app.offline

import org.json.JSONObject

/** Preserves unknown fields when migrating a persisted loopback style URL. */
class OfflineRegionMetadata private constructor(id: Long, private val raw: JSONObject) {
    private fun text(key: String) = raw.optString(key).takeIf { it.isNotBlank() && it != "null" }

    val name = text(META_NAME) ?: "Offline region $id"
    val styleFile = text(META_STYLE_FILE)
    val styleUrl = text(META_STYLE_URL)
    val estimatedBytes = raw.optLong(META_ESTIMATED_BYTES, 0L)
    val estimatedTiles = raw.optLong(META_ESTIMATED_TILES, 0L)
    val wifiOnly = raw.optBoolean(META_WIFI_UNMETERED_ONLY, true)

    fun withStyleUrl(url: String): ByteArray =
        JSONObject(raw.toString()).put(META_STYLE_URL, url).toString().encodeToByteArray()

    companion object {
        private const val META_NAME = "name"
        private const val META_STYLE_FILE = "styleFile"
        private const val META_STYLE_URL = "styleUrl"
        private const val META_ESTIMATED_TILES = "estimatedTiles"
        private const val META_ESTIMATED_BYTES = "estimatedBytes"
        private const val META_WIFI_UNMETERED_ONLY = "wifiUnmeteredOnly"

        fun decode(id: Long, bytes: ByteArray): OfflineRegionMetadata {
            val raw = runCatching { JSONObject(bytes.decodeToString()) }.getOrElse { JSONObject() }
            return OfflineRegionMetadata(id, raw)
        }

        fun encode(
            name: String, styleFile: String, styleUrl: String,
            estimatedTiles: Long, estimatedBytes: Long, wifiOnly: Boolean,
        ): ByteArray = JSONObject()
            .put(META_NAME, name)
            .put(META_STYLE_FILE, styleFile)
            .put(META_STYLE_URL, styleUrl)
            .put(META_ESTIMATED_TILES, estimatedTiles)
            .put(META_ESTIMATED_BYTES, estimatedBytes)
            .put(META_WIFI_UNMETERED_ONLY, wifiOnly)
            .toString().encodeToByteArray()
    }
}
