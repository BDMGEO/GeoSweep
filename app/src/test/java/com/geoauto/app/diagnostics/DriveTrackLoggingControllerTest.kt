package com.geoauto.app.diagnostics

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DriveTrackLoggingControllerTest {

    private class InMemoryPreferenceStore(private var enabled: Boolean = false) : DriveTrackPreferenceStore {
        override fun isEnabled(): Boolean = enabled
        override fun setEnabled(enabled: Boolean) {
            this.enabled = enabled
        }
    }

    @Test
    fun disabledByDefaultWritesNothingToDisk() {
        val dir = Files.createTempDirectory("drive_tracks_off").toFile()
        try {
            val controller = DriveTrackLoggingController(dir, InMemoryPreferenceStore(false))
            assertFalse(controller.state.value.enabled)
            assertFalse(controller.recordLocationIfOptedIn(39.0707, -75.5602, 90f, 12.5f, 1_700_000_000_000L))
            assertEquals(0, controller.state.value.fileCount)
            assertEquals(0L, controller.state.value.totalBytes)
            assertTrue(dir.listFiles().isNullOrEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun enabledControllerWritesRfc8142GeoJsonlRotatesAndDeletesAll() {
        val dir = Files.createTempDirectory("drive_tracks_on").toFile()
        try {
            var tick = 1_700_000_000_000L
            val controller = DriveTrackLoggingController(
                logDir = dir,
                preferenceStore = InMemoryPreferenceStore(false),
                maxBytesPerFile = 90L,
                clockEpochMs = { tick++ },
            )

            controller.setEnabled(true)
            assertTrue(controller.state.value.enabled)
            assertTrue(controller.recordLocationIfOptedIn(39.0707, -75.5602, 45f, 10f, 1_700_000_000_001L))
            assertTrue(controller.recordLocationIfOptedIn(39.0800, -75.5700, 46f, 11f, 1_700_000_000_002L))

            assertTrue(controller.state.value.fileCount >= 2)
            assertTrue(controller.state.value.totalBytes > 0L)

            val activeText = File(dir, "drive_track_active.geojsonl").readText()
            assertTrue(activeText.startsWith("\u001e"))
            val featureJson = JSONObject(activeText.trim().removePrefix("\u001e"))
            assertEquals("Feature", featureJson.getString("type"))
            val coords = featureJson.getJSONObject("geometry").getJSONArray("coordinates")
            assertEquals(-75.5700, coords.getDouble(0), 0.0001)
            assertEquals(39.0800, coords.getDouble(1), 0.0001)

            val deleted = controller.deleteAllTracks()
            assertTrue(deleted >= 2)
            assertEquals(0, controller.state.value.fileCount)
            assertEquals(0L, controller.state.value.totalBytes)
            assertFalse(dir.exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
