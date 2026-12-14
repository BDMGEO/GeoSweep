package com.geoauto.app.ui.offline

import org.junit.Assert.assertEquals
import org.junit.Test

class OfflineRegionNameHardeningTest {

    @Test
    fun capsRegionNameInputAt64Characters() {
        val longName = "R".repeat(120)
        assertEquals(MAX_OFFLINE_REGION_NAME_LENGTH, sanitizeRegionNameInput(longName).length)
        assertEquals("Delaware Coast", sanitizeRegionNameInput("Delaware Coast"))
    }

    @Test
    fun trimsAndCapsRegionNameBeforeSave() {
        val padded = "   " + "A".repeat(80) + "   "
        val normalized = normalizeRegionNameForSave(padded)
        assertEquals(MAX_OFFLINE_REGION_NAME_LENGTH, normalized.length)
        assertEquals("A".repeat(MAX_OFFLINE_REGION_NAME_LENGTH), normalized)
        assertEquals("", normalizeRegionNameForSave("    "))
    }
}
