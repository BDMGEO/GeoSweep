package com.geoauto.app.ui.diagnostics

import com.geoauto.app.map.PerfSectionStats
import com.geoauto.app.networking.LayerCacheStats
import com.geoauto.app.networking.TileTrafficSnapshot
import com.geoauto.app.temporal.TimeSliceHealthUiState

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
    val serviceConfigured: Boolean = false,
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
