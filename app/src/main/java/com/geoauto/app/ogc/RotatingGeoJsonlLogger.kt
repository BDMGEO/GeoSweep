package com.geoauto.app.ogc

import java.io.File

/**
 * Crash-safe RFC 8142 GeoJSON Text Sequence (.geojsonl) writer with size rotation.
 * Standalone and unwired; distinct from the in-memory metadata-only DiagnosticsLogger.
 */
class RotatingGeoJsonlLogger(
    private val logDir: File,
    private val maxBytesPerFile: Long = 10L * 1024L * 1024L,
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
) {
    @Synchronized
    fun appendFeatureLine(featureJson: String): File {
        logDir.mkdirs()
        val activeFile = File(logDir, "drive_track_active.geojsonl")
        if (activeFile.exists() && activeFile.length() >= maxBytesPerFile) {
            activeFile.renameTo(File(logDir, "drive_track_${clockEpochMs()}.geojsonl"))
        }
        val singleLine = featureJson.replace("\r", " ").replace("\n", " ").trim()
        // RFC 8142 record separator (0x1E) + Feature JSON + LF
        activeFile.appendText("\u001e$singleLine\n")
        return activeFile
    }
}
