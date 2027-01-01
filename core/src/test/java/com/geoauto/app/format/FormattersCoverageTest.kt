package com.geoauto.app.format

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class FormattersCoverageTest {
    @Test
    fun utcIsoMillisPropertyFormatsInstantDirectly() {
        val instant = Instant.parse("2026-12-28T05:06:07.890Z")
        assertEquals("2026-12-28T05:06:07.890Z", Formatters.UTC_ISO_MILLIS.format(instant))
    }

    @Test
    fun formatUtcMillisHandlesEpochAndLongExtremes() {
        assertEquals("1970-01-01T00:00:00.000Z", Formatters.formatUtcMillis(0L))
        assertEquals("1969-12-31T23:59:59.999Z", Formatters.formatUtcMillis(-1L))
        assertEquals("+292278994-08-17T07:12:55.807Z", Formatters.formatUtcMillis(Long.MAX_VALUE))
        assertEquals("+292275056-05-16T16:47:04.192Z", Formatters.formatUtcMillis(Long.MIN_VALUE))
    }
}
