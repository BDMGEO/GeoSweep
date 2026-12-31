package com.geoauto.app.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import com.geoauto.app.diagnostics.DriveTrackLoggingState
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale

internal fun readBoundedDriveTracksPayload(
    files: List<File>,
    maxBytes: Int = MAX_CLIPBOARD_TRACK_EXPORT_BYTES,
): BoundedTrackExport {
    val cap = maxBytes.coerceAtLeast(0)
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    var truncated = false

    for (file in files) {
        if (!file.isFile) continue
        val remainingBeforeFile = cap - output.size()
        if (remainingBeforeFile <= 0) {
            if (file.length() > 0L) {
                truncated = true
            }
            break
        }
        val wroteFile = runCatching {
            BufferedInputStream(file.inputStream()).use { input ->
                var wroteAnyForFile = false
                while (true) {
                    val remaining = cap - output.size()
                    if (remaining <= 0) {
                        if (input.read() != -1) {
                            truncated = true
                        }
                        break
                    }
                    val toRead = minOf(buffer.size, remaining)
                    val read = input.read(buffer, 0, toRead)
                    if (read <= 0) break
                    if (!wroteAnyForFile && output.size() > 0) {
                        if (output.size() + 1 >= cap) {
                            truncated = true
                            break
                        }
                        output.write('\n'.code)
                        val adjustedRead = minOf(read, cap - output.size())
                        output.write(buffer, 0, adjustedRead)
                        if (adjustedRead < read) {
                            truncated = true
                            break
                        }
                    } else {
                        output.write(buffer, 0, read)
                    }
                    wroteAnyForFile = true
                }
                wroteAnyForFile
            }
        }.getOrDefault(false)
        if (!wroteFile && truncated) break
    }

    val payload = output.toString(Charsets.UTF_8.name()).trim()
    return BoundedTrackExport(
        payload = payload,
        bytesRead = output.size(),
        truncated = truncated,
    )
}

internal fun exportDriveTracksToClipboard(
    context: Context,
    state: DriveTrackLoggingState,
): String {
    if (state.fileCount == 0) {
        return "No local drive-track files recorded yet."
    }
    val logDir = File(context.applicationContext.filesDir, "drive_tracks")
    val files = logDir.listFiles { file -> file.isFile && file.name.endsWith(".geojsonl") }
        ?.sortedBy { it.name }
        .orEmpty()
    if (files.isEmpty()) {
        return "No local drive-track files found in storage."
    }
    val export = readBoundedDriveTracksPayload(files)
    if (export.payload.isEmpty()) {
        return "Local drive-track files are empty."
    }
    val clipboard = context.getSystemService(ClipboardManager::class.java)
        ?: return "Unable to access clipboard to export tracks."
    val clip = ClipData.newPlainText("GeoSweep Drive Tracks (.geojsonl)", export.payload).apply {
        description.extras = PersistableBundle().apply {
            putBoolean(EXTRA_IS_SENSITIVE, true)
        }
    }
    val copied = runCatching { clipboard.setPrimaryClip(clip) }.isSuccess
    if (!copied) {
        return "Unable to copy drive tracks to clipboard."
    }
    return if (export.truncated) {
        "Copied first ${formatTrackBytes(export.bytesRead.toLong())} of ${files.size} track file(s) to clipboard (capped at 256 KB)."
    } else {
        "Copied ${files.size} track file(s) (${formatTrackBytes(export.bytesRead.toLong())}) to clipboard."
    }
}

internal fun formatTrackBytes(bytes: Long): String {
    val safeBytes = bytes.coerceAtLeast(0L)
    val mb = safeBytes / (1024.0 * 1024.0)
    return if (mb >= 0.1 || safeBytes == 0L) {
        com.geoauto.app.format.Formatters.formatMegabytesShort(safeBytes)
    } else {
        val kb = safeBytes / 1024.0
        String.format(Locale.US, "%.1f KB", kb)
    }
}
