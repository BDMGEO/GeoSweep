package com.geoauto.app.format

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class FormattersTest {
    @Test
    fun byteFormattersProduceExpectedLabels() {
        assertEquals("0.00 MB", Formatters.formatMegabytes(-10L))
        assertEquals("1.50 MB", Formatters.formatMegabytes((1.5 * 1024 * 1024).toLong()))
        assertEquals("1.5 MB", Formatters.formatMegabytesShort((1.5 * 1024 * 1024).toLong()))
        assertEquals("512 B", Formatters.formatStorageSize(512L))
        assertEquals("2 KB", Formatters.formatStorageSize(2048L))
        assertEquals("2.0 MB", Formatters.formatStorageSize(2L * 1024 * 1024))
        assertEquals("1.5 GB", Formatters.formatStorageSize((1.5 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun utcFormattersFormatEpochCorrectly() {
        val epoch = Instant.parse("2026-12-28T05:06:07.890Z")
        assertEquals("05:06", Formatters.UTC_HH_MM.format(epoch))
        assertEquals("05:06Z", Formatters.UTC_HH_MM_Z.format(epoch))
        assertEquals("2026-12-28T05:06:07Z", Formatters.UTC_ISO_SECONDS.format(epoch))
        assertEquals("2026-12-28T05:06:07.890Z", Formatters.formatUtcMillis(epoch.toEpochMilli()))
        assertEquals("202612280506", Formatters.UTC_COMPACT.format(epoch))
    }
}
