package app.geosweep.ogc

import java.io.File

/**
 * S-25: Crash-safe RFC 8142 GeoJSON Text Sequence (.geojsonl) writer with automatic size rotation.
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
            val archived = File(logDir, "drive_track_${clockEpochMs()}.geojsonl")
            activeFile.renameTo(archived)
        }
        val singleLine = featureJson.replace("", " ").replace("
", " ").trim()
        // RFC 8142 record separator (0x1E) + Feature JSON + LF
        activeFile.appendText("$singleLine
")
        return activeFile
    }
}
