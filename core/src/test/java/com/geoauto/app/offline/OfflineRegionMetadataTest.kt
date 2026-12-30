package com.geoauto.app.offline

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class OfflineRegionMetadataTest {
    @Test fun roundTripAndStyleMigrationPreserveSchedulerFields() {
        val bytes = OfflineRegionMetadata.encode("North", "abc.json", "old", 18L, 2048L, false)
        val extended = JSONObject(bytes.decodeToString()).put("extra", 7).toString().encodeToByteArray()
        val migrated = OfflineRegionMetadata.decode(1, extended).withStyleUrl("new")
        assertEquals(7, JSONObject(migrated.decodeToString()).getInt("extra"))
        val parsed = OfflineRegionMetadata.decode(1, migrated)
        assertEquals("North", parsed.name)
        assertEquals("abc.json", parsed.styleFile)
        assertEquals("new", parsed.styleUrl)
        assertEquals(18L, parsed.estimatedTiles)
        assertEquals(2048L, parsed.estimatedBytes)
        assertFalse(parsed.wifiOnly)
    }

    @Test fun malformedMetadataDefaultsToUnmetered() {
        val parsed = OfflineRegionMetadata.decode(17, byteArrayOf())
        assertTrue(parsed.wifiOnly)
        assertEquals("Offline region 17", parsed.name)
        assertNull(parsed.styleUrl)
        assertEquals(0L, parsed.estimatedBytes)
    }
}
