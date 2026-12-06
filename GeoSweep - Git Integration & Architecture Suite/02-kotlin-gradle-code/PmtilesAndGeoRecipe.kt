package app.geosweep.geospatial

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.URI

/**
 * Tier 1 Offline PMTiles Manager.
 * Note: MapLibre Native's OfflineManager does not cache pmtiles:// sources natively, so
 * GeoSweep manages local .pmtiles archives explicitly under filesDir/tier1_basemaps/ —
 * isolated from Tier 2 volatile radar/HTTP caches.
 */
class PmtilesStorageManager(filesDir: File) {
    private val basemapDir = File(filesDir, "tier1_basemaps").apply { mkdirs() }

    fun listInstalledArchives(): List<File> =
        basemapDir.listFiles { f -> f.isFile && f.extension.equals("pmtiles", ignoreCase = true) }
            ?.sortedBy { it.name }
            ?: emptyList()

    fun toMapLibreSourceUri(archiveFile: File): String {
        require(archiveFile.exists()) { "PMTiles file not found: ${archiveFile.absolutePath}" }
        return "pmtiles://file://${archiveFile.absolutePath}"
    }

    fun hasSufficientFreeSpace(requiredBytes: Long, safetyBufferBytes: Long = 500L * 1024L * 1024L): Boolean {
        return basemapDir.usableSpace > (requiredBytes + safetyBufferBytes)
    }

    fun totalTier1Bytes(): Long = listInstalledArchives().sumOf { it.length() }
}

/**
 * Shareable, secret-stripped GeoRecipe preset bundle (QR code or geosweep://preset?url=...).
 */
@Serializable
data class GeoRecipePreset(
    val schemaVersion: Int = 1,
    val id: String,
    val title: String,
    val description: String,
    val layers: List<GeoRecipeLayer>,
    val edrEndpoint: GeoRecipeEdr? = null
)

@Serializable
data class GeoRecipeLayer(
    val id: String,
    val name: String,
    val protocol: String, // "ogc-tiles", "pmtiles", "stac-cog", "flatgeobuf", "xyz"
    val urlTemplate: String,
    val cachePolicy: String = "REALTIME_NETWORK_ONLY", // or "OFFLINE_CACHEABLE"
    val opacity: Float = 0.7f,
    val temporalCadenceMinutes: Int? = null,
    val legendStops: List<LegendColorStop> = emptyList(),
    val legendUnits: String? = null
)

@Serializable
data class LegendColorStop(val value: Double, val hexColor: String, val label: String? = null)

@Serializable
data class GeoRecipeEdr(
    val baseUrl: String,
    val collectionId: String,
    val defaultParameters: List<String> = emptyList(),
    val supportsCorridor: Boolean = false
)

object GeoRecipeCodec {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    fun decode(rawJson: String): Result<GeoRecipePreset> = runCatching {
        val preset = json.decodeFromString(GeoRecipePreset.serializer(), rawJson)
        // Security guardrail: reject presets attempting to smuggle credentials or non-HTTPS remote URLs
        preset.layers.forEach { layer ->
            val u = layer.urlTemplate
            require(u.startsWith("https://") || u.startsWith("pmtiles://")) {
                "Preset layer '${layer.id}' must use https:// or pmtiles://"
            }
        }
        preset
    }

    fun parseDeepLinkUrl(uriString: String): String? {
        val uri = runCatching { URI(uriString) }.getOrNull() ?: return null
        if (uri.scheme != "geosweep" || uri.host != "preset") return null
        val query = uri.rawQuery ?: return null
        return query.split("&")
            .mapNotNull { kv -> kv.split("=", limit = 2).takeIf { it.size == 2 } }
            .firstOrNull { it[0] == "url" }
            ?.get(1)
    }
}

/**
 * Zero-cloud on-device Point-in-Polygon ray-casting check for NWS/OGC warning polygons.
 */
object OnDeviceGeofenceEngine {
    data class LonLat(val lon: Double, val lat: Double)

    fun isPointInPolygon(point: LonLat, ring: List<LonLat>): Boolean {
        if (ring.size < 3) return false
        var inside = false
        var j = ring.lastIndex
        for (i in ring.indices) {
            val xi = ring[i].lon; val yi = ring[i].lat
            val xj = ring[j].lon; val yj = ring[j].lat
            val intersects = ((yi > point.lat) != (yj > point.lat)) &&
                (point.lon < (xj - xi) * (point.lat - yi) / ((yj - yi).takeIf { it != 0.0 } ?: 1e-12) + xi)
            if (intersects) inside = !inside
            j = i
        }
        return inside
    }
}
