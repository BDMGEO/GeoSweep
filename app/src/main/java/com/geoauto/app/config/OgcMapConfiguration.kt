package com.geoauto.app.config

import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import com.geoauto.app.offline.VectorStyleLayerType
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

data class OgcMapConfiguration(val endpoint: String, val layers: List<MapLayerConfig>)

/** Strict codec for the applied OGC configuration. Callers persist its result encrypted. */
object OgcMapConfigurationCodec {
    private const val VERSION = 1

    fun encode(config: OgcMapConfiguration): String {
        validateEndpoint(config.endpoint)
        val layers = JSONArray()
        config.layers.forEach { layer ->
            require(!containsInlineSecret(layer.urlTemplate)) {
                "Tile credentials must be stored with the secure credential manager."
            }
            layers.put(JSONObject().apply {
                put("id", layer.id)
                put("name", layer.name)
                put("urlTemplate", layer.urlTemplate)
                put("type", layer.type.name)
                put("sourceLayer", layer.sourceLayer ?: JSONObject.NULL)
                put("cachePolicy", layer.cachePolicy.name)
                put("minZoom", layer.minZoom)
                put("maxZoom", layer.maxZoom)
                put("opacity", layer.opacity.toDouble())
                put("enabled", layer.enabled)
                put("vectorStyleLayerType", layer.vectorStyleLayerType.name)
            })
        }
        return JSONObject().put("version", VERSION)
            .put("endpoint", config.endpoint).put("layers", layers).toString()
    }

    fun decode(json: String): OgcMapConfiguration {
        val root = JSONObject(json)
        require(root.keys().asSequence().toSet() == setOf("version", "endpoint", "layers"))
        require(root.getInt("version") == VERSION) { "Unsupported OGC configuration version." }
        val layers = root.getJSONArray("layers").let { array ->
            (0 until array.length()).map { index ->
                val item = array.getJSONObject(index)
                require(item.keys().asSequence().toSet() == setOf(
                    "id", "name", "urlTemplate", "type", "sourceLayer", "cachePolicy",
                    "minZoom", "maxZoom", "opacity", "enabled", "vectorStyleLayerType"
                )) { "Unsupported OGC layer configuration fields." }
                val opacity = item.getDouble("opacity")
                require(opacity.isFinite() && opacity in 0.0..1.0)
                val template = item.getString("urlTemplate")
                require(!containsInlineSecret(template)) {
                    "Tile credentials must be stored with the secure credential manager."
                }
                MapLayerConfig(
                    id = item.getString("id"), name = item.getString("name"),
                    urlTemplate = template, type = MapLayerType.valueOf(item.getString("type")),
                    sourceLayer = if (item.isNull("sourceLayer")) null else item.getString("sourceLayer"),
                    cachePolicy = CachePolicy.valueOf(item.getString("cachePolicy")),
                    minZoom = item.getDouble("minZoom"), maxZoom = item.getDouble("maxZoom"),
                    opacity = opacity.toFloat(), enabled = item.getBoolean("enabled"),
                    vectorStyleLayerType = VectorStyleLayerType.valueOf(
                        item.getString("vectorStyleLayerType")
                    )
                )
            }
        }
        val endpoint = root.getString("endpoint")
        validateEndpoint(endpoint)
        return OgcMapConfiguration(endpoint, layers)
    }

    private fun validateEndpoint(endpoint: String) {
        val uri = runCatching { URI(endpoint) }.getOrNull()
        require(uri != null && (uri.scheme.equals("http", true) || uri.scheme.equals("https", true)) &&
            !uri.host.isNullOrBlank() && uri.rawUserInfo == null && uri.rawQuery == null &&
            uri.rawFragment == null) { "OGC endpoint must be HTTP(S) without credentials or query parameters." }
    }

    private fun containsInlineSecret(url: String): Boolean =
        Regex("(?i)(?:[?&]|%3f|%26)(?:token|access[_-]?token|auth[_-]?token|id[_-]?token|api[_-]?key|apikey|x[-_]?api[-_]?key|password|secret|client[_-]?secret|credential|authorization|bearer|jwt|session[_-]?id|ocp-apim-subscription-key)(?:=|%3d)")
            .containsMatchIn(url)
}
