package app.geosweep.data.recipe

import android.net.Uri
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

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
    val protocol: String,
    val urlTemplate: String,
    val cachePolicy: String = "REALTIME_NETWORK_ONLY",
    val temporalCadenceMinutes: Int? = null,
    val opacity: Float = 0.75f,
    val legend: LegendConfig? = null,
    val attribution: String = ""
)

@Serializable
data class LegendConfig(
    val units: String,
    val stops: List<ColorStop> = emptyList(),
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

    fun exportSanitizedJson(recipe: GeoRecipe): String {
        val cleaned = recipe.copy(
            layers = recipe.layers.map { it.copy(urlTemplate = stripSecretsFromUrl(it.urlTemplate)) },
            edrEndpoint = recipe.edrEndpoint?.copy(baseUrl = stripSecretsFromUrl(recipe.edrEndpoint.baseUrl))
        )
        return json.encodeToString(cleaned)
    }

    fun parseImportDeepLink(uri: Uri): String? {
        if (uri.scheme == "geosweep" && uri.host == "import") {
            return uri.getQueryParameter("url")
        }
        return null
    }

    private fun stripSecretsFromUrl(url: String): String {
        val secretKeys = setOf("api_key", "apikey", "token", "access_token", "key", "auth")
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
