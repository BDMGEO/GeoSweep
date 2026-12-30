package com.geoauto.app.ui.offline

import com.geoauto.app.format.Formatters

import android.content.Context
import android.net.ConnectivityManager
import android.os.StatFs
import com.geoauto.app.offline.OfflineBounds
import com.geoauto.app.offline.OfflineCacheManager
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs

internal const val MAX_OFFLINE_REGION_NAME_LENGTH = 64

internal fun buildOfflineBoundsGeoJson(bounds: OfflineBounds?): String {
    val features = JSONArray()
    if (bounds != null) {
        val ring = JSONArray()
            .put(JSONArray().put(bounds.west).put(bounds.north))
            .put(JSONArray().put(bounds.east).put(bounds.north))
            .put(JSONArray().put(bounds.east).put(bounds.south))
            .put(JSONArray().put(bounds.west).put(bounds.south))
            .put(JSONArray().put(bounds.west).put(bounds.north))
        val geometry = JSONObject()
            .put("type", "Polygon")
            .put("coordinates", JSONArray().put(ring))
        val feature = JSONObject()
            .put("type", "Feature")
            .put("properties", JSONObject())
            .put("geometry", geometry)
        features.put(feature)
    }
    return JSONObject()
        .put("type", "FeatureCollection")
        .put("features", features)
        .toString()
}

internal fun readAvailableBasemapBytes(context: Context): Long = runCatching {
    val dir = OfflineCacheManager.persistentBasemapsDir(context).apply { mkdirs() }
        .takeIf { it.exists() } ?: context.applicationContext.filesDir
    StatFs(dir.path).availableBytes
}.getOrDefault(0L)

internal fun isNetworkMeteredOrOffline(context: Context): Boolean {
    val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java) ?: return false
    val active = cm.activeNetwork ?: return true
    return cm.isActiveNetworkMetered
}

internal fun formatViewportBoundsLabel(bounds: OfflineBounds): String {
    val latCenter = (bounds.south + bounds.north) / 2.0
    val lonCenter = (bounds.west + bounds.east) / 2.0
    val latHem = if (latCenter >= 0) "N" else "S"
    val lonHem = if (lonCenter >= 0) "E" else "W"
    return String.format(
        Locale.US,
        "%.2f°%s, %.2f°%s",
        abs(latCenter),
        latHem,
        abs(lonCenter),
        lonHem,
    )
}

internal fun sanitizeRegionNameInput(raw: String): String =
    raw.take(MAX_OFFLINE_REGION_NAME_LENGTH)

internal fun normalizeRegionNameForSave(raw: String): String =
    raw.trim().take(MAX_OFFLINE_REGION_NAME_LENGTH)

internal fun suggestRegionName(bounds: OfflineBounds?, index: Int): String =
    if (bounds != null) {
        "Viewport ${formatViewportBoundsLabel(bounds)}"
    } else {
        "Offline Region $index"
    }

internal fun formatStorageMegabytes(bytes: Long): String {
    val mb = bytes.coerceAtLeast(0L) / (1024.0 * 1024.0)
    return if (mb >= 10.0) {
        String.format(Locale.US, "%.0f MB", mb)
    } else {
        Formatters.formatMegabytesShort(bytes)
    }
}

internal fun formatStorageSize(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    val gb = safe / (1024.0 * 1024.0 * 1024.0)
    return if (gb >= 1.0) {
        Formatters.formatStorageSize(safe)
    } else {
        formatStorageMegabytes(safe)
    }
}
