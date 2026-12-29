package com.geoauto.app.ui.diagnostics

import com.geoauto.app.BuildConfig
import com.geoauto.app.catalog.CatalogSource
import com.geoauto.app.diagnostics.DiagnosticsLogger
import com.geoauto.app.format.Formatters
import com.geoauto.app.networking.LayerCacheStats
import com.geoauto.app.networking.NetworkStats
import com.geoauto.app.networking.NetworkTransport
import com.geoauto.app.networking.SharedOkHttpFactory
import kotlin.math.roundToInt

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

internal fun formatMegabytes(bytes: Long): String = Formatters.formatMegabytes(bytes)

internal fun formatBandwidth(downstreamKbps: Int, upstreamKbps: Int): String =
    if (downstreamKbps <= 0 && upstreamKbps <= 0) {
        "—"
    } else {
        "↓${formatKbps(downstreamKbps)} / ↑${formatKbps(upstreamKbps)}"
    }

internal fun formatKbps(kbps: Int): String =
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

internal fun formatEventTimestampUtc(timestampMillis: Long): String =
    Formatters.formatUtcMillis(timestampMillis)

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
