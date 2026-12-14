package com.geoauto.app.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsAboutExportHardeningTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun readsMultipleFilesWithinCapWithoutTruncation() {
        val f1 = tempFolder.newFile("track_1.geojsonl").apply { writeText("""{"type":"Feature","id":1}""") }
        val f2 = tempFolder.newFile("track_2.geojsonl").apply { writeText("""{"type":"Feature","id":2}""") }

        val export = readBoundedDriveTracksPayload(listOf(f1, f2), maxBytes = 1024)
        assertFalse(export.truncated)
        assertEquals(
            """{"type":"Feature","id":1}""" + "\n" + """{"type":"Feature","id":2}""",
            export.payload,
        )
    }

    @Test
    fun capsLargeTrackPayloadAtLimitAndMarksTruncated() {
        val bigFile = tempFolder.newFile("track_big.geojsonl").apply {
            writeText("a".repeat(MAX_CLIPBOARD_TRACK_EXPORT_BYTES + 4096))
        }

        val export = readBoundedDriveTracksPayload(listOf(bigFile))
        assertTrue(export.truncated)
        assertEquals(MAX_CLIPBOARD_TRACK_EXPORT_BYTES, export.bytesRead)
        assertEquals(MAX_CLIPBOARD_TRACK_EXPORT_BYTES, export.payload.length)
    }

    @Test
    fun handlesEmptyFilesCleanly() {
        val empty = tempFolder.newFile("empty.geojsonl")
        val export = readBoundedDriveTracksPayload(listOf(empty))
        assertFalse(export.truncated)
        assertEquals("", export.payload)
        assertEquals(0, export.bytesRead)
    }
}
