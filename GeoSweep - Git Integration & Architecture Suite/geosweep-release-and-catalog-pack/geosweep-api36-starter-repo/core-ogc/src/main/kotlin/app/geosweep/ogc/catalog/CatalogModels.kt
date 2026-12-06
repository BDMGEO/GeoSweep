package app.geosweep.ogc.catalog

import kotlinx.serialization.Serializable

@Serializable
data class OgcCatalogDocument(
    val schemaVersion: Int,
    val catalogVersion: String,
    val generatedAtUtc: String,
    val defaultViewport: CatalogViewport,
    val basemaps: List<CatalogBasemap>,
    val layers: List<CatalogLayer>,
    val edrEndpoints: List<CatalogEdrEndpoint> = emptyList(),
)

@Serializable
data class CatalogViewport(
    val lat: Double,
    val lon: Double,
    val zoom: Double,
)

@Serializable
data class CatalogBasemap(
    val id: String,
    val title: String,
    val theme: String,
    val styleUrl: String,
    val attribution: String,
    val offlineCacheable: Boolean = true,
)

@Serializable
data class CatalogLayer(
    val id: String,
    val title: String,
    val protocol: String,
    val tileUrlTemplate: String? = null,
    val baseCollectionUrl: String? = null,
    val tileMatrixSet: String = "WebMercatorQuad",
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

@Serializable
data class CatalogLegend(
    val unit: String,
    val stops: List<CatalogColorStop>,
)

@Serializable
data class CatalogColorStop(
    val value: Double,
    val color: String,
)

@Serializable
data class CatalogRateLimitPolicy(
    val maxRequestsPerSecond: Int = 4,
    val concurrencyCap: Int = 4,
)

@Serializable
data class CatalogEdrEndpoint(
    val id: String,
    val title: String,
    val baseCollectionUrl: String,
    val crs: String = "CRS84",
    val format: String = "CoverageJSON",
    val attribution: String,
)
