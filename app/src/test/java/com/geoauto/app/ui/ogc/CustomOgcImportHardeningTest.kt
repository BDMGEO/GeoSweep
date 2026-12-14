package com.geoauto.app.ui.ogc

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CustomOgcImportHardeningTest {

    @Test
    fun acceptsPayloadsUpTo64KiB() {
        assertNull(validateImportPayloadLength(""))
        assertNull(validateImportPayloadLength("a".repeat(MAX_IMPORT_PAYLOAD_CHARS)))
    }

    @Test
    fun rejectsPayloadsExceeding64KiB() {
        assertNotNull(validateImportPayloadLength("a".repeat(MAX_IMPORT_PAYLOAD_CHARS + 1)))
    }
}
