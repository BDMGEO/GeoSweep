package com.geoauto.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.geoauto.app.catalog.CatalogLayerMapper
import com.geoauto.app.catalog.CatalogLoadResult
import com.geoauto.app.catalog.CatalogRepository
import com.geoauto.app.catalog.CatalogSource
import com.geoauto.app.data.OgcCoordinateFormatter
import com.geoauto.app.data.network.AndroidKeystoreOgcCredentialProvider
import com.geoauto.app.data.network.OgcCollection
import com.geoauto.app.data.network.OgcEndpointDiscoveryClient
import com.geoauto.app.data.network.SatcorpsDataFreshnessClient
import com.geoauto.app.data.network.formatSatcorpsTileTime
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import com.geoauto.app.offline.VectorStyleLayerType
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

/**
 * Standalone OGC endpoint discovery and layer configuration sheet.
 *
 * The parent owns persistence and map application: use [onApply] to receive the edited
 * endpoint and ordered layer list. Credential values are written directly to the Keystore-backed
 * provider and are cleared from the form after saving.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OgcLayerManagerSheet(
    initialEndpoint: String,
    initialLayers: List<MapLayerConfig>,
    onApply: suspend (endpoint: String, layers: List<MapLayerConfig>) -> Unit,
    onDismiss: () -> Unit,
    credentialProvider: AndroidKeystoreOgcCredentialProvider? = null,
    freshnessClient: SatcorpsDataFreshnessClient,
    discoveryClientFactory: (String) -> OgcEndpointDiscoveryClient = { endpoint ->
        OgcEndpointDiscoveryClient(baseUrl = endpoint)
    },
    catalogRepository: CatalogRepository? = null
) {
    var endpoint by remember(initialEndpoint) { mutableStateOf(initialEndpoint) }
    val layers = remember(initialLayers) { mutableStateListOf(*initialLayers.toTypedArray()) }
    var collections by remember { mutableStateOf<List<OgcCollection>>(emptyList()) }
    var selectedCollection by remember { mutableStateOf<OgcCollection?>(null) }
    var discoveryError by remember { mutableStateOf<String?>(null) }
    var isDiscovering by remember { mutableStateOf(false) }
    var layerName by remember { mutableStateOf("") }
    var tileTemplate by remember { mutableStateOf("") }
    var layerType by remember { mutableStateOf(MapLayerType.RASTER) }
    var sourceLayer by remember { mutableStateOf("") }
    var cachePolicy by remember { mutableStateOf(CachePolicy.OFFLINE_CACHEABLE) }
    var satcorpsTime by remember { mutableStateOf("") }
    var satcorpsTimeEdited by remember { mutableStateOf(false) }
    var satcorpsError by remember { mutableStateOf<String?>(null) }
    var satcorpsFreshnessMessage by remember { mutableStateOf("Checking latest available data time…") }
    var isRefreshingSatcorpsTime by remember { mutableStateOf(false) }
    var configurationError by remember { mutableStateOf<String?>(null) }
    var isApplyingConfiguration by remember { mutableStateOf(false) }
    var credentialValue by remember { mutableStateOf("") }
    var credentialMode by remember { mutableStateOf(CredentialMode.BEARER) }
    var credentialStatus by remember { mutableStateOf<String?>(null) }
    val credentialOrigin = credentialOriginForEndpoint(endpoint)
    var hasStoredCredential by remember(credentialOrigin) { mutableStateOf(false) }
    var catalogResult by remember { mutableStateOf<CatalogLoadResult?>(null) }
    var catalogError by remember { mutableStateOf<String?>(null) }
    var isLoadingCatalog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    suspend fun refreshCatalog() {
        val repository = catalogRepository ?: return
        isLoadingCatalog = true
        catalogError = null
        try {
            catalogResult = withContext(Dispatchers.IO) {
                repository.resolveCatalog()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            catalogError = error.message ?: "Could not load catalog presets."
        } finally {
            isLoadingCatalog = false
        }
    }

    suspend fun refreshSatcorpsLatestTime(forceUpdate: Boolean = false) {
        isRefreshingSatcorpsTime = true
        try {
            freshnessClient.fetchLatestDataTime().fold(
                onSuccess = { instant ->
                    val latestTime = formatSatcorpsTileTime(instant)
                    if (forceUpdate || !satcorpsTimeEdited) {
                        satcorpsTime = latestTime
                        satcorpsTimeEdited = false
                    }
                    satcorpsFreshnessMessage = "Latest available: $latestTime UTC"
                },
                onFailure = { error ->
                    satcorpsFreshnessMessage =
                        "Could not fetch latest time: ${error.message ?: "request failed"}. Enter a time manually."
                }
            )
        } finally {
            isRefreshingSatcorpsTime = false
        }
    }

    LaunchedEffect(credentialProvider, credentialOrigin) {
        hasStoredCredential = credentialOrigin?.let { origin ->
            credentialProvider?.hasCredentials(origin) == true
        } ?: false
    }

    LaunchedEffect(freshnessClient) {
        refreshSatcorpsLatestTime()
    }

    LaunchedEffect(catalogRepository) {
        refreshCatalog()
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("OGC endpoints and layers")
            OutlinedTextField(
                value = endpoint,
                onValueChange = {
                    endpoint = it
                    collections = emptyList()
                    selectedCollection = null
                    discoveryError = null
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("OGC API base URL") },
                singleLine = true,
                supportingText = { Text("HTTPS recommended; credentials are supplied separately.") }
            )
            if (credentialProvider != null) {
                Text("Secure credentials")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = credentialMode == CredentialMode.BEARER,
                        onClick = { credentialMode = CredentialMode.BEARER }
                    )
                    Text("Bearer token")
                    Spacer(Modifier.width(8.dp))
                    RadioButton(
                        selected = credentialMode == CredentialMode.API_KEY,
                        onClick = { credentialMode = CredentialMode.API_KEY }
                    )
                    Text("API key")
                }
                OutlinedTextField(
                    value = credentialValue,
                    onValueChange = { credentialValue = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (credentialMode == CredentialMode.BEARER) "Bearer token" else "API key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    supportingText = {
                        Text(
                            credentialOrigin?.let { "Stored encrypted for $it" }
                                ?: "Credentials require an HTTPS endpoint."
                        )
                    }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            val origin = credentialOrigin
                            if (origin == null) {
                                credentialStatus = "Enter a valid HTTPS endpoint first."
                            } else {
                                try {
                                    if (credentialMode == CredentialMode.BEARER) {
                                        credentialProvider.storeBearerToken(origin, credentialValue)
                                    } else {
                                        credentialProvider.storeApiKey(origin, credentialValue)
                                    }
                                    credentialValue = ""
                                    hasStoredCredential = true
                                    credentialStatus = "Credential stored securely."
                                } catch (error: IllegalArgumentException) {
                                    credentialStatus = error.message ?: "Credential is invalid."
                                } catch (_: IllegalStateException) {
                                    credentialStatus = "Could not store the credential securely."
                                }
                            }
                        },
                        enabled = credentialOrigin != null && credentialValue.isNotBlank()
                    ) {
                        Text("Store")
                    }
                    TextButton(
                        onClick = {
                            val origin = credentialOrigin
                            if (origin != null) {
                                try {
                                    val removed = credentialProvider.removeCredentials(origin)
                                    hasStoredCredential = false
                                    credentialValue = ""
                                    credentialStatus = if (removed) {
                                        "Stored credential removed."
                                    } else {
                                        "No stored credential for this origin."
                                    }
                                } catch (_: IllegalArgumentException) {
                                    credentialStatus = "Enter a valid HTTPS endpoint first."
                                } catch (_: IllegalStateException) {
                                    credentialStatus = "Could not remove the stored credential."
                                }
                            }
                        },
                        enabled = hasStoredCredential && credentialOrigin != null
                    ) {
                        Text("Remove")
                    }
                }
                credentialStatus?.let { Text(it) }
            }
            Button(
                onClick = {
                    val safeEndpoint = validateEndpoint(endpoint)
                    if (safeEndpoint == null) {
                        discoveryError = "Enter an absolute HTTP(S) base URL without user info or query parameters."
                    } else {
                        isDiscovering = true
                        discoveryError = null
                        scope.launch {
                            val result = try {
                                discoveryClientFactory(safeEndpoint).discoverCollections()
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                Result.failure(error)
                            }
                            result.fold(
                                onSuccess = {
                                    collections = it
                                    selectedCollection = null
                                    if (it.isEmpty()) discoveryError = "No collections were returned."
                                },
                                onFailure = {
                                    discoveryError = it.message ?: "Collection discovery failed."
                                }
                            )
                            isDiscovering = false
                        }
                    }
                },
                enabled = !isDiscovering
            ) {
                Text(if (isDiscovering) "Discovering…" else "Discover collections")
            }
            discoveryError?.let { Text(it) }

            Text("SatCORPS cloud product")
            OutlinedTextField(
                value = satcorpsTime,
                onValueChange = {
                    satcorpsTime = it
                    satcorpsTimeEdited = true
                    satcorpsError = null
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("UTC time (YYYY-MM-DDTHH:mm)") },
                supportingText = {
                    Text("NASA SatCORPS cloud effective particle size")
                },
                singleLine = true
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    satcorpsFreshnessMessage,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        scope.launch { refreshSatcorpsLatestTime(forceUpdate = true) }
                    },
                    enabled = !isRefreshingSatcorpsTime
                ) {
                    Text(if (isRefreshingSatcorpsTime) "Checking…" else "Refresh latest")
                }
            }
            Button(
                onClick = {
                    satcorpsError = runCatching {
                        layers.add(createSatcorpsCloudParticleSizeLayer(layers, satcorpsTime))
                        null
                    }.getOrElse { it.message ?: "Invalid SatCORPS time." }
                }
            ) {
                Text("Add cloud effective particle size")
            }
            satcorpsError?.let { Text(it) }

            if (catalogRepository != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Catalog presets",
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { scope.launch { refreshCatalog() } },
                        enabled = !isLoadingCatalog
                    ) {
                        Text(if (isLoadingCatalog) "Refreshing…" else "Refresh catalog")
                    }
                }
                catalogError?.let { Text(it) }
                catalogResult?.let { resolved ->
                    Text(
                        "Catalog ${resolved.catalog.catalogVersion} · " +
                            "${catalogSourceLabel(resolved.source)} (${resolved.diagnosticCode})"
                    )
                    resolved.catalog.layers.forEach { catalogLayer ->
                        val previewPreset = CatalogLayerMapper.toMapLayerConfig(catalogLayer, layers)
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(catalogLayer.title)
                                    Text(catalogLayer.attribution)
                                    if (previewPreset == null) {
                                        Text("XYZ temporal (use playback selector)")
                                    }
                                }
                                if (previewPreset != null) {
                                    TextButton(
                                        onClick = {
                                            CatalogLayerMapper.toMapLayerConfig(catalogLayer, layers)
                                                ?.let(layers::add)
                                        }
                                    ) {
                                        Text("Add preset")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            collections.forEach { collection ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            selectedCollection = collection
                            layerName = collection.title ?: collection.id
                            tileTemplate = inferTileTemplate(collection, endpoint).orEmpty()
                            configurationError = null
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selectedCollection?.id == collection.id,
                            onClick = {
                                selectedCollection = collection
                                layerName = collection.title ?: collection.id
                                tileTemplate = inferTileTemplate(collection, endpoint).orEmpty()
                                configurationError = null
                            }
                        )
                        Column {
                            Text(collection.title ?: collection.id)
                            if (collection.title != null) Text(collection.id)
                            collection.description?.let { Text(it) }
                        }
                    }
                }
            }

            if (selectedCollection != null) {
                Text("Configure selected collection")
                OutlinedTextField(
                    value = layerName,
                    onValueChange = { layerName = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Layer name") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = tileTemplate,
                    onValueChange = { tileTemplate = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Tile URL template") },
                    supportingText = { Text("OGC order: {z}/{y}/{x} (row before column).") },
                    singleLine = true
                )
                LayerTypeChoice(
                    selected = layerType == MapLayerType.RASTER,
                    label = "Raster",
                    onClick = { layerType = MapLayerType.RASTER }
                )
                LayerTypeChoice(
                    selected = layerType == MapLayerType.VECTOR,
                    label = "Vector",
                    onClick = { layerType = MapLayerType.VECTOR }
                )
                if (layerType == MapLayerType.VECTOR) {
                    OutlinedTextField(
                        value = sourceLayer,
                        onValueChange = { sourceLayer = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Vector source-layer") },
                        singleLine = true
                    )
                }
                LayerTypeChoice(
                    selected = cachePolicy == CachePolicy.OFFLINE_CACHEABLE,
                    label = "Offline cacheable",
                    onClick = { cachePolicy = CachePolicy.OFFLINE_CACHEABLE }
                )
                LayerTypeChoice(
                    selected = cachePolicy == CachePolicy.REALTIME_NETWORK_ONLY,
                    label = "Real-time network only",
                    onClick = { cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY }
                )
                configurationError?.let { Text(it) }
                Button(
                    onClick = {
                        val collection = selectedCollection ?: return@Button
                        configurationError = runCatching {
                            val template = normalizeTileTemplate(tileTemplate)
                            val id = uniqueLayerId(collection.id, layers)
                            val config = MapLayerConfig(
                                id = id,
                                name = layerName.trim(),
                                urlTemplate = template,
                                type = layerType,
                                sourceLayer = if (layerType == MapLayerType.VECTOR) sourceLayer.trim() else null,
                                cachePolicy = cachePolicy,
                                vectorStyleLayerType = VectorStyleLayerType.LINE
                            )
                            layers.add(config)
                            selectedCollection = null
                            null
                        }.getOrElse { it.message ?: "Invalid layer configuration." }
                    }
                ) {
                    Text("Add layer")
                }
            }

            Text("Configured layers")
            if (layers.isEmpty()) Text("No layers configured.")
            layers.forEachIndexed { index, layer ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = layer.enabled,
                                onCheckedChange = { enabled ->
                                    layers[index] = layer.copy(enabled = enabled)
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(layer.name)
                                Text(layer.urlTemplate)
                            }
                            TextButton(
                                onClick = {
                                    if (index > 0) {
                                        val item = layers.removeAt(index)
                                        layers.add(index - 1, item)
                                    }
                                },
                                enabled = index > 0
                            ) { Text("Up") }
                            TextButton(
                                onClick = {
                                    if (index < layers.lastIndex) {
                                        val item = layers.removeAt(index)
                                        layers.add(index + 1, item)
                                    }
                                },
                                enabled = index < layers.lastIndex
                            ) { Text("Down") }
                            TextButton(onClick = { layers.removeAt(index) }) { Text("Remove") }
                        }
                        Text("Opacity: ${(layer.opacity * 100).toInt()}%")
                        Slider(
                            value = layer.opacity,
                            onValueChange = { opacity -> layers[index] = layer.copy(opacity = opacity) },
                            valueRange = 0f..1f
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Button(
                    onClick = {
                        val safeEndpoint = validateEndpoint(endpoint)
                        if (safeEndpoint == null) {
                            discoveryError = "Enter an absolute HTTP(S) base URL without user info or query parameters."
                        } else {
                            scope.launch {
                                isApplyingConfiguration = true
                                try {
                                    onApply(safeEndpoint, layers.toList())
                                    onDismiss()
                                } catch (error: Exception) {
                                    configurationError = error.message ?: "Configuration could not be saved."
                                } finally {
                                    isApplyingConfiguration = false
                                }
                            }
                        }
                    },
                    enabled = validateEndpoint(endpoint) != null && !isApplyingConfiguration
                ) {
                    Text(if (isApplyingConfiguration) "Saving…" else "Apply")
                }
            }
        }
    }
}

@Composable
private fun LayerTypeChoice(selected: Boolean, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label)
    }
}

internal fun validateEndpoint(value: String): String? {
    val url = value.trim().toHttpUrlOrNull() ?: return null
    if (url.scheme != "https" && url.scheme != "http") return null
    if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
    if (url.query != null || url.fragment != null) return null
    return url.toString().trimEnd('/')
}

internal fun credentialOriginForEndpoint(value: String): String? {
    val endpoint = validateEndpoint(value)?.toHttpUrlOrNull() ?: return null
    if (!endpoint.isHttps || endpoint.username.isNotEmpty() || endpoint.password.isNotEmpty()) {
        return null
    }
    return endpoint.newBuilder()
        .encodedPath("/")
        .query(null)
        .fragment(null)
        .build()
        .toString()
        .trimEnd('/')
}

private enum class CredentialMode {
    BEARER,
    API_KEY
}

private fun catalogSourceLabel(source: CatalogSource): String = when (source) {
    CatalogSource.REMOTE_VERIFIED -> "Remote verified"
    CatalogSource.LOCAL_CACHE_NOT_MODIFIED -> "Cached (304)"
    CatalogSource.LOCAL_CACHE_FALLBACK -> "Cached fallback"
    CatalogSource.BUNDLED_ASSET_FALLBACK -> "Bundled fallback"
}

internal fun inferTileTemplate(collection: OgcCollection, endpoint: String): String? {
    val tileLink = collection.links.firstOrNull { link ->
        val rel = link.rel.orEmpty().lowercase()
        rel.contains("tile") || link.href.contains("/tiles", ignoreCase = true)
    } ?: return null
    var href = tileLink.href
    if (!href.contains("{z}") && !href.contains("{tileMatrix}")) {
        href = when {
            href.endsWith("/") -> "${href}WebMercatorQuad/{z}/{y}/{x}"
            href.endsWith("/tiles", ignoreCase = true) ->
                "$href/WebMercatorQuad/{z}/{y}/{x}"
            href.endsWith("/{tileMatrixSetId}") ->
                "$href/{z}/{y}/{x}"
            else -> return null
        }
    }
    val resolved = runCatching {
        val safeHref = href.replace("{", "%7B").replace("}", "%7D")
        URI(endpoint.trimEnd('/') + "/").resolve(safeHref).toString()
            .replace("%7B", "{", ignoreCase = true)
            .replace("%7D", "}", ignoreCase = true)
    }.getOrNull() ?: return null
    return runCatching { normalizeTileTemplate(resolved) }.getOrNull()
}

private fun normalizeTileTemplate(value: String): String {
    val normalized = OgcCoordinateFormatter.normalizeTileTemplate(value)
    require(normalized.startsWith("https://", ignoreCase = true) ||
        normalized.startsWith("http://", ignoreCase = true)) {
        "Tile URL template must be an absolute HTTP(S) URL."
    }
    require(
        normalized.indexOf("{z}") >= 0 &&
            normalized.indexOf("{y}") > normalized.indexOf("{z}") &&
            normalized.indexOf("{x}") > normalized.indexOf("{y}")
    ) {
        "Tile template must preserve OGC order: {z}/{y}/{x}."
    }
    return normalized
}

private fun uniqueLayerId(collectionId: String, layers: List<MapLayerConfig>): String {
    val base = collectionId.replace(Regex("[^A-Za-z0-9._-]"), "-")
        .ifBlank { "ogc-layer" }
    val existing = layers.mapTo(mutableSetOf()) { it.id }
    if (base !in existing) return base
    var suffix = 2
    while ("$base-$suffix" in existing) suffix++
    return "$base-$suffix"
}

internal fun createSatcorpsCloudParticleSizeLayer(
    layers: List<MapLayerConfig>,
    time: String
): MapLayerConfig {
    val timestamp = runCatching {
        LocalDateTime.parse(
            time,
            DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm")
                .withResolverStyle(ResolverStyle.STRICT)
        )
    }.getOrNull() ?: throw IllegalArgumentException("Enter a valid UTC time as YYYY-MM-DDTHH:mm.")
    val encodedTime = formatSatcorpsTileTime(timestamp.toInstant(ZoneOffset.UTC))
        .replace(":", "%3A")
    val template = "https://satcorps.larc.nasa.gov/api/zarr/datasets/" +
        "gcc_geo_leo_spatial/tiles/WebMercatorQuad/{z}/{y}/{x}" +
        "?variables=cloud_eff_particle_size&width=256&height=256&time=$encodedTime" +
        "&colorscalerange=0%2C100&belowmincolor=%23ffffff&abovemaxcolor=%23ff00ff" +
        "&style=raster%2Fcustom" +
        "&colormap=%7B%220%22%3A%22%23ffffff%22%2C%22255%22%3A%22%23ff00ff%22%7D"
    return MapLayerConfig(
        id = uniqueLayerId("satcorps-cloud-eff-particle-size", layers),
        name = "SatCORPS Cloud Effective Particle Size",
        urlTemplate = template,
        type = MapLayerType.RASTER,
        cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
        minZoom = 0.0,
        maxZoom = 22.0,
        opacity = 0.8f
    )
}
