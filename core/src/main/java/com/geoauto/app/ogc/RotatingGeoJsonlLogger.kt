package com.geoauto.app.ogc

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files

/**
 * Append-only RFC 8142 GeoJSON Text Sequence (.geojsonl) writer with bounded size rotation
 * and retention pruning. Distinct from the in-memory metadata-only DiagnosticsLogger.
 * Writes are flushed to the OS page cache via [FileOutputStream] (not `fsync`'d per line).
 */
class RotatingGeoJsonlLogger(
    private val logDir: File,
    private val maxBytesPerFile: Long = 10L * 1024L * 1024L,
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
    private val maxRotatedFiles: Int = DEFAULT_MAX_ROTATED_FILES,
    private val maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
) {
    init {
        require(maxBytesPerFile > 0L) { "maxBytesPerFile must be positive" }
        require(maxRotatedFiles >= 0) { "maxRotatedFiles must be non-negative" }
        require(maxTotalBytes > 0L) { "maxTotalBytes must be positive" }
    }

    @Synchronized
    fun appendFeatureLine(featureJson: String): File {
        val singleLine = featureJson
            .replace("\r", " ")
            .replace("\n", " ")
            .replace("\u001e", " ")
            .trim()
        // RFC 8142 record separator (0x1E) + Feature JSON + LF
        val recordBytes = "\u001e$singleLine\n".encodeToByteArray()
        require(recordBytes.size.toLong() <= maxTotalBytes) { "Record exceeds maxTotalBytes" }
        logDir.mkdirs()
        val activeFile = File(logDir, ACTIVE_FILE_NAME)
        if (activeFile.exists() && activeFile.length() > 0L &&
            (activeFile.length() >= maxBytesPerFile || activeFile.length() + recordBytes.size > maxBytesPerFile)
        ) {
            rotateActiveFileLocked(activeFile)
            pruneRotatedFilesLocked(activeFile)
        }
        FileOutputStream(activeFile, true).use { stream ->
            stream.write(recordBytes)
            stream.flush()
        }
        pruneRotatedFilesLocked(activeFile)
        return activeFile
    }

    private fun rotateActiveFileLocked(activeFile: File) {
        val timestamp = clockEpochMs()
        var target = File(logDir, "$ROTATED_PREFIX$timestamp$FILE_SUFFIX")
        var collisionCounter = 1
        while (target.exists()) {
            target = File(logDir, "${ROTATED_PREFIX}${timestamp}_$collisionCounter$FILE_SUFFIX")
            collisionCounter++
        }
        runCatching {
            Files.move(activeFile.toPath(), target.toPath())
        }.onFailure {
            // Avoid unbounded active file growth if move fails.
            runCatching { activeFile.delete() }
        }
    }

    private fun pruneRotatedFilesLocked(activeFile: File) {
        val rotated = logDir.listFiles { file ->
            file.isFile &&
                file.name.startsWith(ROTATED_PREFIX) &&
                file.name.endsWith(FILE_SUFFIX) &&
                file.name != ACTIVE_FILE_NAME
        }
            ?.sortedWith(
                compareBy<File>(
                    { parseRotatedOrderKey(it.name)?.first ?: it.lastModified() },
                    { parseRotatedOrderKey(it.name)?.second ?: 0 },
                    { it.name }
                )
            )
            ?.let { ArrayDeque(it) }
            ?: return

        var totalBytes = (if (activeFile.isFile) activeFile.length() else 0L) +
            rotated.sumOf { it.length() }

        while (rotated.isNotEmpty() && (rotated.size > maxRotatedFiles || totalBytes > maxTotalBytes)) {
            val oldest = rotated.removeFirst()
            val oldestLength = oldest.length()
            if (oldest.delete()) {
                totalBytes = (totalBytes - oldestLength).coerceAtLeast(0L)
            }
        }
    }

    private fun parseRotatedOrderKey(fileName: String): Pair<Long, Int>? {
        val stem = fileName.removePrefix(ROTATED_PREFIX).removeSuffix(FILE_SUFFIX)
        val parts = stem.split('_')
        val timestamp = parts.getOrNull(0)?.toLongOrNull() ?: return null
        val counter = parts.getOrNull(1)?.toIntOrNull() ?: 0
        return timestamp to counter
    }

    companion object {
        private const val ACTIVE_FILE_NAME = "drive_track_active.geojsonl"
        private const val ROTATED_PREFIX = "drive_track_"
        private const val FILE_SUFFIX = ".geojsonl"
        const val DEFAULT_MAX_ROTATED_FILES = 5
        const val DEFAULT_MAX_TOTAL_BYTES = 50L * 1024L * 1024L
    }
}
