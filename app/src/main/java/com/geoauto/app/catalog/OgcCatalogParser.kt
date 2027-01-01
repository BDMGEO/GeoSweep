package com.geoauto.app.catalog

import org.json.JSONArray
import org.json.JSONObject

enum class CatalogSource {
    REMOTE_VERIFIED,
    LOCAL_CACHE_NOT_MODIFIED,
    LOCAL_CACHE_FALLBACK,
    BUNDLED_ASSET_FALLBACK,
}

data class CatalogLoadResult(
    val catalog: OgcCatalogDocument,
    val source: CatalogSource,
    val diagnosticCode: String,
    val updateRequired: Boolean = false,
)

/** Strict org.json parser/validator for schemaVersion 2 catalogs. */
object OgcCatalogParser {
    const val SUPPORTED_SCHEMA_VERSION = 2

    fun parseAndValidate(rawJson: String): OgcCatalogDocument {
        val root = JSONObject(rawJson)
        val schemaVersion = root.getInt("schemaVersion")
        require(schemaVersion == SUPPORTED_SCHEMA_VERSION) {
            "Unsupported catalog schemaVersion: $schemaVersion"
        }
        val vp = root.getJSONObject("defaultViewport")
        val basemaps = root.getJSONArray("basemaps").objects().map { it.toBasemap() }
        val layers = root.getJSONArray("layers").objects().map { it.toLayer() }
        val edr = root.optJSONArray("edrEndpoints")?.objects()?.map { it.toEdr() }.orEmpty()
        require(basemaps.isNotEmpty()) { "Catalog must declare at least one basemap" }
        require(layers.isNotEmpty()) { "Catalog must declare at least one layer" }
        require(basemaps.all { it.attribution.isNotBlank() }) { "Basemap missing attribution" }
        require(layers.all { it.attribution.isNotBlank() }) { "Layer missing attribution" }
        require(edr.all { it.attribution.isNotBlank() }) { "EDR endpoint missing attribution" }
        return OgcCatalogDocument(
            schemaVersion = schemaVersion,
            catalogVersion = root.getString("catalogVersion"),
            generatedAtUtc = root.getString("generatedAtUtc"),
            minSupportedAppVersion = root.str("minSupportedAppVersion")?.trim()?.takeIf { it.isNotEmpty() },
            defaultViewport = CatalogViewport(
                vp.getDouble("lat"), vp.getDouble("lon"), vp.getDouble("zoom"),
            ),
            basemaps = basemaps,
            layers = layers,
            edrEndpoints = edr,
        )
    }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

    private fun JSONObject.str(key: String): String? =
        if (has(key) && !isNull(key)) getString(key) else null

    private fun JSONObject.toBasemap() = CatalogBasemap(
        id = getString("id"),
        title = getString("title"),
        theme = getString("theme"),
        styleUrl = getString("styleUrl"),
        attribution = str("attribution").orEmpty(),
        offlineCacheable = optBoolean("offlineCacheable", true),
    )

    private fun JSONObject.toLayer(): CatalogLayer {
        val legendObj = optJSONObject("legend")
        val rate = optJSONObject("rateLimitPolicy")
        return CatalogLayer(
            id = getString("id"),
            title = getString("title"),
            protocol = getString("protocol"),
            tileUrlTemplate = str("tileUrlTemplate"),
            baseCollectionUrl = str("baseCollectionUrl"),
            tileMatrixSet = optString("tileMatrixSet", "WebMercatorQuad"),
            tileIndexOrder = optString("tileIndexOrder", "ZYX"),
            temporalCadenceMinutes = if (has("temporalCadenceMinutes") && !isNull("temporalCadenceMinutes")) {
                getInt("temporalCadenceMinutes")
            } else {
                null
            },
            maxPlaybackHours = optInt("maxPlaybackHours", 6),
            defaultOpacity = optDouble("defaultOpacity", 0.75).toFloat(),
            enabledByDefault = optBoolean("enabledByDefault", false),
            offlineCacheable = optBoolean("offlineCacheable", false),
            attribution = str("attribution").orEmpty(),
            legend = legendObj?.let { l ->
                CatalogLegend(
                    unit = l.getString("unit"),
                    stops = l.getJSONArray("stops").objects().map {
                        CatalogColorStop(it.getDouble("value"), it.getString("color"))
                    },
                )
            },
            rateLimitPolicy = rate?.let {
                CatalogRateLimitPolicy(
                    maxRequestsPerSecond = it.optInt("maxRequestsPerSecond", 4),
                    concurrencyCap = it.optInt("concurrencyCap", 4),
                )
            } ?: CatalogRateLimitPolicy(),
        )
    }

    private const val SPATIAL_EXTENT_SIZE = 4
    private const val NORTH_INDEX = 3
    private const val MIN_LAT = -90.0
    private const val MAX_LAT = 90.0
    private const val MIN_LON = -180.0
    private const val MAX_LON = 180.0

    private fun JSONObject.toEdr() = CatalogEdrEndpoint(
        id = getString("id"),
        title = getString("title"),
        baseCollectionUrl = getString("baseCollectionUrl"),
        crs = optString("crs", "CRS84"),
        format = optString("format", "json"),
        attribution = str("attribution").orEmpty(),
        spatialExtent = optJSONArray("spatialExtent")?.let { extent ->
            require(extent.length() == SPATIAL_EXTENT_SIZE) {
                "EDR spatialExtent must contain west,south,east,north"
            }
            (0 until SPATIAL_EXTENT_SIZE).map { extent.getDouble(it) }.also { values ->
                val west = values[0]
                val south = values[1]
                val east = values[2]
                val north = values[NORTH_INDEX]
                require(
                    values.all { it.isFinite() } &&
                        west in MIN_LON..MAX_LON && east in MIN_LON..MAX_LON &&
                        south in MIN_LAT..MAX_LAT && north in MIN_LAT..MAX_LAT &&
                        south <= north,
                ) {
                    "Invalid CRS84 EDR spatialExtent"
                }
            }
        },
    )
}
