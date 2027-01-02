package com.geoauto.app.ui.diagnostics

import androidx.annotation.StringRes
import androidx.compose.material3.TextButton
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.geoauto.app.location.DiagnosticsGnssMonitor
import com.geoauto.app.location.GnssDiagnosticsState
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.BuildConfig
import com.geoauto.app.R
import com.geoauto.app.data.LocationState
import com.geoauto.app.data.LocationSessionState
import com.geoauto.app.location.GnssMonitorState
import com.geoauto.app.location.GnssStatusMonitor
import com.geoauto.app.catalog.CatalogSource
import com.geoauto.app.map.PerfSectionStats
import com.geoauto.app.map.PerfTrace
import com.geoauto.app.diagnostics.DiagnosticsLogger
import com.geoauto.app.networking.CachePolicy
import com.geoauto.app.networking.CacheStatsTracker
import com.geoauto.app.networking.LayerCacheStats
import com.geoauto.app.networking.NetworkMonitor
import com.geoauto.app.networking.NetworkStats
import com.geoauto.app.networking.NetworkTransport
import com.geoauto.app.networking.SharedOkHttpFactory
import com.geoauto.app.networking.TileTrafficSnapshot
import com.geoauto.app.offline.OfflineCacheManager
import com.geoauto.app.temporal.TimeSliceDiagnostic
import com.geoauto.app.temporal.TimeSliceHealthTracker
import com.geoauto.app.temporal.TimeSliceHealthUiState
import com.geoauto.app.temporal.TimeSliceRetryCoordinator
import com.geoauto.app.ui.theme.GeoSweepIcons
import com.geoauto.app.ui.theme.GeoSweepMonoStyles
import com.geoauto.app.ui.theme.GeoSweepShapes
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.NightBgCanvas
import com.geoauto.app.ui.theme.ThemeMode
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsSheet(
    networkMonitor: NetworkMonitor,
    cacheStats: CacheStatsTracker,
    offlineCacheManager: OfflineCacheManager,
    diagnosticsLogger: DiagnosticsLogger,
    catalogSource: CatalogSource?,
    catalogVersion: String = "bundled",
    activeBasemapLabel: String,
    backoffCooldownSeconds: Long? = null,
    isCheckingEndpoints: Boolean = false,
    serviceConfigured: Boolean,
    endpointCheckMessage: String? = null,
    timeSliceHealthTracker: TimeSliceHealthTracker? = if (AppServicesContainer.isInitialized) {
        AppServicesContainer.timeSliceHealthTracker
    } else {
        null
    },
    timeSliceRetryCoordinator: TimeSliceRetryCoordinator? = null,
    alertDismissController: DiagnosticsAlertDismissController? = null,
    isDarkTheme: Boolean = GeoSweepThemeTokens.colors.bgCanvas == NightBgCanvas,
    onRunEndpointCheck: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val networkStats by networkMonitor.state.collectAsState()
    val layerCacheStats by cacheStats.state.collectAsState()
    val renderPerfStats by PerfTrace.stats.collectAsState()
    val timeSliceHealthState by (timeSliceHealthTracker?.state ?: remember {
        kotlinx.coroutines.flow.MutableStateFlow(TimeSliceHealthUiState())
    }).collectAsState()
    LaunchedEffect(Unit) {
        PerfTrace.refresh()
    }
    val persistentBytes by offlineCacheManager.storageUsedBytes.collectAsState()
    val activeBackoff by SharedOkHttpFactory.fairUseBackoffInterceptor.activeCooldown.collectAsState()
    val resolvedDismissController = alertDismissController ?: remember { DiagnosticsAlertDismissController() }
    val alertDismissState by resolvedDismissController.state.collectAsState()
    var localFeedback by remember { mutableStateOf<String?>(null) }
    val clockEpochMsState = remember { mutableLongStateOf(System.currentTimeMillis()) }
    val clockEpochMsProvider = remember { { clockEpochMsState.longValue } }

    LaunchedEffect(activeBackoff) {
        while (true) {
            clockEpochMsState.longValue = System.currentTimeMillis()
            val delayMs = if (activeBackoff != null) 1_000L else 15_000L
            delay(delayMs)
        }
    }

    val resolvedBackoffSeconds = backoffCooldownSeconds
        ?: activeBackoff?.let {
            SharedOkHttpFactory.fairUseBackoffInterceptor.remainingCooldownSeconds()?.toLong() ?: 0L
        }
        ?: 0L

    // Only read clockEpochMsState in this scope when a backoff cooldown countdown is active;
    // otherwise the failure banner reads clockEpochMsProvider() directly in its own scope.
    val cooldownClockEpochMs = if (activeBackoff != null) clockEpochMsState.longValue else 0L

    val activeCooldownAlerts = remember(activeBackoff, resolvedBackoffSeconds, cooldownClockEpochMs, localFeedback) {
        val nowMs = clockEpochMsState.longValue
        SharedOkHttpFactory.fairUseBackoffInterceptor.activeCooldowns().mapNotNull { entry ->
            val remSec = (((entry.retryUntilEpochMs - nowMs) + 999L) / 1000L).toInt()
            if (remSec <= 0) {
                null
            } else {
                RateLimitCooldownAlert(
                    host = DiagnosticsAlertSanitizer.sanitizeHost(entry.host),
                    remainingSeconds = remSec,
                    expiresAtEpochMs = entry.retryUntilEpochMs,
                )
            }
        }
    }

    LaunchedEffect(activeCooldownAlerts) {
        resolvedDismissController.pruneExpiredCooldowns(activeCooldownAlerts)
    }

    val activeBackoffHosts = remember(activeCooldownAlerts) {
        activeCooldownAlerts.map { entry ->
            "${entry.host} (${entry.sanitizedRemainingSeconds}s)"
        }
    }

    val sortedLayerCacheStats = remember(layerCacheStats) {
        layerCacheStats.entries.sortedBy { it.key }.map { it.value }
    }

    val traffic by SharedOkHttpFactory.tileTraffic.state.collectAsState()
    var ephemeralBytes by remember { mutableLongStateOf(0L) }
    var writes by remember { mutableStateOf("") }
    LaunchedEffect(context, localFeedback) {
        while (true) {
            val snapshot = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val cache = SharedOkHttpFactory.sharedCache(context)
                    cache.size() to "HTTP cache writes since launch ${cache.writeSuccessCount()} · Aborted ${cache.writeAbortCount()}"
                }.getOrDefault(0L to "HTTP cache unavailable")
            }
            ephemeralBytes = snapshot.first
            writes = snapshot.second
            delay(2000L)
        }
    }

    val uiState = remember(
        networkStats,
        sortedLayerCacheStats,
        renderPerfStats,
        timeSliceHealthState,
        catalogSource,
        catalogVersion,
        activeBasemapLabel,
        resolvedBackoffSeconds,
        activeBackoff?.host,
        activeBackoffHosts,
        activeCooldownAlerts,
        ephemeralBytes,
        traffic,
        writes,
        persistentBytes,
        isCheckingEndpoints,
        serviceConfigured,
        localFeedback,
        endpointCheckMessage,
    ) {
        buildDiagnosticsUiState(
            networkStats = networkStats,
            catalogSource = catalogSource,
            catalogVersion = catalogVersion,
            activeBasemapLabel = activeBasemapLabel,
            backoffCooldownSeconds = resolvedBackoffSeconds,
            backoffHost = activeBackoff?.host,
            activeBackoffHosts = activeBackoffHosts,
            activeCooldownAlerts = activeCooldownAlerts,
            serverClockOffsetMs = SharedOkHttpFactory.serverClockOffsetMs(),
            ephemeralCacheBytes = ephemeralBytes,
            persistentBasemapsBytes = persistentBytes,
            layerCacheStats = emptyMap(),
            isCheckingEndpoints = isCheckingEndpoints,
            feedbackMessage = endpointCheckMessage ?: localFeedback,
            nowEpochMs = clockEpochMsState.longValue,
        ).copy(
            tileTraffic = traffic,
            serviceConfigured = serviceConfigured,
            cacheWrites = writes,
            layerCacheStats = sortedLayerCacheStats,
            renderPerfStats = renderPerfStats,
            timeSliceHealth = timeSliceHealthState,
        )
    }

    val latestUiState by rememberUpdatedState(uiState)
    val onExportRedactedLog = remember(context, diagnosticsLogger) {
        {
            val exported = exportRedactedDiagnosticsLog(context, diagnosticsLogger, latestUiState)
            localFeedback = if (exported) {
                "Copied redacted diagnostics log to clipboard."
            } else {
                "Unable to access clipboard for diagnostics export."
            }
        }
    }
    val onShareRedactedLog = remember(context, diagnosticsLogger) {
        {
            val shared = shareRedactedDiagnosticsLog(context, diagnosticsLogger, latestUiState)
            localFeedback = if (shared) {
                "Opened share sheet for redacted diagnostics log."
            } else {
                "Unable to open share sheet for diagnostics export."
            }
        }
    }

    DiagnosticsSheetInternal(
        state = uiState,
        alertDismissState = alertDismissState,
        clockEpochMsProvider = clockEpochMsProvider,
        isDarkTheme = isDarkTheme,
        onDismissFailureAlert = { alert -> resolvedDismissController.dismissFailure(alert) },
        onDismissCooldownAlert = { alert -> resolvedDismissController.dismissCooldown(alert) },
        onRestoreHiddenCooldowns = { resolvedDismissController.restoreAllCooldowns() },
        onClearEphemeralCache = {
            val result = clearEphemeralCaches(context, cacheStats)
            timeSliceHealthTracker?.onResetStats()
            localFeedback = result
        },
        onClearLayerCache = { layerId ->
            val result = cacheStats.clearLayerCache(layerId)
            localFeedback = result.message
        },
        onClearAllLayerCaches = {
            val result = cacheStats.clearAllLayerCaches()
            localFeedback = result.message
        },
        onResetNetworkStats = {
            networkMonitor.resetSessionStats()
            resolvedDismissController.clearAllDismissals()
            localFeedback = "Network session stats reset."
        },
        onResetCacheCounters = {
            cacheStats.resetSessionCounters()
            SharedOkHttpFactory.tileTraffic.reset()
            timeSliceHealthTracker?.onResetStats()
            resolvedDismissController.clearAllDismissals()
            localFeedback = "Tile traffic and cache counters reset. Saved tiles were kept."
        },
        onRetryTimeSlice = { slice ->
            if (SharedOkHttpFactory.fairUseBackoffInterceptor.remainingCooldownSeconds() != null) {
                localFeedback = "Retry paused during HTTP 429 fair-use backoff cooldown."
            } else {
                timeSliceRetryCoordinator?.retrySlice(slice.epochMillis)
                localFeedback = "Visible gaps retry now. Other scans retry when shown."
            }
        },
        onRetryAllTimeSliceGaps = {
            if (SharedOkHttpFactory.fairUseBackoffInterceptor.remainingCooldownSeconds() != null) {
                localFeedback = "Retry paused during HTTP 429 fair-use backoff cooldown."
            } else {
                val retried = timeSliceHealthTracker?.gapEpochs().orEmpty()
                if (retried.isNotEmpty()) {
                    timeSliceRetryCoordinator?.retryAllGaps(retried)
                    localFeedback = "Visible gaps retry now. Other scans retry when shown."
                }
            }
        },
        onResetRenderPerf = {
            PerfTrace.reset()
            localFeedback = "Rendering timing samples reset."
        },
        onExportRedactedLog = onExportRedactedLog,
        onShareRedactedLog = onShareRedactedLog,
        onCopyFeedbackDetail = { detail ->
            val copied = copyDiagnosticMessageToClipboard(context, detail)
            if (!copied) {
                localFeedback = "Unable to access clipboard for diagnostics copy."
            }
        },
        onRunEndpointCheck = {
            localFeedback = null
            onRunEndpointCheck()
        },
        onDismiss = onDismiss,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsSheet(
    state: DiagnosticsUiState,
    onClearEphemeralCache: () -> Unit,
    onExportRedactedLog: () -> Unit,
    onRunEndpointCheck: () -> Unit,
    onDismiss: () -> Unit,
    onShareRedactedLog: () -> Unit = {},
    onCopyFeedbackDetail: (String) -> Unit = {},
    onClearLayerCache: (String) -> Unit = {},
    onClearAllLayerCaches: () -> Unit = {},
    onResetNetworkStats: () -> Unit = {},
    onResetCacheCounters: () -> Unit = {},
    onResetRenderPerf: () -> Unit = {},
    onRetryTimeSlice: (TimeSliceDiagnostic) -> Unit = {},
    onRetryAllTimeSliceGaps: () -> Unit = {},
    alertDismissState: DiagnosticsAlertDismissState = DiagnosticsAlertDismissState(),
    clockEpochMs: Long = System.currentTimeMillis(),
    isDarkTheme: Boolean = GeoSweepThemeTokens.colors.bgCanvas == NightBgCanvas,
    onDismissFailureAlert: (RecentFailureAlert) -> Unit = {},
    onDismissCooldownAlert: (RateLimitCooldownAlert) -> Unit = {},
    onRestoreHiddenCooldowns: () -> Unit = {},
) {
    val latestClockEpochMs by rememberUpdatedState(clockEpochMs)
    val clockEpochMsProvider = remember { { latestClockEpochMs } }
    DiagnosticsSheetInternal(
        state = state,
        onClearEphemeralCache = onClearEphemeralCache,
        onExportRedactedLog = onExportRedactedLog,
        onShareRedactedLog = onShareRedactedLog,
        onCopyFeedbackDetail = onCopyFeedbackDetail,
        onRunEndpointCheck = onRunEndpointCheck,
        onDismiss = onDismiss,
        onClearLayerCache = onClearLayerCache,
        onClearAllLayerCaches = onClearAllLayerCaches,
        onResetNetworkStats = onResetNetworkStats,
        onResetCacheCounters = onResetCacheCounters,
        onResetRenderPerf = onResetRenderPerf,
        onRetryTimeSlice = onRetryTimeSlice,
        onRetryAllTimeSliceGaps = onRetryAllTimeSliceGaps,
        alertDismissState = alertDismissState,
        clockEpochMsProvider = clockEpochMsProvider,
        isDarkTheme = isDarkTheme,
        onDismissFailureAlert = onDismissFailureAlert,
        onDismissCooldownAlert = onDismissCooldownAlert,
        onRestoreHiddenCooldowns = onRestoreHiddenCooldowns,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiagnosticsSheetInternal(
    state: DiagnosticsUiState,
    onClearEphemeralCache: () -> Unit,
    onExportRedactedLog: () -> Unit,
    onRunEndpointCheck: () -> Unit,
    onDismiss: () -> Unit,
    onShareRedactedLog: () -> Unit = {},
    onCopyFeedbackDetail: (String) -> Unit = {},
    onClearLayerCache: (String) -> Unit = {},
    onClearAllLayerCaches: () -> Unit = {},
    onResetNetworkStats: () -> Unit = {},
    onResetCacheCounters: () -> Unit = {},
    onResetRenderPerf: () -> Unit = {},
    onRetryTimeSlice: (TimeSliceDiagnostic) -> Unit = {},
    onRetryAllTimeSliceGaps: () -> Unit = {},
    alertDismissState: DiagnosticsAlertDismissState = DiagnosticsAlertDismissState(),
    clockEpochMsProvider: () -> Long = { System.currentTimeMillis() },
    isDarkTheme: Boolean = GeoSweepThemeTokens.colors.bgCanvas == NightBgCanvas,
    onDismissFailureAlert: (RecentFailureAlert) -> Unit = {},
    onDismissCooldownAlert: (RateLimitCooldownAlert) -> Unit = {},
    onRestoreHiddenCooldowns: () -> Unit = {},
) {
    val colors = GeoSweepThemeTokens.colors
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = 1000.dp,
        shape = GeoSweepShapes.large,
        containerColor = colors.surfaceGlass.copy(alpha = 0.97f),
        tonalElevation = 0.dp,
    ) {
        DiagnosticsSheetContentInternal(
            lazyCards = true,
            state = state,
            onClearEphemeralCache = onClearEphemeralCache,
            onExportRedactedLog = onExportRedactedLog,
            onShareRedactedLog = onShareRedactedLog,
            onCopyFeedbackDetail = onCopyFeedbackDetail,
            onRunEndpointCheck = onRunEndpointCheck,
            onDismiss = onDismiss,
            onClearLayerCache = onClearLayerCache,
            onClearAllLayerCaches = onClearAllLayerCaches,
            onResetNetworkStats = onResetNetworkStats,
            onResetCacheCounters = onResetCacheCounters,
            onResetRenderPerf = onResetRenderPerf,
            onRetryTimeSlice = onRetryTimeSlice,
            onRetryAllTimeSliceGaps = onRetryAllTimeSliceGaps,
            alertDismissState = alertDismissState,
            clockEpochMsProvider = clockEpochMsProvider,
            isDarkTheme = isDarkTheme,
            onDismissFailureAlert = onDismissFailureAlert,
            onDismissCooldownAlert = onDismissCooldownAlert,
            onRestoreHiddenCooldowns = onRestoreHiddenCooldowns,
        )
    }
}

@Composable
fun DiagnosticsSheetContent(
    state: DiagnosticsUiState,
    onClearEphemeralCache: () -> Unit,
    onExportRedactedLog: () -> Unit,
    onRunEndpointCheck: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onShareRedactedLog: () -> Unit = {},
    onCopyFeedbackDetail: (String) -> Unit = {},
    onClearLayerCache: (String) -> Unit = {},
    onClearAllLayerCaches: () -> Unit = {},
    onResetNetworkStats: () -> Unit = {},
    onResetCacheCounters: () -> Unit = {},
    onResetRenderPerf: () -> Unit = {},
    onRetryTimeSlice: (TimeSliceDiagnostic) -> Unit = {},
    onRetryAllTimeSliceGaps: () -> Unit = {},
    alertDismissState: DiagnosticsAlertDismissState = DiagnosticsAlertDismissState(),
    clockEpochMs: Long = System.currentTimeMillis(),
    isDarkTheme: Boolean = GeoSweepThemeTokens.colors.bgCanvas == NightBgCanvas,
    onDismissFailureAlert: (RecentFailureAlert) -> Unit = {},
    onDismissCooldownAlert: (RateLimitCooldownAlert) -> Unit = {},
    onRestoreHiddenCooldowns: () -> Unit = {},
) {
    val latestClockEpochMs by rememberUpdatedState(clockEpochMs)
    val clockEpochMsProvider = remember { { latestClockEpochMs } }
    DiagnosticsSheetContentInternal(
        state = state,
        onClearEphemeralCache = onClearEphemeralCache,
        onExportRedactedLog = onExportRedactedLog,
        onRunEndpointCheck = onRunEndpointCheck,
        onDismiss = onDismiss,
        modifier = modifier,
        onShareRedactedLog = onShareRedactedLog,
        onCopyFeedbackDetail = onCopyFeedbackDetail,
        onClearLayerCache = onClearLayerCache,
        onClearAllLayerCaches = onClearAllLayerCaches,
        onResetNetworkStats = onResetNetworkStats,
        onResetCacheCounters = onResetCacheCounters,
        onResetRenderPerf = onResetRenderPerf,
        onRetryTimeSlice = onRetryTimeSlice,
        onRetryAllTimeSliceGaps = onRetryAllTimeSliceGaps,
        alertDismissState = alertDismissState,
        clockEpochMsProvider = clockEpochMsProvider,
        isDarkTheme = isDarkTheme,
        onDismissFailureAlert = onDismissFailureAlert,
        onDismissCooldownAlert = onDismissCooldownAlert,
        onRestoreHiddenCooldowns = onRestoreHiddenCooldowns,
    )
}

@Composable
@OptIn(kotlinx.coroutines.FlowPreview::class)
@Suppress("FunctionNaming", "LongParameterList", "LongMethod", "CyclomaticComplexMethod")
private fun DiagnosticsSheetContentInternal(
    lazyCards: Boolean = false,
    state: DiagnosticsUiState,
    onClearEphemeralCache: () -> Unit,
    onExportRedactedLog: () -> Unit,
    onRunEndpointCheck: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onShareRedactedLog: () -> Unit = {},
    onCopyFeedbackDetail: (String) -> Unit = {},
    onClearLayerCache: (String) -> Unit = {},
    onClearAllLayerCaches: () -> Unit = {},
    onResetNetworkStats: () -> Unit = {},
    onResetCacheCounters: () -> Unit = {},
    onResetRenderPerf: () -> Unit = {},
    onRetryTimeSlice: (TimeSliceDiagnostic) -> Unit = {},
    onRetryAllTimeSliceGaps: () -> Unit = {},
    alertDismissState: DiagnosticsAlertDismissState = DiagnosticsAlertDismissState(),
    clockEpochMsProvider: () -> Long = { System.currentTimeMillis() },
    isDarkTheme: Boolean = GeoSweepThemeTokens.colors.bgCanvas == NightBgCanvas,
    onDismissFailureAlert: (RecentFailureAlert) -> Unit = {},
    onDismissCooldownAlert: (RateLimitCooldownAlert) -> Unit = {},
    onRestoreHiddenCooldowns: () -> Unit = {},
) {
    val colors = GeoSweepThemeTokens.colors
    val context = LocalContext.current
    val gnssMonitor = remember(context) { GnssStatusMonitor(context) }
    val gnssState = remember(gnssMonitor) {
        gnssMonitor.observeGnssStatus().conflate().transform { state ->
            emit(state)
            if (state is GnssMonitorState.Active) delay(DIAGNOSTIC_INTERVAL_MS)
        }
    }.collectAsStateWithLifecycle(GnssMonitorState.Standby)
    val receiver = remember(context) { DiagnosticsGnssMonitor(context) }
    val session = remember(receiver) {
        val source = if (AppServicesContainer.isInitialized) AppServicesContainer.locationSessionManager.state
        else kotlinx.coroutines.flow.MutableStateFlow(LocationSessionState())
        source.diagnosticFixes(receiver)
    }.collectAsStateWithLifecycle(LocationSessionState())
    var fullTracking by remember { mutableStateOf(false) }
    val diagnostics = remember(context, fullTracking) {
        receiver.observeDiagnostics(fullTracking).conflate().sample(DIAGNOSTIC_INTERVAL_MS)
    }.collectAsStateWithLifecycle(GnssDiagnosticsState())
    val transportDotColor = if (state.isOffline) colors.statusError else colors.statusLive
    val meteringColor = if (state.isUnmetered) colors.statusLive else colors.statusWarn
    val formattedRenderPerfStats = remember(state.renderPerfStats) {
        state.renderPerfStats.map { entry ->
            FormattedPerfStatLine(
                displayName = formatPerfSectionDisplayName(entry.name),
                sampleCountText = "${entry.count} ${if (entry.count == 1L) "sample" else "samples"}",
                lastText = "Last: ${"%.2f".format(java.util.Locale.US, entry.lastMs)} ms",
                avgText = "Avg: ${"%.2f".format(java.util.Locale.US, entry.avgMs)} ms",
                maxText = "Max: ${"%.2f".format(java.util.Locale.US, entry.maxMs)} ms",
                isSlowMax = entry.maxMs >= 16.7,
            )
        }
    }

    val sections = listOfNotNull(
        DiagnosticSection("header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.ui_diagnostics),
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = stringResource(R.string.ui_geosweep_network_ogc),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.ui_close_diagnostics),
                        tint = colors.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        },
        DiagnosticSection("time-slices") {
            // Card 0: Radar Time-Slice Health (top-level directly above Network & Transport)
            TimeSliceHealthCard(
                state = state.timeSliceHealth,
                onRetrySlice = onRetryTimeSlice,
                onRetryAllGaps = onRetryAllTimeSliceGaps,
            )
        },
        DiagnosticSection("gnss") {
            val liveLocation = session.value.location as? LocationState.Live
            GnssDiagnosticsCard(
                session = session.value,
                diagnostics = diagnostics.value,
                fullTracking = fullTracking,
                onTrackingChange = { fullTracking = it },
                state = if (gnssMonitor.hasFinePermission()) gnssState.value
                    else GnssMonitorState.FinePermissionRequired,
                activeProvider = liveLocation?.provider,
                accuracyMeters = liveLocation?.accuracyMeters,
            )
        },
        DiagnosticSection("network") {
            // Card 1: Network & Transport (strictly ONE Unmetered/Metered badge)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.surfaceElevated,
                border = BorderStroke(1.dp, colors.borderSubtle),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.ui_network_transport),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                        )
                        Icon(
                            imageVector = GeoSweepIcons.NetworkPulse,
                            contentDescription = null,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(transportDotColor),
                            )
                            Text(
                                text = state.transportLabel,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (state.networkStatus is DiagnosticsNetworkStatus.Connected) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = meteringColor.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, meteringColor.copy(alpha = 0.45f)),
                            ) {
                                Text(
                                    text = if (state.isUnmetered) "Unmetered" else "Metered",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = meteringColor,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Latency: ",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                        Text(
                            text = state.latencyMs?.let { "$it ms" } ?: "—",
                            style = GeoSweepMonoStyles.coordinateBadge,
                            color = if (state.isOffline) colors.textSecondary else colors.statusLive,
                        )
                    }

                    HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.6f))
                    DiagKeyValueRow(
                        label = stringResource(R.string.ui_requests_failures),
                        value = "${state.sessionRequests} / ${state.recentFailureCount}",
                        valueColor = if (state.recentFailureCount > 0) colors.statusWarn else colors.textPrimary,
                    )
                    DiagKeyValueRow(
                        label = stringResource(R.string.ui_session_down_up),
                        value = "${formatMegabytes(state.sessionBytesDownloaded)} / ${formatMegabytes(state.sessionBytesUploaded)}",
                        valueColor = colors.textPrimary,
                    )
                    DiagKeyValueRow(
                        label = stringResource(R.string.ui_link_bandwidth),
                        value = formatBandwidth(state.downstreamKbps, state.upstreamKbps),
                        valueColor = colors.textPrimary,
                    )
                    LiveRecentFailureBanner(
                        alert = state.recentFailureAlert,
                        visible = alertDismissState.isFailureVisible(state.recentFailureAlert),
                        clockEpochMsProvider = clockEpochMsProvider,
                        onDismiss = onDismissFailureAlert,
                        onRetry = { onRunEndpointCheck() },
                        isRetrying = state.isCheckingEndpoints,
                        variant = DiagnosticsAlertVariant.ACTIONABLE_CARD,
                        isDarkTheme = isDarkTheme,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = onResetNetworkStats,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 40.dp),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, colors.borderSubtle),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(stringResource(R.string.ui_reset_network),
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = onResetCacheCounters,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 40.dp),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, colors.borderSubtle),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(stringResource(R.string.ui_reset_counters),
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        DiagnosticSection("catalog") {
            // Card 2: OGC Catalog & Backoff
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.surfaceElevated,
                border = BorderStroke(1.dp, colors.borderSubtle),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.ui_ogc_catalog_backoff),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_shield_verified),
                            contentDescription = null,
                            tint = if (state.catalogVerified) colors.statusLive else colors.statusWarn,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = if (state.catalogVerified) {
                                "Signed Catalog Verified (Ed25519)"
                            } else {
                                "Bundled Catalog Active"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textPrimary,
                        )
                    }
                    HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.6f))
                    DiagKeyValueRow(
                        label = stringResource(R.string.ui_basemap_active),
                        value = state.activeBasemapLabel,
                        valueColor = colors.textPrimary,
                    )
                    HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.6f))
                    DiagnosticsRateLimitCooldownSection(
                        activeCooldowns = state.activeCooldownAlerts,
                        dismissState = alertDismissState,
                        onDismissCooldown = onDismissCooldownAlert,
                        onRestoreHiddenCooldowns = onRestoreHiddenCooldowns,
                        variant = DiagnosticsAlertVariant.ACTIONABLE_CARD,
                        isDarkTheme = isDarkTheme,
                    )
                }
            }
        },
        DiagnosticSection("storage") {
            // Card 3: Cache & Storage
            CacheStorageCard(state, onClearEphemeralCache)
        },
        DiagnosticSection("layers") {
            // Card 4: Per-Layer Tile Cache & Hit Rate
            PerLayerTileCacheCard(
                layerCacheStats = state.layerCacheStats,
                onClearAllLayerCaches = onClearAllLayerCaches,
                onClearLayerCache = onClearLayerCache,
            )
        },
        DiagnosticSection("performance") {
            // Card 5: Rendering Performance
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.surfaceElevated,
                border = BorderStroke(1.dp, colors.borderSubtle),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.ui_rendering_performance),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                        )
                        OutlinedButton(
                            onClick = onResetRenderPerf,
                            enabled = state.renderPerfStats.isNotEmpty(),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, colors.borderSubtle),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Text(stringResource(R.string.ui_reset_render_perf), maxLines = 1)
                        }
                    }
                    if (formattedRenderPerfStats.isEmpty()) {
                        Text(
                            text = stringResource(R.string.ui_no_render_samples_yet),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                    } else {
                        formattedRenderPerfStats.forEachIndexed { index, formatted ->
                            if (index > 0) {
                                HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.6f))
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = formatted.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = formatted.sampleCountText,
                                        style = GeoSweepMonoStyles.coordinateBadge,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = formatted.lastText,
                                        style = GeoSweepMonoStyles.coordinateBadge,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                    Text(
                                        text = formatted.avgText,
                                        style = GeoSweepMonoStyles.coordinateBadge,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                    Text(
                                        text = formatted.maxText,
                                        style = GeoSweepMonoStyles.coordinateBadge,
                                        color = if (formatted.isSlowMax) colors.statusWarn else colors.statusLive,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        if (!state.feedbackMessage.isNullOrBlank()) DiagnosticSection("feedback") {
            val diagnosticsMessage = remember(state.feedbackMessage) {
                mapDiagnosticsMessage(
                    rawMessage = state.feedbackMessage,
                    timestampUtc = formatDiagnosticsShortUtc(),
                )
            }
            DiagnosticsMessageCenter(
                message = diagnosticsMessage,
                onCopyDetail = onCopyFeedbackDetail,
            )
        } else null,
        DiagnosticSection("actions") {
            // Bottom action row
            DiagnosticsFooterActions(
                serviceConfigured = state.serviceConfigured,
                isChecking = state.isCheckingEndpoints,
                isExporting = false,
                onShareRedactedLog = onShareRedactedLog,
                onRunEndpointCheck = onRunEndpointCheck,
                modifier = Modifier.padding(bottom = 16.dp),
            )
        },
    )
    val container = modifier.fillMaxWidth().navigationBarsPadding()
    val spacing = Arrangement.spacedBy(14.dp)
    val padding = PaddingValues(horizontal = 20.dp, vertical = 8.dp)
    if (lazyCards) {
        LazyColumn(container, contentPadding = padding, verticalArrangement = spacing) {
            sections.forEach { section ->
                item(key = section.key, contentType = section.key) { section.content() }
            }
        }
    } else {
        // The standalone content API also supports eager rendering for full-sheet previews.
        Column(container.verticalScroll(rememberScrollState()).padding(padding), verticalArrangement = spacing) {
            sections.forEach { it.content() }
        }
    }
}

// Heading events can arrive much faster than fixes. Convert each new altitude once while
// the sheet is started, then merge it with the current heading and a monotonic age tick.
private const val DIAGNOSTIC_INTERVAL_MS = 500L

private suspend fun DiagnosticsGnssMonitor.convertHeight(session: LocationSessionState) =
    (session.location as? LocationState.Live)?.let { fix ->
        val info = session.locationTelemetry
        val height = info?.altitudeM
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            height == null || info.mslAltitudeM != null
        ) null else convertLocationAltitude(android.location.Location(fix.provider ?: "gps").apply {
            latitude = fix.latitude
            longitude = fix.longitude
            altitude = height
            info.verticalAccuracyM?.let { verticalAccuracyMeters = it }
        })
    }

private fun kotlinx.coroutines.flow.StateFlow<LocationSessionState>.diagnosticFixes(receiver: DiagnosticsGnssMonitor) =
    combine(
        this,
        distinctUntilChangedBy { it.location to it.locationTelemetry }.map { session ->
            session.location to receiver.convertHeight(session)
        },
        flow {
            while (true) {
                emit(android.os.SystemClock.elapsedRealtime())
                delay(1000L)
            }
        },
    ) { session, (location, converted), now ->
        val info = session.locationTelemetry
        if (info == null || location != session.location || session.location !is LocationState.Live) session
        else session.copy(locationTelemetry = info.copy(
            mslAltitudeM = info.mslAltitudeM ?: converted?.mslAltitudeM,
            geoidSeparationM = info.geoidSeparationM ?: converted?.geoidSeparationM,
            mslAltitudeAccuracyM = info.mslAltitudeAccuracyM ?: converted?.mslAltitudeAccuracyM,
            ageMs = (now - info.fixElapsedMs).coerceAtLeast(0L),
        ))
    }.conflate().transform { emit(it); delay(DIAGNOSTIC_INTERVAL_MS) }

private class DiagnosticSection(val key: String, val content: @Composable () -> Unit)


private data class FormattedPerfStatLine(
    val displayName: String,
    val sampleCountText: String,
    val lastText: String,
    val avgText: String,
    val maxText: String,
    val isSlowMax: Boolean,
)

@Composable
private fun LiveRecentFailureBanner(
    alert: RecentFailureAlert?,
    visible: Boolean,
    clockEpochMsProvider: () -> Long,
    onDismiss: (RecentFailureAlert) -> Unit,
    onRetry: ((RecentFailureAlert) -> Unit)?,
    isRetrying: Boolean,
    variant: DiagnosticsAlertVariant,
    isDarkTheme: Boolean,
) {
    DiagnosticsRecentFailureBanner(
        alert = alert,
        visible = visible,
        nowEpochMs = clockEpochMsProvider(),
        onDismiss = onDismiss,
        onRetry = onRetry,
        isRetrying = isRetrying,
        variant = variant,
        isDarkTheme = isDarkTheme,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CacheStorageCard(state: DiagnosticsUiState, onClear: () -> Unit) {
    val colors = GeoSweepThemeTokens.colors
    val capacityMiB = SharedOkHttpFactory.HTTP_CACHE_MAX_BYTES / 1048576
    val traffic = state.tileTraffic
    var expanded by rememberSaveable { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.borderSubtle),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.ui_cache_storage),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    modifier = Modifier.padding(end = 8.dp),
                )
                OutlinedButton(
                    onClick = onClear,
                    border = BorderStroke(1.dp, colors.borderSubtle),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                ) {
                    Text(stringResource(R.string.ui_clear_cache), color = colors.textPrimary)
                }
            }
            CacheValue(R.string.ui_ephemeral_radar_cache, "${state.ephemeralCacheMb} / $capacityMiB MiB")
            LinearProgressIndicator(
                progress = { (state.ephemeralCacheMb / capacityMiB.toFloat()).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                color = colors.accentPrimary,
                trackColor = colors.borderSubtle,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
            CacheValue(R.string.ui_persistent_basemaps, "${state.persistentBasemapsMb} MB")
            HorizontalDivider(color = colors.borderSubtle)
            Text(
                stringResource(R.string.ui_cache_session),
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(colors.bgCanvas).padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CacheMetric(R.string.ui_cache_requests, traffic.requests)
                CacheMetric(R.string.ui_cache_downloads, traffic.downloads)
                CacheMetric(R.string.ui_cache_errors, traffic.errors)
            }
            TextButton(
                onClick = { expanded = !expanded },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(if (expanded) R.string.ui_cache_hide else R.string.ui_cache_show),
                    color = colors.accentPrimary,
                )
            }
            if (expanded) {
                CacheValue(R.string.ui_cache_repeat_requests, traffic.repeatRequests.toString())
                CacheValue(R.string.ui_cache_hits, traffic.hits.toString())
                CacheValue(R.string.ui_cache_waited, traffic.waitedHits.toString())
                CacheValue(R.string.ui_cache_cooldown, traffic.cooldownHits.toString())
                CacheValue(R.string.ui_cache_misses, traffic.cacheOnlyMisses.toString())
                CacheValue(R.string.ui_cache_repeats, traffic.repeats.toString())
                CacheValue(R.string.ui_cache_revalidated, traffic.revalidated.toString())
                CacheValue(R.string.ui_cache_limited, traffic.rateLimited.toString())
                CacheValue(R.string.ui_cache_blocked, traffic.blocked.toString())
                CacheValue(R.string.ui_cache_canceled, traffic.canceled.toString())
                Text(
                    stringResource(R.string.ui_cache_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
                if (state.cacheWrites.isNotBlank()) {
                    Text(state.cacheWrites, style = GeoSweepMonoStyles.coordinateBadge, color = colors.textSecondary)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CacheValue(@StringRes label: Int, value: String) {
    val colors = GeoSweepThemeTokens.colors
    FlowRow(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(label),
            modifier = Modifier.padding(end = 8.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
        )
        Text(value, style = GeoSweepMonoStyles.coordinateBadge, color = colors.textPrimary)
    }
}

@Composable
private fun CacheMetric(@StringRes label: Int, count: Int) {
    val colors = GeoSweepThemeTokens.colors
    Column(
        modifier = Modifier.semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            count.toString(),
            style = GeoSweepMonoStyles.coordinateBadge.copy(fontSize = 20.sp, lineHeight = 26.sp),
            color = colors.textPrimary,
        )
        Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
    }
}

@Composable
private fun DiagKeyValueRow(
    label: String,
    value: String,
    valueColor: Color,
) {
    val colors = GeoSweepThemeTokens.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
        )
        Text(
            text = value,
            style = GeoSweepMonoStyles.coordinateBadge,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Preview(name = "Diagnostics Night", showBackground = true)
@Composable
private fun DiagnosticsNightPreview() {
    GeoSweepTheme(ThemeMode.NIGHT_HUD) {
        Surface(color = GeoSweepThemeTokens.colors.surfaceGlass) {
            DiagnosticsSheetContent(
                state = DiagnosticsUiState(
                    networkStatus = DiagnosticsNetworkStatus.Connected(
                        transportLabel = "5G + Tailscale VPN",
                        isUnmetered = true,
                        latencyMs = 42,
                    ),
                    catalogStatus = DiagnosticsCatalogStatus.RemoteVerified(version = "2026.12.13-v2"),
                    activeBasemapLabel = "OpenFreeMap Dark",
                    backoffStatus = DiagnosticsBackoffStatus.Clear,
                    ephemeralCacheMb = 28,
                    persistentBasemapsMb = 142,
                ),
                onClearEphemeralCache = {},
                onExportRedactedLog = {},
                onRunEndpointCheck = {},
                onDismiss = {},
            )
        }
    }
}

@Preview(name = "Diagnostics Daylight", showBackground = true)
@Composable
private fun DiagnosticsDaylightPreview() {
    GeoSweepTheme(ThemeMode.DAYLIGHT) {
        Surface(color = GeoSweepThemeTokens.colors.surfaceGlass) {
            DiagnosticsSheetContent(
                state = DiagnosticsUiState(
                    networkStatus = DiagnosticsNetworkStatus.Connected(
                        transportLabel = "5G",
                        isUnmetered = false,
                        latencyMs = 88,
                    ),
                    catalogStatus = DiagnosticsCatalogStatus.Bundled(),
                    activeBasemapLabel = "OpenFreeMap Liberty",
                    backoffStatus = DiagnosticsBackoffStatus.Active(
                        statusLabel = "Cooldown 24s (mesonet.agron.iastate.edu)",
                        host = "mesonet.agron.iastate.edu",
                        alerts = listOf(
                            RateLimitCooldownAlert(
                                host = "mesonet.agron.iastate.edu",
                                remainingSeconds = 24,
                                expiresAtEpochMs = System.currentTimeMillis() + 24_000L,
                            ),
                        ),
                    ),
                    ephemeralCacheMb = 14,
                    persistentBasemapsMb = 96,
                ),
                onClearEphemeralCache = {},
                onExportRedactedLog = {},
                onRunEndpointCheck = {},
                onDismiss = {},
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PerLayerTileCacheCard(
    layerCacheStats: List<LayerCacheStats>,
    onClearAllLayerCaches: () -> Unit,
    onClearLayerCache: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GeoSweepThemeTokens.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.borderSubtle),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.ui_per_layer_tile_cache),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                OutlinedButton(
                    onClick = onClearAllLayerCaches,
                    enabled = layerCacheStats.isNotEmpty(),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, colors.borderSubtle),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text(stringResource(R.string.ui_clear_cache), maxLines = 1)
                }
            }
            if (layerCacheStats.isEmpty()) {
                Text(
                    text = stringResource(R.string.ui_no_cacheable_tile_layers_registered_yet),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            } else {
                layerCacheStats.forEachIndexed { index, layer ->
                    if (index > 0) {
                        HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.6f))
                    }
                    val isOfflineCacheable = layer.cachePolicy == CachePolicy.OFFLINE_CACHEABLE
                    val policyColor = if (isOfflineCacheable) colors.statusLive else colors.accentPrimary
                    val policyLabel = if (isOfflineCacheable) "Offline cacheable" else "Realtime only"
                    val hitRateFraction = (layer.hitRatePercent / 100f).coerceIn(0f, 1f)

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = layer.layerName.takeIf { it.isNotBlank() && it != layer.layerId }
                                    ?: com.geoauto.app.networking.formatLayerDisplayName(layer.layerId),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = policyColor.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, policyColor.copy(alpha = 0.4f)),
                            ) {
                                Text(
                                    text = policyLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = policyColor,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                        BoxWithConstraints(
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            val estimatedMetricsWidth = (maxWidth - 88.dp).coerceAtLeast(0.dp)
                            val metricFontSize = when {
                                estimatedMetricsWidth < 210.dp -> 10.sp
                                estimatedMetricsWidth < 250.dp -> 11.sp
                                else -> GeoSweepMonoStyles.coordinateBadge.fontSize
                            }
                            val metricStyle = GeoSweepMonoStyles.coordinateBadge.copy(
                                fontSize = metricFontSize,
                                lineHeight = (metricFontSize.value + 2f).sp,
                                fontFeatureSettings = "tnum",
                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Min)
                                    .testTag("cache_action_row_${layer.layerId}"),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(vertical = 4.dp)
                                        .testTag("cache_metrics_and_bar_${layer.layerId}"),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    FlowRow(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("cache_metrics_row_${layer.layerId}")
                                            .semantics(mergeDescendants = true) {},
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = "Served: ${"%.2f".format(java.util.Locale.US, layer.diskSizeMb)} MB",
                                            style = metricStyle,
                                            color = colors.textSecondary,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Clip,
                                            modifier = Modifier.testTag("cache_disk_${layer.layerId}"),
                                        )
                                        Text(
                                            text = "Loads: ${layer.cachedTileCount}",
                                            style = metricStyle,
                                            color = colors.textSecondary,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Clip,
                                            modifier = Modifier.testTag("cache_tiles_${layer.layerId}"),
                                        )
                                        Text(
                                            text = "Hit: ${layer.hitRatePercent}%",
                                            style = metricStyle,
                                            color = colors.textSecondary,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Clip,
                                            modifier = Modifier.testTag("cache_hit_${layer.layerId}"),
                                        )
                                    }
                                    // Measure the visible bar independently of Material's expanded semantics bounds.
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("cache_progress_${layer.layerId}"),
                                    ) {
                                        LinearProgressIndicator(
                                            progress = { hitRateFraction },
                                            modifier = Modifier.fillMaxWidth(),
                                            color = colors.accentPrimary,
                                            trackColor = colors.borderSubtle.copy(alpha = 0.4f),
                                        )
                                    }
                                }
                                OutlinedButton(
                                    onClick = { onClearLayerCache(layer.layerId) },
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, colors.borderSubtle),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier
                                        .heightIn(min = 50.dp)
                                        .fillMaxHeight()
                                        .testTag("cache_clear_btn_${layer.layerId}"),
                                ) {
                                    Text(stringResource(R.string.ui_clear), maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val SamplePerLayerCacheStats = listOf(
    LayerCacheStats(
        layerId = "nexrad",
        layerName = "NEXRAD Base Reflectivity",
        cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
        diskSizeMb = 0.60,
        cachedTileCount = 103L,
        sessionHits = 6,
        sessionNetworkFetches = 97,
    ),
    LayerCacheStats(
        layerId = "widget_ogc",
        layerName = "Widget OGC Overlay",
        cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
        diskSizeMb = 0.0,
        cachedTileCount = 0L,
        sessionHits = 0,
        sessionNetworkFetches = 0,
    ),
)

@Preview(name = "Per-Layer Tile Cache — Night HUD (412dp)", widthDp = 412, showBackground = true)
@Composable
private fun PerLayerTileCacheNightPreview() {
    GeoSweepTheme(ThemeMode.NIGHT_HUD) {
        Surface(color = GeoSweepThemeTokens.colors.surfaceGlass) {
            PerLayerTileCacheCard(
                layerCacheStats = SamplePerLayerCacheStats,
                onClearAllLayerCaches = {},
                onClearLayerCache = {},
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Preview(name = "Per-Layer Tile Cache — Daylight (412dp)", widthDp = 412, showBackground = true)
@Composable
private fun PerLayerTileCacheDaylightPreview() {
    GeoSweepTheme(ThemeMode.DAYLIGHT) {
        Surface(color = GeoSweepThemeTokens.colors.surfaceGlass) {
            PerLayerTileCacheCard(
                layerCacheStats = SamplePerLayerCacheStats,
                onClearAllLayerCaches = {},
                onClearLayerCache = {},
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Preview(name = "Per-Layer Tile Cache — Compact (360dp)", widthDp = 360, showBackground = true)
@Composable
private fun PerLayerTileCacheCompactPreview() {
    GeoSweepTheme(ThemeMode.NIGHT_HUD) {
        Surface(color = GeoSweepThemeTokens.colors.surfaceGlass) {
            PerLayerTileCacheCard(
                layerCacheStats = SamplePerLayerCacheStats,
                onClearAllLayerCaches = {},
                onClearLayerCache = {},
                modifier = Modifier.padding(12.dp),
            )
        }
    }
}
