package com.geoauto.app.format

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Shared pure-JVM UTC date/time and storage-size formatters.
 */
object Formatters {
    private const val BYTES_PER_KB = 1024.0
    private const val BYTES_PER_MB = 1024.0 * 1024.0
    private const val BYTES_PER_GB = 1024.0 * 1024.0 * 1024.0

    val UTC_HH_MM: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm", Locale.US).withZone(ZoneOffset.UTC)

    val UTC_HH_MM_Z: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm'Z'", Locale.US).withZone(ZoneOffset.UTC)

    val UTC_ISO_SECONDS: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).withZone(ZoneOffset.UTC)

    val UTC_ISO_MILLIS: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).withZone(ZoneOffset.UTC)

    val UTC_COMPACT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMddHHmm", Locale.US).withZone(ZoneOffset.UTC)

    fun formatUtcMillis(timestampMillis: Long): String =
        runCatching { UTC_ISO_MILLIS.format(Instant.ofEpochMilli(timestampMillis)) }
            .getOrDefault(timestampMillis.toString())

    /** Formats a byte count as megabytes with 2 decimal places (e.g., `12.34 MB`). */
    fun formatMegabytes(bytes: Long): String {
        val mb = bytes.coerceAtLeast(0L) / BYTES_PER_MB
        return "${"%.2f".format(Locale.US, mb)} MB"
    }

    /** Formats a byte count using compact decimal MB (1 decimal place, e.g., `4.5 MB` or `0.0 MB`). */
    fun formatMegabytesShort(bytes: Long): String {
        val mb = bytes.coerceAtLeast(0L) / BYTES_PER_MB
        return "${"%.1f".format(Locale.US, mb)} MB"
    }

    /** Formats a byte count into a human-friendly unit (`B`, `KB`, `MB`, or `GB`). */
    fun formatStorageSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe >= BYTES_PER_GB -> String.format(Locale.US, "%.1f GB", safe / BYTES_PER_GB)
            safe >= BYTES_PER_MB -> String.format(Locale.US, "%.1f MB", safe / BYTES_PER_MB)
            safe >= BYTES_PER_KB -> String.format(Locale.US, "%.0f KB", safe / BYTES_PER_KB)
            else -> "$safe B"
        }
    }
}
