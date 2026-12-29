package com.geoauto.app.ui

import com.geoauto.app.config.OgcMapConfiguration
import com.geoauto.app.config.OgcMapConfigurationPersistence
import com.geoauto.app.config.PortableConfig
import com.geoauto.app.data.LiveGeoRepository
import com.geoauto.app.offline.MapLayerConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

internal fun persistAndApplyLayers(
    endpoint: String,
    layers: List<MapLayerConfig>,
    scope: CoroutineScope,
    store: OgcMapConfigurationPersistence,
) {
    LiveGeoRepository.configureOgcLayers(endpoint, layers)
    scope.launch {
        withContext(Dispatchers.IO) {
            store.save(OgcMapConfiguration(endpoint, layers))
        }
    }
}

internal fun applyImportedPortableConfig(
    imported: PortableConfig,
    currentLayers: List<MapLayerConfig>,
    scope: CoroutineScope,
    store: OgcMapConfigurationPersistence,
) {
    val primaryEndpoint = imported.endpoints.firstOrNull() ?: return
    val validatedUrl = validateEndpoint(primaryEndpoint.url) ?: return

    val presetByName = imported.layerPresets.associateBy { it.name.trim().lowercase(Locale.ROOT) }
    val updatedLayers = currentLayers.map { layer ->
        val matched = presetByName[layer.name.trim().lowercase(Locale.ROOT)]
        if (matched != null) {
            layer.copy(
                enabled = matched.enabled,
                opacity = matched.opacity.coerceIn(0f, 1f),
            )
        } else {
            layer
        }
    }

    persistAndApplyLayers(validatedUrl, updatedLayers, scope, store)
}
