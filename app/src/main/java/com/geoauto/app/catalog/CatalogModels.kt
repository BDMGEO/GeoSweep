package com.geoauto.app.catalog

/**
 * Signed OGC catalog document model (schemaVersion 2).
 *
 * Parsed with org.json (see [OgcCatalogParser]) so no kotlinx.serialization dependency is required.
 */
data class OgcCatalogDocument(
    val schemaVersion: Int,
    val catalogVersion: String,
    val generatedAtUtc: String,
    val minSupportedAppVersion: String? = null,
    val defaultViewport: CatalogViewport,
    val basemaps: List<CatalogBasemap>,
    val layers: List<CatalogLayer>,
    val edrEndpoints: List<CatalogEdrEndpoint> = emptyList(),
)

data class CatalogViewport(val lat: Double, val lon: Double, val zoom: Double)

data class CatalogBasemap(
    val id: String,
    val title: String,
    val theme: String,
    val styleUrl: String,
    val attribution: String,
    val offlineCacheable: Boolean = true,
)

data class CatalogLayer(
    val id: String,
    val title: String,
    val protocol: String,
    val tileUrlTemplate: String? = null,
    val baseCollectionUrl: String? = null,
    val tileMatrixSet: String = "WebMercatorQuad",
    /** OGC API - Tiles path order is {z}/{y}/{x} (tileMatrix/tileRow/tileCol). */
    val tileIndexOrder: String = "ZYX",
    val temporalCadenceMinutes: Int? = null,
    val maxPlaybackHours: Int = 6,
    val defaultOpacity: Float = 0.75f,
    val enabledByDefault: Boolean = false,
    val offlineCacheable: Boolean = false,
    val attribution: String,
    val legend: CatalogLegend? = null,
    val rateLimitPolicy: CatalogRateLimitPolicy = CatalogRateLimitPolicy(),
)

data class CatalogLegend(val unit: String, val stops: List<CatalogColorStop>)

data class CatalogColorStop(val value: Double, val color: String)

data class CatalogRateLimitPolicy(
    val maxRequestsPerSecond: Int = 4,
    val concurrencyCap: Int = 4,
)

data class CatalogEdrEndpoint(
    val id: String,
    val title: String,
    val baseCollectionUrl: String,
    val crs: String = "CRS84",
    /**
     * Request format. The pygeoapi demo accepts `f=json`; `f=CoverageJSON` returns HTTP 400
     * (see AGENTS.md), so the default differs from the original pack's "CoverageJSON".
     */
    val format: String = "json",
    val attribution: String,
    /** CRS84 bbox [west, south, east, north]. west > east denotes antimeridian crossing. */
    val spatialExtent: List<Double>? = null,
)
