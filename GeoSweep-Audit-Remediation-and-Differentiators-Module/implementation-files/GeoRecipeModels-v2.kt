package app.geosweep.data.recipe

import android.net.Uri
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * =============================================================================
 * Differentiator #4 + Operational Gap Fix (Legend Discovery): GeoRecipe Schema
 * =============================================================================
 * WHY THIS EXISTS:
 * 1. Typing OGC API URLs, tile matrix templates, opacities, and EDR collections
 *    on a phone keyboard is tedious. GeoRecipes let users share a complete layer
 *    stack via a single QR code or `geosweep://import?url=...` deep link.
 * 2. OGC API - Tiles `/collections` rarely embeds color-ramp legend metadata.
 *    Each `RecipeLayer` carries an optional `LegendConfig` (explicit color stops
 *    + units, OR a fallback `legendImageUrl` for WMS `GetLegendGraphic`).
 * 3. Security Guarantee: `GeoRecipeCodec.exportSanitizedJson()` strips common
 *    query-string credential keys (`api_key`, `token`, `key`, `auth`, etc.)
 *    so users never accidentally leak private server secrets when sharing.
 *
 * R8 / PROGUARD NOTE:
 * All models use `@Serializable` (Kotlinx Serialization compile-time codegen),
 * avoiding reflection stripping under `isMinifyEnabled = true`.
 * =============================================================================
 */
@Serializable
data class GeoRecipe(
    val schemaVersion: Int = 1,
    val id: String,
    val name: String,
    val description: String = "",
    val author: String = "",
    val license: String = "CC0-1.0",
    val layers: List<RecipeLayer> = emptyList(),
    val edrEndpoint: RecipeEdrConfig? = null
)

@Serializable
data class RecipeLayer(
    val id: String,
    val name: String,
    /** One of: "OGC_TILES", "PMTILES", "COG_TITILER", "GEOJSON", "WMS" */
    val protocol: String,
    /** Note: OGC API - Tiles MUST use `{z}/{y}/{x}` (WebMercatorQuad) ordering. */
    val urlTemplate: String,
    /** "REALTIME_NETWORK_ONLY" or "OFFLINE_CACHEABLE" */
    val cachePolicy: String = "REALTIME_NETWORK_ONLY",
    /** Cadence in minutes for 6-hour temporal playback (null = static layer). */
    val temporalCadenceMinutes: Int? = null,
    val opacity: Float = 0.75f,
    val legend: LegendConfig? = null,
    val attribution: String = ""
)

@Serializable
data class LegendConfig(
    val units: String,
    val stops: List<ColorStop> = emptyList(),
    /** Optional fallback image URL (e.g. WMS GetLegendGraphic). */
    val legendImageUrl: String? = null
)

@Serializable
data class ColorStop(
    val value: Double,
    val hexColor: String,
    val label: String
)

@Serializable
data class RecipeEdrConfig(
    val baseUrl: String,
    val collectionId: String,
    val defaultParameters: List<String> = emptyList(),
    val defaultVerticalLevelZ: String? = null
)

object GeoRecipeCodec {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * Exports a GeoRecipe to JSON after stripping any accidental secret query
     * parameters from layer URLs and EDR base URLs.
     */
    fun exportSanitizedJson(recipe: GeoRecipe): String {
        val cleaned = recipe.copy(
            layers = recipe.layers.map { it.copy(urlTemplate = stripSecretsFromUrl(it.urlTemplate)) },
            edrEndpoint = recipe.edrEndpoint?.copy(baseUrl = stripSecretsFromUrl(recipe.edrEndpoint.baseUrl))
        )
        return json.encodeToString(cleaned)
    }

    fun decodeFromJson(rawJson: String): GeoRecipe = json.decodeFromString(rawJson)

    /**
     * Extracts the remote preset JSON URL from `geosweep://import?url=...`.
     * Agents: Register an `<intent-filter>` for scheme="geosweep", host="import"
     * in AndroidManifest.xml on MainActivity.
     */
    fun parseImportDeepLink(uri: Uri): String? {
        if (uri.scheme == "geosweep" && uri.host == "import") {
            return uri.getQueryParameter("url")
        }
        return null
    }

    internal fun stripSecretsFromUrl(url: String): String {
        val secretKeys = setOf("api_key", "apikey", "token", "access_token", "key", "auth", "secret")
        val qIdx = url.indexOf('?')
        if (qIdx == -1) return url
        val base = url.substring(0, qIdx)
        val kept = url.substring(qIdx + 1)
            .split('&')
            .filter { pair ->
                val k = pair.substringBefore('=').lowercase()
                k.isNotEmpty() && k !in secretKeys
            }
        return if (kept.isEmpty()) base else "$base?${kept.joinToString("&")}"
    }
}
