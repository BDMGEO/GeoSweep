package com.geoauto.app.diagnostics

import com.geoauto.app.geo.GeoPoint
import android.content.Context
import androidx.core.content.edit
import com.geoauto.app.ogc.RotatingGeoJsonlLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** Persistence seam for the opt-in local drive-track logging toggle (off by default). */
interface DriveTrackPreferenceStore {
    fun isEnabled(): Boolean
    fun setEnabled(enabled: Boolean)
}

class SharedPreferencesDriveTrackPreferenceStore(context: Context) : DriveTrackPreferenceStore {
    private val prefs = context.applicationContext
        .getSharedPreferences("geoauto_drive_track_prefs", Context.MODE_PRIVATE)

    override fun isEnabled(): Boolean = prefs.getBoolean(KEY_OPT_IN_ENABLED, false)

    override fun setEnabled(enabled: Boolean) {
        prefs.edit(commit = true) {
            putBoolean(KEY_OPT_IN_ENABLED, enabled)
        }
    }

    private companion object {
        const val KEY_OPT_IN_ENABLED = "opt_in_enabled"
    }
}

data class DriveTrackLoggingState(
    val enabled: Boolean = false,
    val fileCount: Int = 0,
    val totalBytes: Long = 0L,
)

/**
 * Opt-in controller around [RotatingGeoJsonlLogger].
 *
 * Disabled by default. When enabled by the user, writes local RFC 8142 `.geojsonl` files
 * under app-private `filesDir/drive_tracks` (excluded from Android backups).
 */
class DriveTrackLoggingController(
    private val logDir: File,
    private val preferenceStore: DriveTrackPreferenceStore,
    maxBytesPerFile: Long = DEFAULT_MAX_BYTES_PER_FILE,
    private val clockEpochMs: () -> Long = System::currentTimeMillis,
) {
    private val logger = RotatingGeoJsonlLogger(
        logDir = logDir,
        maxBytesPerFile = maxBytesPerFile,
        clockEpochMs = clockEpochMs,
    )

    private var lastStateRefreshEpochMs: Long = Long.MIN_VALUE
    private val _state = MutableStateFlow(readStateLocked(force = true))
    val state: StateFlow<DriveTrackLoggingState> = _state.asStateFlow()

    @Synchronized
    fun setEnabled(enabled: Boolean) {
        preferenceStore.setEnabled(enabled)
        _state.value = readStateLocked(force = true)
    }

    @Synchronized
    fun recordLocationIfOptedIn(
        latitude: Double,
        longitude: Double,
        bearingDegrees: Float,
        speedMps: Float,
        timestampEpochMs: Long = clockEpochMs(),
    ): Boolean {
        if (!preferenceStore.isEnabled()) return false
        if (!GeoPoint.inBounds(latitude, longitude)) return false

        val properties = JSONObject().put("timestampEpochMs", timestampEpochMs)
        if (bearingDegrees.isFinite()) {
            properties.put("bearingDegrees", bearingDegrees.toDouble())
        }
        if (speedMps.isFinite()) {
            properties.put("speedMps", speedMps.toDouble())
        }
        val feature = JSONObject()
            .put("type", "Feature")
            .put("properties", properties)
            .put(
                "geometry",
                JSONObject()
                    .put("type", "Point")
                    .put("coordinates", JSONArray().put(longitude).put(latitude))
            )

        val wrote = try {
            logger.appendFeatureLine(feature.toString())
            true
        } catch (_: IOException) {
            false
        }
        if (wrote) {
            val nowMs = clockEpochMs()
            val files = listTrackFiles()
            if (lastStateRefreshEpochMs == Long.MIN_VALUE ||
                files.size != _state.value.fileCount ||
                nowMs - lastStateRefreshEpochMs >= STATE_REFRESH_INTERVAL_MS ||
                nowMs < lastStateRefreshEpochMs
            ) {
                lastStateRefreshEpochMs = nowMs
                _state.value = DriveTrackLoggingState(
                    enabled = preferenceStore.isEnabled(),
                    fileCount = files.size,
                    totalBytes = files.sumOf { it.length() },
                )
            }
        }
        return wrote
    }

    @Synchronized
    fun deleteAllTracks(): Int {
        val allFiles = logDir.listFiles()?.toList().orEmpty()
        var deleted = 0
        for (file in allFiles) {
            if (file.isFile && file.delete()) deleted++
        }
        if (logDir.exists() && logDir.listFiles().isNullOrEmpty()) {
            logDir.delete()
        }
        _state.value = readStateLocked(force = true)
        return deleted
    }

    private fun readStateLocked(force: Boolean = false): DriveTrackLoggingState {
        if (force) {
            lastStateRefreshEpochMs = clockEpochMs()
        }
        val files = listTrackFiles()
        return DriveTrackLoggingState(
            enabled = preferenceStore.isEnabled(),
            fileCount = files.size,
            totalBytes = files.sumOf { it.length() },
        )
    }

    private fun listTrackFiles(): List<File> =
        logDir.listFiles { file -> file.isFile && file.name.endsWith(".geojsonl") }
            ?.toList()
            .orEmpty()

    companion object {
        const val DEFAULT_MAX_BYTES_PER_FILE = 10L * 1024L * 1024L
        private const val STATE_REFRESH_INTERVAL_MS = 10_000L
    }
}
