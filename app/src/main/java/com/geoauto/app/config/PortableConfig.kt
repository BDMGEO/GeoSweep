package com.geoauto.app.config

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

enum class UnitPreference {
    METRIC,
    IMPERIAL
}

data class PortableOgcEndpoint(
    val name: String,
    val url: String,
    val collectionId: String? = null
)

data class PortableLayerPreset(
    val name: String,
    val enabled: Boolean,
    val opacity: Float
)

data class PortableConfig(
    val endpoints: List<PortableOgcEndpoint>,
    val layerPresets: List<PortableLayerPreset>,
    val unitPreference: UnitPreference
)

/**
 * Serializes only portable, non-secret settings. Credentials and URL query strings are
 * intentionally unsupported so exported files can be moved between devices safely.
 */
object PortableConfigCodec {
    private const val SCHEMA_VERSION = 1

    fun encode(config: PortableConfig): String {
        validate(config)
        val endpoints = JSONArray()
        config.endpoints.forEach { endpoint ->
            endpoints.put(JSONObject().apply {
                put("name", endpoint.name)
                put("url", endpoint.url)
                endpoint.collectionId?.let { put("collectionId", it) }
            })
        }
        val presets = JSONArray()
        config.layerPresets.forEach { preset ->
            presets.put(JSONObject().apply {
                put("name", preset.name)
                put("enabled", preset.enabled)
                put("opacity", preset.opacity.toDouble())
            })
        }
        return JSONObject().apply {
            put("schemaVersion", SCHEMA_VERSION)
            put("endpoints", endpoints)
            put("layerPresets", presets)
            put("unitPreference", config.unitPreference.name)
        }.toString()
    }

    fun decode(json: String): PortableConfig {
        val root = JSONObject(json)
        require(root.keys().asSequence().toSet() == setOf(
            "schemaVersion", "endpoints", "layerPresets", "unitPreference"
        )) { "Unsupported portable configuration fields" }
        require(root.getInt("schemaVersion") == SCHEMA_VERSION) {
            "Unsupported portable configuration version"
        }
        val endpoints = root.getJSONArray("endpoints").let { array ->
            (0 until array.length()).map { index ->
                val endpoint = array.getJSONObject(index)
                require(endpoint.keys().asSequence().all {
                    it == "name" || it == "url" || it == "collectionId"
                }) { "Unsupported endpoint fields" }
                PortableOgcEndpoint(
                    name = endpoint.getString("name"),
                    url = endpoint.getString("url"),
                    collectionId = endpoint.optString("collectionId").takeIf { it.isNotBlank() }
                )
            }
        }
        val presets = root.getJSONArray("layerPresets").let { array ->
            (0 until array.length()).map { index ->
                val preset = array.getJSONObject(index)
                require(preset.keys().asSequence().toSet() == setOf("name", "enabled", "opacity")) {
                    "Unsupported layer preset fields"
                }
                val opacity = preset.getDouble("opacity")
                require(opacity.isFinite() && opacity in 0.0..1.0) {
                    "Layer opacity must be between 0 and 1"
                }
                PortableLayerPreset(
                    name = preset.getString("name"),
                    enabled = preset.getBoolean("enabled"),
                    opacity = opacity.toFloat()
                )
            }
        }
        val config = PortableConfig(
            endpoints = endpoints,
            layerPresets = presets,
            unitPreference = UnitPreference.valueOf(root.getString("unitPreference"))
        )
        validate(config)
        return config
    }

    private fun validate(config: PortableConfig) {
        config.endpoints.forEach { endpoint ->
            require(endpoint.name.isNotBlank()) { "Endpoint name cannot be blank" }
            val uri = runCatching { URI(endpoint.url) }.getOrNull()
            require(
                uri != null &&
                    (uri.scheme.equals("https", ignoreCase = true) ||
                        uri.scheme.equals("http", ignoreCase = true)) &&
                    !uri.host.isNullOrBlank() &&
                    uri.rawUserInfo == null &&
                    uri.rawQuery == null &&
                    uri.rawFragment == null
            ) { "Endpoint URL must be an HTTP(S) URL without credentials or query parameters" }
            require(endpoint.collectionId == null || endpoint.collectionId.isNotBlank()) {
                "Collection ID cannot be blank"
            }
        }
        config.layerPresets.forEach { preset ->
            require(preset.name.isNotBlank()) { "Layer preset name cannot be blank" }
            require(preset.opacity.isFinite() && preset.opacity in 0f..1f) {
                "Layer opacity must be between 0 and 1"
            }
        }
    }
}
