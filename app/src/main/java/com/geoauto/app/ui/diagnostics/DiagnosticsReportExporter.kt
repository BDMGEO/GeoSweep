package com.geoauto.app.ui.diagnostics

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.diagnostics.DiagnosticsLogger
import com.geoauto.app.networking.CacheStatsTracker
import com.geoauto.app.offline.OfflineCacheManager

internal fun copySensitiveTextToClipboard(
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

internal fun copyDiagnosticMessageToClipboard(
    context: Context,
    text: String,
): Boolean = copySensitiveTextToClipboard(
    context = context,
    label = "GeoSweep Diagnostic Message",
    text = DiagnosticsLogger.sanitizeSensitiveText(text),
)

internal fun exportRedactedDiagnosticsLog(
    context: Context,
    diagnosticsLogger: DiagnosticsLogger,
    state: DiagnosticsUiState,
): Boolean = copySensitiveTextToClipboard(
    context = context,
    label = "GeoSweep Redacted Diagnostics",
    text = formatRedactedDiagnosticsLog(diagnosticsLogger, state),
)

internal fun shareRedactedDiagnosticsLog(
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

internal fun clearEphemeralCaches(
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
