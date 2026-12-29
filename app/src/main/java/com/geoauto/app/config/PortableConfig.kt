package com.geoauto.app.config

import com.geoauto.app.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.Locale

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
    const val MAX_JSON_LENGTH = 64 * 1024
    const val MAX_ENDPOINTS = 16
    const val MAX_LAYER_PRESETS = 100
    const val MAX_NAME_LENGTH = 128
    private const val MAX_URL_LENGTH = 2_048

    fun encode(
        config: PortableConfig,
        confirmedOpaquePathUrls: Set<String> = emptySet()
    ): String {
        validate(config, requireOpaquePathReview = true, confirmedOpaquePathUrls = confirmedOpaquePathUrls)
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
        require(json.length <= MAX_JSON_LENGTH) {
            "Portable configuration exceeds maximum allowed size"
        }
        val root = JSONObject(json)
        require(root.keys().asSequence().toSet() == setOf(
            "schemaVersion", "endpoints", "layerPresets", "unitPreference"
        )) { "Unsupported portable configuration fields" }
        require(root.getInt("schemaVersion") == SCHEMA_VERSION) {
            "Unsupported portable configuration version"
        }
        val endpoints = root.getJSONArray("endpoints").let { array ->
            require(array.length() <= MAX_ENDPOINTS) {
                "Portable configuration exceeds maximum endpoint count"
            }
            (0 until array.length()).map { index ->
                val endpoint = array.getJSONObject(index)
                require(endpoint.keys().asSequence().all {
                    it == "name" || it == "url" || it == "collectionId"
                }) { "Unsupported endpoint fields" }
                PortableOgcEndpoint(
                    name = endpoint.getString("name"),
                    url = endpoint.getString("url"),
                    collectionId = if (endpoint.isNull("collectionId")) {
                        null
                    } else {
                        endpoint.optString("collectionId").takeIf { it.isNotBlank() }
                    }
                )
            }
        }
        val presets = root.getJSONArray("layerPresets").let { array ->
            require(array.length() <= MAX_LAYER_PRESETS) {
                "Portable configuration exceeds maximum layer preset count"
            }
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
        val rawUnit = root.getString("unitPreference")
        val unitPreference = UnitPreference.entries.firstOrNull { it.name == rawUnit }
            ?: throw IllegalArgumentException("Unsupported unit preference: $rawUnit")
        val config = PortableConfig(
            endpoints = endpoints,
            layerPresets = presets,
            unitPreference = unitPreference
        )
        validate(config, requireOpaquePathReview = false)
        return config
    }

    /** Returns whether a URL path contains a long opaque segment that needs user review. */
    fun requiresPathConfirmation(url: String): Boolean {
        val path = runCatching { URI(url).path }.getOrNull() ?: return false
        return path.split('/').any { segment ->
            segment.length >= MIN_OPAQUE_PATH_SEGMENT_LENGTH &&
                segment.all { it.isLetterOrDigit() || it == '-' || it == '_' || it == '.' || it == '~' } &&
                segment.any(Char::isDigit) &&
                segment.any(Char::isLetter)
        }
    }

    private fun validate(
        config: PortableConfig,
        requireOpaquePathReview: Boolean,
        confirmedOpaquePathUrls: Set<String> = emptySet()
    ) {
        require(config.endpoints.size <= MAX_ENDPOINTS) {
            "Portable configuration exceeds maximum endpoint count"
        }
        require(config.layerPresets.size <= MAX_LAYER_PRESETS) {
            "Portable configuration exceeds maximum layer preset count"
        }
        config.endpoints.forEach { endpoint ->
            require(endpoint.name.isNotBlank() && endpoint.name.length <= MAX_NAME_LENGTH) {
                "Endpoint name must be non-blank and at most $MAX_NAME_LENGTH characters"
            }
            require(endpoint.url.length <= MAX_URL_LENGTH) {
                "Endpoint URL exceeds maximum allowed length"
            }
            val uri = runCatching { URI(endpoint.url) }.getOrNull()
            val isHttps = uri != null && uri.scheme.equals("https", ignoreCase = true)
            val isLoopbackHttp = uri != null &&
                uri.scheme.equals("http", ignoreCase = true) &&
                isLoopbackHost(uri.host)
            require(
                uri != null &&
                    (isHttps || isLoopbackHttp) &&
                    !uri.host.isNullOrBlank() &&
                    uri.rawUserInfo == null &&
                    uri.rawQuery == null &&
                    uri.rawFragment == null
            ) { "Endpoint URL must use HTTPS (or loopback HTTP) without credentials or query parameters" }
            require(uri.path.orEmpty().let { path ->
                !SENSITIVE_PATH_MARKER_REGEX.containsMatchIn(path) &&
                    !SENSITIVE_ENCODED_QUERY_REGEX.containsMatchIn(path)
            }) { "Endpoint URL path must not contain credential fields" }
            require(
                endpoint.collectionId == null ||
                    (endpoint.collectionId.isNotBlank() && endpoint.collectionId.length <= MAX_NAME_LENGTH)
            ) {
                "Collection ID must be non-blank and at most $MAX_NAME_LENGTH characters"
            }
            require(!requireOpaquePathReview || !requiresPathConfirmation(endpoint.url) || endpoint.url in confirmedOpaquePathUrls) {
                "Endpoint URL path requires explicit review before export"
            }
        }
        config.layerPresets.forEach { preset ->
            require(preset.name.isNotBlank() && preset.name.length <= MAX_NAME_LENGTH) {
                "Layer preset name must be non-blank and at most $MAX_NAME_LENGTH characters"
            }
            require(preset.opacity.isFinite() && preset.opacity in 0f..1f) {
                "Layer opacity must be between 0 and 1"
            }
        }
    }

    internal fun isLoopbackHost(host: String?, isDebugBuild: Boolean = BuildConfig.DEBUG): Boolean {
        if (host.isNullOrBlank()) return false
        val normalized = host.trim().trimStart('[').trimEnd(']').lowercase(Locale.ROOT)
        return normalized == "127.0.0.1" ||
            normalized == "localhost" ||
            normalized == "::1" ||
            (isDebugBuild && normalized == "10.0.2.2")
    }

    private val SENSITIVE_PATH_MARKER_REGEX = Regex(
        "(?i)(?:^|[/;])(?:access[_-]?token|auth[_-]?token|id[_-]?token|x[-_]?api[-_]?key|api[_-]?key|apikey|auth(?:orization)?|bearer|client[_-]?secret|credential|password|passwd|secret|session[_-]?id|signature|sig)(?:[/=;]|$)"
    )
    private val SENSITIVE_ENCODED_QUERY_REGEX = Regex(
        "(?i)[?&](?:token|access_token|api[_-]?key|key|auth|secret|signature|sig|password|credential)="
    )
    private const val MIN_OPAQUE_PATH_SEGMENT_LENGTH = 24
}
