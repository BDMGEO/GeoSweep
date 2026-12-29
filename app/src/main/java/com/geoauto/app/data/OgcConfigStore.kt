package com.geoauto.app.data

import com.geoauto.app.offline.MapLayerConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Immutable snapshot of user-configured OGC tile layers and EDR identify endpoint settings.
 */
data class OgcConfig(
    val ogcTileTemplateUrl: String = DEFAULT_OGC_TILE_TEMPLATE_URL,
    val ogcBaseUrl: String = DEFAULT_OGC_BASE_URL,
    val ogcLayers: List<MapLayerConfig> = emptyList(),
    val edrBaseUrl: String = DEFAULT_EDR_BASE_URL,
    val edrCollectionId: String = DEFAULT_EDR_COLLECTION_ID,
)

/**
 * Narrow store owning only OGC layer and EDR endpoint configuration state.
 * Completely independent of Android context, location sensors, and networking.
 */
class OgcConfigStore(initialConfig: OgcConfig = OgcConfig()) {
    private val _state = MutableStateFlow(initialConfig)
    val state: StateFlow<OgcConfig> = _state.asStateFlow()

    fun configureEdrEndpoint(baseUrl: String, collectionId: String) {
        require(baseUrl.isNotBlank()) { "EDR base URL cannot be blank" }
        require(collectionId.isNotBlank()) { "EDR collection ID cannot be blank" }
        _state.update { current ->
            current.copy(
                edrBaseUrl = baseUrl.trim(),
                edrCollectionId = collectionId.trim(),
            )
        }
    }

    fun configureOgcLayers(endpoint: String, layers: List<MapLayerConfig>) {
        require(endpoint.isNotBlank()) { "OGC endpoint cannot be blank" }
        _state.update { current ->
            current.copy(
                ogcBaseUrl = endpoint,
                ogcLayers = layers.toList(),
            )
        }
    }

    internal fun reset() {
        _state.value = OgcConfig()
    }
}
