package com.geoauto.app.ui.diagnostics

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

sealed interface DiagnosticsNetworkStatus {
    data object Offline : DiagnosticsNetworkStatus
    data class Connected(
        val transportLabel: String = "Wi-Fi",
        val isUnmetered: Boolean = true,
        val latencyMs: Int? = null,
    ) : DiagnosticsNetworkStatus
}

sealed interface DiagnosticsCatalogStatus {
    val version: String

    data class Bundled(
        override val version: String = "bundled",
    ) : DiagnosticsCatalogStatus

    data class RemoteVerified(
        override val version: String,
    ) : DiagnosticsCatalogStatus
}

sealed interface DiagnosticsBackoffStatus {
    data object Clear : DiagnosticsBackoffStatus
    data class Active(
        val statusLabel: String,
        val host: String? = null,
        val activeHosts: List<String> = emptyList(),
        val alerts: List<RateLimitCooldownAlert> = emptyList(),
    ) : DiagnosticsBackoffStatus
}

data class DiagnosticsUiState(
    val networkStatus: DiagnosticsNetworkStatus = DiagnosticsNetworkStatus.Connected(),
    val sessionRequests: Int = 0,
    val recentFailureCount: Int = 0,
    val sessionBytesDownloaded: Long = 0L,
    val sessionBytesUploaded: Long = 0L,
    val downstreamKbps: Int = 0,
    val upstreamKbps: Int = 0,
    val lastFailure: String? = null,
    val recentFailureAlert: RecentFailureAlert? = null,
    val recentFailures: List<String> = emptyList(),
    val catalogStatus: DiagnosticsCatalogStatus = DiagnosticsCatalogStatus.Bundled(),
    val activeBasemapLabel: String = "OpenFreeMap Dark",
    val backoffStatus: DiagnosticsBackoffStatus = DiagnosticsBackoffStatus.Clear,
    val serverClockOffsetMs: Long = 0L,
    val ephemeralCacheMb: Int = 0,
    val tileTraffic: TileTrafficSnapshot = TileTrafficSnapshot(),
    val cacheWrites: String = "",
    val persistentBasemapsMb: Int = 0,
    val layerCacheStats: List<LayerCacheStats> = emptyList(),
    val renderPerfStats: List<PerfSectionStats> = emptyList(),
    val timeSliceHealth: TimeSliceHealthUiState = TimeSliceHealthUiState(),
    val isCheckingEndpoints: Boolean = false,
    val feedbackMessage: String? = null,
) {
    val transportLabel: String
        get() = when (val status = networkStatus) {
            DiagnosticsNetworkStatus.Offline -> "Offline"
            is DiagnosticsNetworkStatus.Connected -> status.transportLabel
        }

    val isOffline: Boolean
        get() = networkStatus is DiagnosticsNetworkStatus.Offline

    val isUnmetered: Boolean
        get() = (networkStatus as? DiagnosticsNetworkStatus.Connected)?.isUnmetered ?: false

    val latencyMs: Int?
        get() = (networkStatus as? DiagnosticsNetworkStatus.Connected)?.latencyMs

    val catalogVerified: Boolean
        get() = catalogStatus is DiagnosticsCatalogStatus.RemoteVerified

    val catalogVersion: String
        get() = catalogStatus.version

    val backoffStatusLabel: String
        get() = when (val status = backoffStatus) {
            DiagnosticsBackoffStatus.Clear -> "Clear"
            is DiagnosticsBackoffStatus.Active -> status.statusLabel
        }

    val backoffHost: String?
        get() = (backoffStatus as? DiagnosticsBackoffStatus.Active)?.host

    val activeBackoffHosts: List<String>
        get() = (backoffStatus as? DiagnosticsBackoffStatus.Active)?.activeHosts.orEmpty()

    val activeCooldownAlerts: List<RateLimitCooldownAlert>
        get() = (backoffStatus as? DiagnosticsBackoffStatus.Active)?.alerts.orEmpty()

    val isBackoffActive: Boolean
        get() = backoffStatus is DiagnosticsBackoffStatus.Active
}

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
    var ephemeralBytes by remember { mutableStateOf(0L) }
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
            localFeedback = "Tile cache hit/miss counters reset."
        },
        onRetryTimeSlice = { slice ->
            if (SharedOkHttpFactory.fairUseBackoffInterceptor.remainingCooldownSeconds() != null) {
                localFeedback = "Retry paused during HTTP 429 fair-use backoff cooldown."
            } else {
                timeSliceHealthTracker?.onSliceRetryRequested(slice.epochMillis)
                timeSliceRetryCoordinator?.retrySlice(slice.epochMillis)
                localFeedback = "Visible gaps retry now. Other scans retry when shown."
            }
        },
        onRetryAllTimeSliceGaps = {
            if (SharedOkHttpFactory.fairUseBackoffInterceptor.remainingCooldownSeconds() != null) {
                localFeedback = "Retry paused during HTTP 429 fair-use backoff cooldown."
            } else {
                val retried = timeSliceHealthTracker?.onRetryAllGapsRequested().orEmpty()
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
        shape = GeoSweepShapes.large,
        containerColor = colors.surfaceGlass.copy(alpha = 0.97f),
        tonalElevation = 0.dp,
    ) {
        DiagnosticsSheetContentInternal(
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
private fun DiagnosticsSheetContentInternal(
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

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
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

        // Card 0: Radar Time-Slice Health (top-level directly above Network & Transport)
        TimeSliceHealthCard(
            state = state.timeSliceHealth,
            onRetrySlice = onRetryTimeSlice,
            onRetryAllGaps = onRetryAllTimeSliceGaps,
        )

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
                        Text(stringResource(R.string.ui_reset_network), maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                        Text(stringResource(R.string.ui_reset_counters), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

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

        // Card 3: Cache & Storage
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
                        text = stringResource(R.string.ui_cache_storage),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    OutlinedButton(
                        onClick = onClearEphemeralCache,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, colors.borderSubtle),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Text(stringResource(R.string.ui_clear_cache), maxLines = 1)
                    }
                }
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.ui_ephemeral_radar_cache),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                        Text(
                            text = "${state.ephemeralCacheMb} / ${SharedOkHttpFactory.HTTP_CACHE_MAX_BYTES / 1048576} MiB",
                            style = GeoSweepMonoStyles.coordinateBadge,
                            color = colors.textPrimary,
                        )
                    }
                    HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.6f))
                    Text(
                        text = state.tileTraffic.summary() + "\n" + state.cacheWrites,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                    HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.6f))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.ui_persistent_basemaps),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                        Text(
                            text = "${state.persistentBasemapsMb} MB",
                            style = GeoSweepMonoStyles.coordinateBadge,
                            color = colors.textPrimary,
                        )
                    }
                }
            }
        }

        // Card 4: Per-Layer Tile Cache & Hit Rate
        PerLayerTileCacheCard(
            layerCacheStats = state.layerCacheStats,
            onClearAllLayerCaches = onClearAllLayerCaches,
            onClearLayerCache = onClearLayerCache,
        )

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

        if (!state.feedbackMessage.isNullOrBlank()) {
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
        }

        // Bottom action row
        DiagnosticsFooterActions(
            isChecking = state.isCheckingEndpoints,
            isExporting = false,
            onShareRedactedLog = onShareRedactedLog,
            onRunEndpointCheck = onRunEndpointCheck,
            modifier = Modifier.padding(bottom = 16.dp),
        )
    }
}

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

fun buildDiagnosticsUiState(
    networkStats: NetworkStats,
    catalogSource: CatalogSource?,
    catalogVersion: String = "bundled",
    activeBasemapLabel: String,
    backoffCooldownSeconds: Long = 0L,
    backoffHost: String? = null,
    activeBackoffHosts: List<String> = emptyList(),
    activeCooldownAlerts: List<RateLimitCooldownAlert> = emptyList(),
    serverClockOffsetMs: Long = 0L,
    ephemeralCacheBytes: Long = 0L,
    persistentBasemapsBytes: Long = 0L,
    layerCacheStats: Map<String, LayerCacheStats> = emptyMap(),
    isCheckingEndpoints: Boolean = false,
    feedbackMessage: String? = null,
    nowEpochMs: Long = System.currentTimeMillis(),
): DiagnosticsUiState {
    val transportLabel = when (networkStats.transport) {
        NetworkTransport.WIFI -> "Wi-Fi"
        NetworkTransport.CELLULAR -> "5G"
        NetworkTransport.VPN -> "VPN"
        NetworkTransport.OFFLINE -> "Offline"
        NetworkTransport.UNKNOWN -> "Unknown"
    }
    val latency = networkStats.lastLatencyMs.takeIf { it > 0L }?.toInt()
    val backoffActive = backoffCooldownSeconds > 0L
    val sanitizedBackoffHost = backoffHost?.takeIf { it.isNotBlank() }
    val backoffLabel = if (backoffActive) {
        if (sanitizedBackoffHost != null) "Cooldown ${backoffCooldownSeconds}s ($sanitizedBackoffHost)"
        else "Cooldown ${backoffCooldownSeconds}s"
    } else {
        "Clear"
    }
    val resolvedCooldownAlerts = if (activeCooldownAlerts.isNotEmpty()) {
        activeCooldownAlerts
    } else if (backoffActive) {
        listOfNotNull(
            DiagnosticsAlertSanitizer.parseLegacyCooldownText(
                rawText = backoffLabel,
                nowEpochMs = nowEpochMs,
            )
        )
    } else {
        emptyList()
    }
    val recentFailureAlert = networkStats.lastFailure
        ?.takeIf { it.isNotBlank() }
        ?.let { failure ->
            DiagnosticsAlertSanitizer.createFailureAlert(
                rawMessage = failure,
                occurredAtEpochMs = networkStats.lastFailureEpochMs.takeIf { it > 0L } ?: nowEpochMs,
                rawHostOrUrl = networkStats.lastFailureHost,
                httpStatusCode = networkStats.lastFailureStatusCode,
            )
        }
    val resolvedVersion = catalogVersion.ifBlank { "bundled" }
    val networkStatus = if (networkStats.transport == NetworkTransport.OFFLINE) {
        DiagnosticsNetworkStatus.Offline
    } else {
        DiagnosticsNetworkStatus.Connected(
            transportLabel = transportLabel,
            isUnmetered = !networkStats.isMetered,
            latencyMs = latency,
        )
    }
    val catalogStatus = if (catalogSource == CatalogSource.REMOTE_VERIFIED) {
        DiagnosticsCatalogStatus.RemoteVerified(version = resolvedVersion)
    } else {
        DiagnosticsCatalogStatus.Bundled(version = resolvedVersion)
    }
    val backoffStatus = if (backoffActive || resolvedCooldownAlerts.isNotEmpty()) {
        DiagnosticsBackoffStatus.Active(
            statusLabel = backoffLabel,
            host = sanitizedBackoffHost,
            activeHosts = activeBackoffHosts,
            alerts = resolvedCooldownAlerts,
        )
    } else {
        DiagnosticsBackoffStatus.Clear
    }
    return DiagnosticsUiState(
        networkStatus = networkStatus,
        sessionRequests = networkStats.sessionRequests,
        recentFailureCount = networkStats.recentFailureCount,
        sessionBytesDownloaded = networkStats.sessionBytesDownloaded,
        sessionBytesUploaded = networkStats.sessionBytesUploaded,
        downstreamKbps = networkStats.downstreamKbps,
        upstreamKbps = networkStats.upstreamKbps,
        lastFailure = networkStats.lastFailure,
        recentFailureAlert = recentFailureAlert,
        recentFailures = networkStats.recentFailures,
        catalogStatus = catalogStatus,
        activeBasemapLabel = activeBasemapLabel.ifBlank { "OpenFreeMap Dark" },
        backoffStatus = backoffStatus,
        serverClockOffsetMs = serverClockOffsetMs,
        ephemeralCacheMb = (ephemeralCacheBytes.coerceAtLeast(0L) / (1024.0 * 1024.0)).roundToInt(),
        persistentBasemapsMb = (persistentBasemapsBytes.coerceAtLeast(0L) / (1024.0 * 1024.0)).roundToInt(),
        layerCacheStats = layerCacheStats.entries.sortedBy { it.key }.map { it.value },
        isCheckingEndpoints = isCheckingEndpoints,
        feedbackMessage = feedbackMessage,
    )
}

private fun formatMegabytes(bytes: Long): String {
    val mb = bytes.coerceAtLeast(0L) / (1024.0 * 1024.0)
    return "${"%.2f".format(java.util.Locale.US, mb)} MB"
}

private fun formatBandwidth(downstreamKbps: Int, upstreamKbps: Int): String =
    if (downstreamKbps <= 0 && upstreamKbps <= 0) {
        "—"
    } else {
        "↓${formatKbps(downstreamKbps)} / ↑${formatKbps(upstreamKbps)}"
    }

private fun formatKbps(kbps: Int): String =
    if (kbps >= 1000) "${"%.1f".format(java.util.Locale.US, kbps / 1000.0)} Mbps" else "$kbps kbps"

internal fun formatPerfSectionDisplayName(sectionName: String): String =
    when (sectionName.removePrefix("geosweep.")) {
        "ogcLayers.apply" -> "Apply OGC Layers"
        "ogcLayers.add" -> "Add OGC Layer"
        "ogcLayers.opacity" -> "Update Layer Opacity"
        "framePool.mount" -> "Mount Radar Frame"
        "framePool.syncWindow" -> "Sync Radar Frame Window"
        "framePool.evict" -> "Evict Radar Frame"
        "playback.activateFrame" -> "Activate Playback Frame"
        else -> sectionName.removePrefix("geosweep.")
    }

internal fun kernelPageSizeLabel(): String =
    runCatching {
        val bytes = android.system.Os.sysconf(android.system.OsConstants._SC_PAGESIZE)
        if (bytes > 0L) "$bytes bytes (${bytes / 1024L} KB)" else "unknown"
    }.getOrDefault("unknown")

internal fun androidRuntimeLabel(): String =
    runCatching {
        val release = android.os.Build.VERSION.RELEASE?.takeIf { it.isNotBlank() } ?: "unknown"
        val sdk = android.os.Build.VERSION.SDK_INT
        val abis = android.os.Build.SUPPORTED_ABIS?.joinToString(",").orEmpty().ifBlank { "unknown" }
        "API $sdk ($release), ABIs=$abis"
    }.getOrDefault("unknown")

private val UTC_EVENT_TIME_FORMATTER =
    java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US)
        .withZone(java.time.ZoneOffset.UTC)

internal fun formatEventTimestampUtc(timestampMillis: Long): String =
    runCatching { UTC_EVENT_TIME_FORMATTER.format(java.time.Instant.ofEpochMilli(timestampMillis)) }
        .getOrDefault(timestampMillis.toString())

internal fun networkErrorHint(errorLabel: String?): String? {
    val label = errorLabel?.trim().orEmpty()
    if (label.isEmpty()) return null
    return when {
        label.contains("UnknownHostException", ignoreCase = true) -> "dns-or-offline"
        label.contains("SSLHandshakeException", ignoreCase = true) ||
            label.contains("CertPathValidatorException", ignoreCase = true) -> "tls-or-clock-skew"
        label.contains("SocketTimeoutException", ignoreCase = true) -> "timeout"
        label.contains("ConnectException", ignoreCase = true) -> "refused-or-unreachable"
        label.contains("SocketException", ignoreCase = true) -> "network-reset-or-restricted"
        else -> null
    }
}

internal fun formatHttpEventLine(event: com.geoauto.app.diagnostics.HttpDiagnosticEvent): String {
    val statusPart = when {
        event.statusCode != null -> "status=${event.statusCode}"
        !event.errorClass.isNullOrBlank() -> "error=${event.errorClass}"
        else -> "status=-"
    }
    val flags = buildList {
        if (event.isLocalCooldown) add("local-cooldown")
        if (event.fromCache) add("cache")
        networkErrorHint(event.errorClass)?.let { add("hint=$it") }
    }
    val flagSuffix = if (flags.isEmpty()) "" else " [${flags.joinToString(",")}]"
    return "${formatEventTimestampUtc(event.timestampMillis)} ${event.method} ${event.url} $statusPart$flagSuffix ${event.durationMillis}ms"
}

fun formatRedactedDiagnosticsLog(
    diagnosticsLogger: DiagnosticsLogger,
    state: DiagnosticsUiState,
): String = DiagnosticsLogger.sanitizeSensitiveText(
    buildString {
        appendLine("GeoSweep Redacted Diagnostics (metadata only)")
        appendLine("Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Flavor: ${BuildConfig.FLAVOR} (parkGate=${BuildConfig.ENFORCE_CAR_PARK_GATE})")
        appendLine("Android: ${androidRuntimeLabel()}")
        appendLine("Kernel Page Size: ${kernelPageSizeLabel()}")
        appendLine("Transport: ${state.transportLabel} (${if (state.isUnmetered) "Unmetered" else "Metered"}, offline=${state.isOffline})")
        appendLine("Bandwidth (est): ${formatBandwidth(state.downstreamKbps, state.upstreamKbps)}")
        appendLine("Latency: ${state.latencyMs?.let { "$it ms" } ?: "—"}")
        appendLine("Server Clock Offset: ${state.serverClockOffsetMs} ms")
        appendLine("Session Requests: ${state.sessionRequests} (${state.recentFailureCount} failed)")
        appendLine("Session Traffic: ↓${formatMegabytes(state.sessionBytesDownloaded)} / ↑${formatMegabytes(state.sessionBytesUploaded)}")
        appendLine("Catalog: ${if (state.catalogVerified) "Signed Catalog Verified (Ed25519)" else "Bundled Catalog Active"} (version=${state.catalogVersion})")
        appendLine("Basemap Active: ${state.activeBasemapLabel}")
        appendLine("Fair-Use Backoff: ${state.backoffStatusLabel}")
        if (state.activeBackoffHosts.size > 1) {
            appendLine("Active Backoff Hosts (${state.activeBackoffHosts.size}): ${state.activeBackoffHosts.joinToString(", ")}")
        }
        appendLine("Shared HTTP Cache: ${state.ephemeralCacheMb} / ${SharedOkHttpFactory.HTTP_CACHE_MAX_BYTES / 1048576} MiB")
        appendLine(state.tileTraffic.summary())
        appendLine(state.cacheWrites)
        appendLine("Persistent Basemaps: ${state.persistentBasemapsMb} MB")
        if (state.timeSliceHealth.hasTemporalData) {
            appendLine(state.timeSliceHealth.toSanitizedDiagnosticSummary())
        }
        state.lastFailure?.takeIf { it.isNotBlank() }?.let { failure ->
            val hintSuffix = networkErrorHint(failure)?.let { " [hint=$it]" }.orEmpty()
            appendLine("Last Failure: $failure$hintSuffix")
        }
        if (state.recentFailures.size > 1) {
            appendLine("Recent Failures (${state.recentFailures.size}): ${state.recentFailures.joinToString(" | ")}")
        }
        if (state.layerCacheStats.isNotEmpty()) {
            appendLine("Layer Cache (${state.layerCacheStats.size}):")
            state.layerCacheStats.forEach { layer ->
                appendLine(
                    "  ${layer.layerId} policy=${layer.cachePolicy.name} " +
                        "hits=${layer.sessionHits} net=${layer.sessionNetworkFetches} " +
                        "hitRate=${layer.hitRatePercent}% tiles=${layer.cachedTileCount} " +
                        "served=${"%.2f".format(java.util.Locale.US, layer.diskSizeMb)}MB"
                )
            }
        }
        if (state.renderPerfStats.isNotEmpty()) {
            appendLine("Render Perf (${state.renderPerfStats.size}):")
            state.renderPerfStats.forEach { perf ->
                appendLine(
                    "  ${perf.name} count=${perf.count} " +
                        "avg=${"%.1f".format(java.util.Locale.US, perf.avgMs)}ms " +
                        "max=${"%.1f".format(java.util.Locale.US, perf.maxMs)}ms"
                )
            }
        }
        val events = diagnosticsLogger.recentEvents()
        if (events.isNotEmpty()) {
            val errors = events.count {
                val code = it.statusCode
                !it.errorClass.isNullOrBlank() || (code != null && code >= 400)
            }
            val timeouts = events.count { it.errorClass?.contains("Timeout", ignoreCase = true) == true }
            val cooldowns = events.count { it.isLocalCooldown }
            val cacheHits = events.count { it.fromCache }
            appendLine("HTTP Event Summary: total=${events.size} errors=$errors timeouts=$timeouts cooldowns=$cooldowns cacheHits=$cacheHits")
        }
        appendLine("Recent HTTP Events (${events.size}):")
        events.forEach { event ->
            appendLine(formatHttpEventLine(event))
        }
    }
)

private fun copySensitiveTextToClipboard(
    context: Context,
    label: String,
    text: String,
): Boolean {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return false
    val sensitiveKey = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ClipDescription.EXTRA_IS_SENSITIVE
    } else {
        "android.content.extra.IS_SENSITIVE"
    }
    val clip = ClipData.newPlainText(label, text).apply {
        description.extras = PersistableBundle().apply {
            putBoolean(sensitiveKey, true)
        }
    }
    return runCatching {
        clipboard.setPrimaryClip(clip)
        true
    }.getOrDefault(false)
}

private fun copyDiagnosticMessageToClipboard(
    context: Context,
    text: String,
): Boolean = copySensitiveTextToClipboard(
    context = context,
    label = "GeoSweep Diagnostic Message",
    text = DiagnosticsLogger.sanitizeSensitiveText(text),
)

private fun exportRedactedDiagnosticsLog(
    context: Context,
    diagnosticsLogger: DiagnosticsLogger,
    state: DiagnosticsUiState,
): Boolean = copySensitiveTextToClipboard(
    context = context,
    label = "GeoSweep Redacted Diagnostics",
    text = formatRedactedDiagnosticsLog(diagnosticsLogger, state),
)

private fun shareRedactedDiagnosticsLog(
    context: Context,
    diagnosticsLogger: DiagnosticsLogger,
    state: DiagnosticsUiState,
): Boolean {
    val text = formatRedactedDiagnosticsLog(diagnosticsLogger, state)
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "GeoSweep Redacted Diagnostics")
        putExtra(Intent.EXTRA_TEXT, text)
    }
    val chooser = Intent.createChooser(sendIntent, "Share Redacted Diagnostics").apply {
        if (context !is android.app.Activity) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
    return runCatching {
        context.startActivity(chooser)
        true
    }.getOrDefault(false)
}

private fun clearEphemeralCaches(
    context: Context,
    cacheStats: CacheStatsTracker,
): String {
    val httpCleared = cacheStats.clearAllLayerCaches().success
    val tileDirCleared = runCatching {
        OfflineCacheManager.clearEphemeralTileCache(context)
    }.getOrDefault(false)
    if (AppServicesContainer.isInitialized) {
        runCatching { AppServicesContainer.temporalFrameCache.clear() }
    }
    return if (httpCleared || tileDirCleared) {
        "Ephemeral radar cache cleared; saved offline basemaps preserved."
    } else {
        "Unable to clear ephemeral cache."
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
                                        .fillMaxHeight()
                                        .padding(vertical = 6.dp)
                                        .testTag("cache_metrics_and_bar_${layer.layerId}"),
                                    verticalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("cache_metrics_row_${layer.layerId}")
                                            .semantics(mergeDescendants = true) {},
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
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
                                    LinearProgressIndicator(
                                        progress = { hitRateFraction },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("cache_progress_${layer.layerId}"),
                                        color = colors.accentPrimary,
                                        trackColor = colors.borderSubtle.copy(alpha = 0.4f),
                                    )
                                }
                                OutlinedButton(
                                    onClick = { onClearLayerCache(layer.layerId) },
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, colors.borderSubtle),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("cache_clear_btn_${layer.layerId}"),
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
