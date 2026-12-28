package com.geoauto.app.ui.ogc

import com.geoauto.app.AppServicesContainer

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.PersistableBundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.geoauto.app.R
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.config.PortableConfig
import com.geoauto.app.config.PortableConfigCodec
import com.geoauto.app.config.PortableLayerPreset
import com.geoauto.app.config.PortableOgcEndpoint
import com.geoauto.app.config.UnitPreference
import com.geoauto.app.data.OgcCoordinateFormatter
import com.geoauto.app.data.network.AndroidKeystoreOgcCredentialProvider
import com.geoauto.app.data.network.OgcCollection
import com.geoauto.app.data.network.OgcEndpointDiscoveryClient
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.ui.DeepLinkParser
import com.geoauto.app.ui.DeepLinkTarget
import com.geoauto.app.ui.credentialOriginForEndpoint
import com.geoauto.app.ui.inferTileTemplate
import com.geoauto.app.ui.isAllowedCleartextHost
import com.geoauto.app.ui.theme.GeoSweepIcons
import com.geoauto.app.ui.theme.GeoSweepMonoStyles
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.ThemeMode
import com.geoauto.app.ui.validateEndpoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomOgcServerScreen(
    initialUrl: String,
    initialUseBearer: Boolean = false,
    activeLayers: List<MapLayerConfig> = emptyList(),
    unitSystem: MeasurementSystem = MeasurementSystem.IMPERIAL,
    credentialProvider: AndroidKeystoreOgcCredentialProvider? = null,
    discoveryClientFactory: (String) -> OgcEndpointDiscoveryClient = { endpoint ->
        OgcEndpointDiscoveryClient(
            httpClient = AppServicesContainer.httpClient,
            baseUrl = endpoint,
        )
    },
    onImportPortableConfig: ((PortableConfig) -> Unit)? = null,
    onApplyDeepLinkTarget: ((DeepLinkTarget) -> Unit)? = null,
    onBack: () -> Unit,
    onSaveAndConnect: (url: String, selectedCollectionId: String?) -> Unit,
) {
    val colors = GeoSweepThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var endpointUrl by remember(initialUrl) { mutableStateOf(initialUrl) }
    var useBearer by remember(initialUseBearer) { mutableStateOf(initialUseBearer) }
    val bearerTokenState = rememberTextFieldState()
    var credentialStatus by remember { mutableStateOf<String?>(null) }
    var credentialStatusIsError by remember { mutableStateOf(false) }
    var hasStoredCredential by remember { mutableStateOf(false) }

    var discoveredCollections by remember { mutableStateOf<List<OgcCollection>>(emptyList()) }
    var selectedCollection by remember { mutableStateOf<OgcCollection?>(null) }
    var isDiscovering by remember { mutableStateOf(false) }
    var discoveryError by remember { mutableStateOf<String?>(null) }

    var showImportDialog by remember { mutableStateOf(false) }
    var importInput by remember { mutableStateOf("") }
    var importDialogHint by remember { mutableStateOf<String?>(null) }
    var importError by remember { mutableStateOf<String?>(null) }
    var pendingDeepLinkConfirmation by remember { mutableStateOf<DeepLinkTarget?>(null) }
    var pendingOpaquePathExport by remember { mutableStateOf<PortableConfig?>(null) }
    var portableStatusMessage by remember { mutableStateOf<String?>(null) }
    var portableStatusIsError by remember { mutableStateOf(false) }

    val normalizedTileTemplate = remember(endpointUrl) {
        OgcCoordinateFormatter.normalizeTileTemplate(endpointUrl.trim())
    }
    val discoveryBaseUrl = remember(endpointUrl) {
        extractDiscoveryBaseUrl(endpointUrl)
    }
    val credentialOrigin = remember(discoveryBaseUrl, endpointUrl) {
        credentialOriginForEndpoint(discoveryBaseUrl ?: endpointUrl.substringBefore('?'))
    }
    val isTileTemplateValid = remember(normalizedTileTemplate) {
        isValidHttpsWebMercatorTileTemplate(normalizedTileTemplate)
    }
    val canDiscover = discoveryBaseUrl != null && !isDiscovering
    val canSave = isTileTemplateValid || (discoveryBaseUrl != null && selectedCollection != null)

    LaunchedEffect(credentialProvider, credentialOrigin) {
        hasStoredCredential = credentialOrigin?.let { origin ->
            runCatching { credentialProvider?.hasCredentials(origin) == true }.getOrDefault(false)
        } ?: false
        if (hasStoredCredential && !initialUseBearer) {
            useBearer = true
        }
    }

    fun applyImportedPayload(rawPayload: String, fromExternalScanner: Boolean = false): String? {
        validateImportPayloadLength(rawPayload)?.let { return context.getString(R.string.custom_ogc_import_too_large) }
        val trimmed = rawPayload.trim()
        if (trimmed.isEmpty()) return context.getString(R.string.custom_ogc_import_empty)

        val deepLink = DeepLinkParser.parse(trimmed)
        if (deepLink != null) {
            if (fromExternalScanner && deepLink.ogcEndpoint != null) {
                endpointUrl = deepLink.ogcEndpoint
                pendingDeepLinkConfirmation = deepLink
                portableStatusIsError = false
                portableStatusMessage = context.getString(R.string.custom_ogc_scanned_endpoint_review)
                return null
            }
            deepLink.ogcEndpoint?.let { endpoint ->
                endpointUrl = endpoint
            }
            onApplyDeepLinkTarget?.invoke(deepLink)
            portableStatusIsError = false
            portableStatusMessage = context.getString(R.string.custom_ogc_qr_imported)
            return null
        }

        val portable = runCatching { PortableConfigCodec.decode(trimmed) }
        if (portable.isSuccess) {
            val decoded = portable.getOrThrow()
            if (fromExternalScanner) {
                val primaryUrl = decoded.endpoints.firstOrNull()?.url
                if (primaryUrl != null) {
                    endpointUrl = primaryUrl
                    pendingDeepLinkConfirmation = DeepLinkTarget(ogcEndpoint = primaryUrl)
                    portableStatusIsError = false
                    portableStatusMessage = context.getString(R.string.custom_ogc_scanned_config_review)
                    return null
                }
            }
            decoded.endpoints.firstOrNull()?.let { primary ->
                endpointUrl = primary.url
            }
            onImportPortableConfig?.invoke(decoded)
            portableStatusIsError = false
            portableStatusMessage =
                context.getString(R.string.custom_ogc_import_counts, decoded.endpoints.size, decoded.layerPresets.size)
            return null
        }

        val validatedUrl = validateEndpoint(trimmed)
        if (validatedUrl != null || isValidHttpsWebMercatorTileTemplate(trimmed)) {
            if (fromExternalScanner) {
                pendingDeepLinkConfirmation = DeepLinkTarget(ogcEndpoint = trimmed)
                portableStatusIsError = false
                portableStatusMessage = context.getString(R.string.custom_ogc_scanned_url_review)
                return null
            }
            endpointUrl = trimmed
            portableStatusIsError = false
            portableStatusMessage = context.getString(R.string.custom_ogc_scanned_url_loaded)
            return null
        }

        return context.getString(R.string.custom_ogc_import_unrecognized)
    }

    fun copyPortableConfig(config: PortableConfig, reviewedUrls: Set<String> = emptySet()) {
        runCatching {
            val encoded = PortableConfigCodec.encode(config, confirmedOpaquePathUrls = reviewedUrls)
            val clipboard = context.getSystemService(ClipboardManager::class.java)
                ?: error(context.getString(R.string.custom_ogc_clipboard_unavailable))
            val clip = ClipData.newPlainText("GeoSweep Portable Config", encoded).apply {
                description.extras = PersistableBundle().apply {
                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                }
            }
            clipboard.setPrimaryClip(clip)
        }.onSuccess {
            portableStatusIsError = false
            portableStatusMessage = context.getString(R.string.privacy_export_success)
        }.onFailure {
            portableStatusIsError = true
            portableStatusMessage = context.getString(R.string.custom_ogc_export_failed)
        }
    }

    val scannerIntentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val scannedText = result.data?.getStringExtra("SCAN_RESULT")
                ?: result.data?.dataString
            if (!scannedText.isNullOrBlank()) {
                val sizeError = validateImportPayloadLength(scannedText)
                if (sizeError != null) {
                    importInput = ""
                    importError = context.getString(R.string.custom_ogc_import_too_large)
                    showImportDialog = true
                } else {
                    val error = applyImportedPayload(scannedText, fromExternalScanner = true)
                    if (error != null) {
                        importInput = scannedText
                        importError = error
                        showImportDialog = true
                    }
                }
            }
        }
    }

    fun onTapQrScan() {
        val scanIntent = Intent("com.google.zxing.client.android.SCAN").apply {
            putExtra("SCAN_MODE", "QR_CODE_MODE")
        }
        val resolved = scanIntent.resolveActivity(context.packageManager)
        if (resolved != null) {
            runCatching { scannerIntentLauncher.launch(scanIntent) }.onFailure {
                importDialogHint = context.getString(R.string.custom_ogc_paste_hint)
                importError = null
                showImportDialog = true
            }
        } else {
            importDialogHint = context.getString(R.string.custom_ogc_scanner_unavailable)
            importError = null
            showImportDialog = true
        }
    }

    Scaffold(
        containerColor = colors.bgCanvas,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.custom_ogc_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = ArrowBackIcon,
                            contentDescription = stringResource(R.string.custom_ogc_back),
                        )
                    }
                },
                actions = {
                    Surface(
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .clickable(onClick = ::onTapQrScan),
                        shape = RoundedCornerShape(10.dp),
                        color = colors.surfaceElevated.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, colors.borderSubtle),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(R.drawable.ic_qr_scanner),
                                contentDescription = stringResource(R.string.custom_ogc_scan_qr),
                                tint = colors.accentRadar,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.bgCanvas,
                    titleContentColor = colors.textPrimary,
                    navigationIconContentColor = colors.textPrimary,
                ),
            )
        },
        bottomBar = {
            Surface(
                color = colors.bgCanvas,
                shadowElevation = 8.dp,
                modifier = Modifier.navigationBarsPadding(),
            ) {
                Button(
                    onClick = {
                        val trimmedUrl = normalizedTileTemplate.trim()
                        val origin = credentialOrigin
                        if (useBearer && bearerTokenState.text.isNotBlank()) {
                            if (origin == null) {
                                credentialStatusIsError = true
                                credentialStatus = context.getString(R.string.custom_ogc_https_required)
                                return@Button
                            }
                            val storedOk = runCatching {
                                credentialProvider?.storeBearerToken(origin, bearerTokenState.text.toString().trim())
                            }.fold(
                                onSuccess = {
                                    bearerTokenState.clearText()
                                    hasStoredCredential = credentialProvider != null
                                    credentialStatusIsError = false
                                    credentialStatus = null
                                    true
                                },
                                onFailure = { err ->
                                    credentialStatusIsError = true
                                    credentialStatus = context.getString(R.string.custom_ogc_credential_store_failed)
                                    false
                                },
                            )
                            if (!storedOk) return@Button
                        }
                        onSaveAndConnect(trimmedUrl, selectedCollection?.id)
                    },
                    enabled = canSave,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accentRadar,
                        contentColor = colors.onAccentRadar,
                    ),
                ) {
                        Text(stringResource(R.string.custom_ogc_save_connect), style = MaterialTheme.typography.titleMedium)
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. Endpoint URL card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.surfaceElevated,
                border = BorderStroke(1.dp, colors.borderSubtle),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.custom_ogc_endpoint_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                    )
                    OutlinedTextField(
                        value = endpointUrl,
                        onValueChange = {
                            endpointUrl = it
                            discoveryError = null
                        },
                        textStyle = GeoSweepMonoStyles.urlInput,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        isError = endpointUrl.isNotBlank() && !isTileTemplateValid && discoveryBaseUrl == null,
                        placeholder = {
                            Text(
                        text = stringResource(R.string.custom_ogc_endpoint_placeholder),
                                style = GeoSweepMonoStyles.urlInput,
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = {
                                val safeBase = discoveryBaseUrl ?: return@OutlinedButton
                                isDiscovering = true
                                discoveryError = null
                                scope.launch {
                                    val result = try {
                                        discoveryClientFactory(safeBase).discoverCollections()
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (err: Exception) {
                                        Result.failure(err)
                                    }
                                    result.fold(
                                        onSuccess = { list ->
                                            discoveredCollections = list
                                            selectedCollection = null
                                            if (list.isEmpty()) {
                                                discoveryError = context.getString(R.string.custom_ogc_no_collections)
                                            }
                                        },
                                        onFailure = { err ->
                                            discoveryError = context.getString(R.string.custom_ogc_discovery_failed)
                                        },
                                    )
                                    isDiscovering = false
                                }
                            },
                            enabled = canDiscover,
                            modifier = Modifier.heightIn(min = 40.dp),
                        ) {
                            if (isDiscovering) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.accentRadar,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                        Text(if (isDiscovering) stringResource(R.string.custom_ogc_discovering) else stringResource(R.string.custom_ogc_discover_collections))
                        }

                        if (isTileTemplateValid) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = colors.statusLive.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, colors.statusLive.copy(alpha = 0.4f)),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        imageVector = GeoSweepIcons.CheckCircle,
                                        contentDescription = null,
                                        tint = colors.statusLive,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = "Valid WebMercatorQuad",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.statusLive,
                                    )
                                }
                            }
                        }
                    }

                    discoveryError?.let { errorMsg ->
                        Text(
                            text = errorMsg,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.statusError,
                        )
                    }

                    if (discoveredCollections.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Discovered Collections (${discoveredCollections.size})",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textSecondary,
                            )
                            discoveredCollections.forEach { collection ->
                                key(collection.id) {
                                    val isSelected = selectedCollection?.id == collection.id
                                    val onSelectCollection = remember(collection, discoveryBaseUrl) {
                                        {
                                            selectedCollection = collection
                                            val base = discoveryBaseUrl
                                            if (base != null) {
                                                val inferred = inferTileTemplate(collection, base)
                                                if (inferred != null) {
                                                    endpointUrl = inferred
                                                }
                                            }
                                        }
                                    }
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(onClick = onSelectCollection),
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (isSelected) {
                                            colors.accentRadar.copy(alpha = 0.14f)
                                        } else {
                                            colors.bgCanvas.copy(alpha = 0.45f)
                                        },
                                        border = BorderStroke(
                                            width = if (isSelected) 1.5.dp else 1.dp,
                                            color = if (isSelected) colors.accentRadar else colors.borderSubtle,
                                        ),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Text(
                                                text = collection.title ?: collection.id,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = colors.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            collection.description?.let { desc ->
                                                Text(
                                                    text = desc,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = colors.textSecondary,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2. Keystore Authentication card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.surfaceElevated,
                border = BorderStroke(1.dp, colors.borderSubtle),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Authentication",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(R.string.custom_ogc_bearer_token), color = colors.textPrimary)
                        Switch(
                            checked = useBearer,
                            onCheckedChange = {
                                useBearer = it
                                credentialStatus = null
                            },
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = colors.accentRadar,
                                checkedThumbColor = colors.bgCanvas,
                                uncheckedTrackColor = colors.bgCanvas.copy(alpha = 0.55f),
                                uncheckedThumbColor = colors.textSecondary,
                                uncheckedBorderColor = colors.borderSubtle,
                            ),
                        )
                    }
                    if (useBearer) {
                        LaunchedEffect(bearerTokenState.text) {
                            credentialStatus = null
                        }
                        OutlinedSecureTextField(
                            state = bearerTokenState,
                            placeholder = {
                                Text(
                                    if (hasStoredCredential) {
                                        stringResource(R.string.custom_ogc_replace_token_hint)
                                    } else {
                                        stringResource(R.string.custom_ogc_enter_token)
                                    },
                                )
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = colors.accentRadar.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, colors.accentRadar.copy(alpha = 0.35f)),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_lock_keystore),
                                    contentDescription = null,
                                    tint = colors.accentRadar,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = "Encrypted via Android Keystore (AES-GCM)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.accentRadar,
                                )
                            }
                        }

                        if (hasStoredCredential && credentialProvider != null && credentialOrigin != null) {
                            TextButton(
                                onClick = {
                                    runCatching { credentialProvider.removeCredentials(credentialOrigin) }
                                        .onSuccess { removed ->
                                            hasStoredCredential = false
                                            bearerTokenState.clearText()
                                            credentialStatusIsError = false
                                            credentialStatus = context.getString(
                                                if (removed) R.string.custom_ogc_credential_removed
                                                else R.string.custom_ogc_no_credential
                                            )
                                        }
                                        .onFailure { err ->
                                            credentialStatusIsError = true
                    credentialStatus = context.getString(R.string.custom_ogc_credential_remove_failed)
                                        }
                                },
                            ) {
                Text(stringResource(R.string.custom_ogc_remove_token), color = colors.statusError)
                            }
                        }

                        credentialStatus?.let { status ->
                            Text(
                                text = status,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (credentialStatusIsError) colors.statusError else colors.statusLive,
                            )
                        }
                    }
                }
            }

            // 3. Portable Configuration card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.surfaceElevated,
                border = BorderStroke(1.dp, colors.borderSubtle),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                    text = stringResource(R.string.custom_ogc_portable_configuration),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                importDialogHint = null
                                importError = null
                                showImportDialog = true
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(
                                imageVector = GeoSweepIcons.Layers,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                            text = stringResource(R.string.custom_ogc_import_json_qr),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    val sanitizedUrl = validateEndpoint(
                                        endpointUrl.substringBefore('?').substringBefore('#'),
                                    )
                                        ?: discoveryBaseUrl
                                        ?: error(context.getString(R.string.custom_ogc_export_invalid_endpoint))
                                    val config = PortableConfig(
                                        endpoints = listOf(
                                            PortableOgcEndpoint(
                                                name = "Custom OGC Server",
                                                url = sanitizedUrl,
                                                collectionId = selectedCollection?.id,
                                            ),
                                        ),
                                        layerPresets = activeLayers.map { layer ->
                                            PortableLayerPreset(
                                                name = layer.name,
                                                enabled = layer.enabled,
                                                opacity = layer.opacity.coerceIn(0f, 1f),
                                            )
                                        },
                                        unitPreference = if (unitSystem == MeasurementSystem.METRIC) {
                                            UnitPreference.METRIC
                                        } else {
                                            UnitPreference.IMPERIAL
                                        },
                                    )
                                    config
                                }.onSuccess {
                                    if (it.endpoints.any { endpoint ->
                                            PortableConfigCodec.requiresPathConfirmation(endpoint.url)
                                        }
                                    ) {
                                        pendingOpaquePathExport = it
                                    } else {
                                        copyPortableConfig(it)
                                    }
                                }.onFailure { err ->
                                    portableStatusIsError = true
                                    portableStatusMessage = context.getString(R.string.custom_ogc_export_failed)
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(
                                imageVector = GeoSweepIcons.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = stringResource(R.string.custom_ogc_export_config),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    portableStatusMessage?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (portableStatusIsError) colors.statusError else colors.statusLive,
                        )
                    }

                    Text(
                        text = stringResource(R.string.custom_ogc_credentials_not_exported),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text(stringResource(R.string.custom_ogc_import_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    importDialogHint?.let { hint ->
                        Text(
                            text = hint,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                    }
                    OutlinedTextField(
                        value = importInput,
                        onValueChange = {
                            if (it.length <= MAX_IMPORT_PAYLOAD_CHARS) {
                                importInput = it
                                importError = null
                            } else {
                                importInput = it.take(MAX_IMPORT_PAYLOAD_CHARS)
                importError = context.getString(R.string.custom_ogc_import_too_large)
                            }
                        },
                    label = { Text(stringResource(R.string.custom_ogc_import_label)) },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    importError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.statusError,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val err = applyImportedPayload(importInput)
                        if (err == null) {
                            importInput = ""
                            showImportDialog = false
                        } else {
                            importError = err
                        }
                    },
                ) {
                Text(stringResource(R.string.custom_ogc_import))
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                Text(stringResource(R.string.custom_ogc_cancel))
                }
            },
        )
    }

    pendingDeepLinkConfirmation?.let { pending ->
        AlertDialog(
            onDismissRequest = { pendingDeepLinkConfirmation = null },
            title = { Text(stringResource(R.string.custom_ogc_confirm_scanned_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                text = stringResource(R.string.custom_ogc_confirm_scanned_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                    Text(
                        text = pending.ogcEndpoint.orEmpty(),
                        style = GeoSweepMonoStyles.urlInput,
                        color = colors.textPrimary,
                    )
                    Text(
                text = stringResource(R.string.custom_ogc_confirm_scanned_guidance),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeepLinkConfirmation = null
                        onApplyDeepLinkTarget?.invoke(pending)
                        portableStatusIsError = false
                        portableStatusMessage = context.getString(R.string.custom_ogc_applied_qr)
                    },
                ) {
                Text(stringResource(R.string.custom_ogc_apply))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeepLinkConfirmation = null }) {
                Text(stringResource(R.string.custom_ogc_review_form))
                }
            },
        )
    }

    pendingOpaquePathExport?.let { pending ->
        val reviewedUrls = remember(pending) {
            pending.endpoints
                .filter { endpoint -> PortableConfigCodec.requiresPathConfirmation(endpoint.url) }
                .map { it.url }
                .toSet()
        }
        AlertDialog(
            onDismissRequest = { pendingOpaquePathExport = null },
            title = { Text(stringResource(R.string.privacy_opaque_path_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.privacy_opaque_path_body))
                    reviewedUrls.forEach { url ->
                        Text(text = url, style = GeoSweepMonoStyles.urlInput)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    pendingOpaquePathExport = null
                    copyPortableConfig(pending, reviewedUrls)
                }) {
                    Text(stringResource(R.string.privacy_opaque_path_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingOpaquePathExport = null }) {
                    Text(stringResource(R.string.privacy_opaque_path_cancel))
                }
            }
        )
    }
}

internal const val MAX_IMPORT_PAYLOAD_CHARS = 64 * 1024

internal fun validateImportPayloadLength(rawPayload: String): String? =
    if (rawPayload.length > MAX_IMPORT_PAYLOAD_CHARS) {
        "Import payload exceeds the 64 KB size limit."
    } else {
        null
    }

internal fun extractDiscoveryBaseUrl(rawUrl: String): String? {
    val clean = rawUrl.trim().substringBefore('?').substringBefore('#')
    val collectionsIndex = clean.indexOf("/collections/", ignoreCase = true)
    val baseCandidate = if (collectionsIndex > 0) {
        clean.substring(0, collectionsIndex)
    } else {
        clean
    }
    return validateEndpoint(baseCandidate)
}

internal fun isValidHttpsWebMercatorTileTemplate(normalizedTemplate: String): Boolean {
    val hasOrder = normalizedTemplate.indexOf("{z}") >= 0 &&
        normalizedTemplate.indexOf("{y}") > normalizedTemplate.indexOf("{z}") &&
        normalizedTemplate.indexOf("{x}") > normalizedTemplate.indexOf("{y}")
    if (!hasOrder) return false

    val probe = normalizedTemplate
        .replace("{z}", "0")
        .replace("{y}", "0")
        .replace("{x}", "0")
        .toHttpUrlOrNull() ?: return false
    val allowedScheme = probe.scheme == "https" ||
        (probe.scheme == "http" && isAllowedCleartextHost(probe.host))
    return allowedScheme && probe.username.isEmpty() && probe.password.isEmpty()
}

private val ArrowBackIcon: ImageVector by lazy {
    ImageVector.Builder("CustomOgcArrowBack", 24.dp, 24.dp, 24f, 24f, autoMirror = true).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(19f, 12f)
            horizontalLineTo(5f)
            moveTo(11f, 18f)
            lineTo(5f, 12f)
            lineTo(11f, 6f)
        }
    }.build()
}

@Preview(name = "CustomOgcServer Night", showBackground = true)
@Composable
private fun CustomOgcServerPreview() {
    GeoSweepTheme(ThemeMode.NIGHT_HUD) {
        CustomOgcServerScreen(
            initialUrl = "https://gis.example.org/collections/radar/tiles/{z}/{y}/{x}",
            initialUseBearer = true,
            onBack = {},
            onSaveAndConnect = { _, _ -> },
        )
    }
}
