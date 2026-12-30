package com.geoauto.app.ui.ogc

import com.geoauto.app.BuildConfig
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import com.geoauto.app.tiles.TileTemplate
import com.geoauto.app.ui.validateEndpoint

internal const val MAX_IMPORT_PAYLOAD_CHARS = 64 * 1024

internal fun validateImportPayloadLength(rawPayload: String): String? =
    if (rawPayload.length > MAX_IMPORT_PAYLOAD_CHARS) {
        "Import payload exceeds the 64 KB size limit."
    } else {
        null
    }

internal fun extractDiscoveryBaseUrl(rawUrl: String): String? {
    val clean = rawUrl.trim().substringBefore('?').substringBefore('#')
    val collectionsIndex = clean.indexOf("/collections/", ignoreCase = true)
    val baseCandidate = if (collectionsIndex > 0) {
        clean.substring(0, collectionsIndex)
    } else {
        clean
    }
    return validateEndpoint(baseCandidate)
}

internal fun isValidHttpsWebMercatorTileTemplate(normalizedTemplate: String): Boolean =
    TileTemplate.validOgc(normalizedTemplate, BuildConfig.DEBUG)

sealed interface ValidatedEndpoint {
    data class Tiles(val layer: MapLayerConfig, val baseUrl: String?) : ValidatedEndpoint
    data class Collection(val baseUrl: String, val id: String) : ValidatedEndpoint
}

internal fun validateConnection(raw: String, collectionId: String?): ValidatedEndpoint? {
    val template = TileTemplate.normalize(raw)
    val base = extractDiscoveryBaseUrl(raw)
    if ('{' !in template && '}' !in template) {
        return if (base != null && !collectionId.isNullOrBlank()) {
            ValidatedEndpoint.Collection(base, collectionId)
        } else null
    }
    if (!isValidHttpsWebMercatorTileTemplate(template)) return null
    val layer = runCatching {
        MapLayerConfig(
            id = collectionId?.let { "custom-$it" } ?: "custom-ogc-layer",
            name = collectionId ?: "Custom OGC Layer",
            urlTemplate = template,
            type = MapLayerType.RASTER,
            cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
            minZoom = 0.0, maxZoom = 18.0, opacity = 0.8f,
        )
    }.getOrNull() ?: return null
    return ValidatedEndpoint.Tiles(layer, base)
}
