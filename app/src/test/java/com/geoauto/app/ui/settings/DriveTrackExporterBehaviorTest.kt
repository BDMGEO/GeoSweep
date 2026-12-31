package com.geoauto.app.ui.settings

import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import com.geoauto.app.diagnostics.DriveTrackLoggingState
import com.geoauto.app.format.Formatters
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class DriveTrackExporterBehaviorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var logDir: File

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        logDir = File(app.filesDir, "drive_tracks")
        logDir.deleteRecursively()
    }

    @After
    fun tearDown() {
        logDir.deleteRecursively()
    }

    @Test
    fun readBoundedDriveTracksPayload_skipsMissingFilesAndDirectories() {
        val missing = File(tempFolder.root, "does_not_exist.geojsonl")
        val directory = tempFolder.newFolder("nested_dir.geojsonl")
        val valid = tempFolder.newFile("valid.geojsonl").apply {
            writeText("""{"type":"Feature","id":7}""")
        }

        val export = readBoundedDriveTracksPayload(listOf(missing, directory, valid), maxBytes = 256)
        assertFalse(export.truncated)
        assertEquals("""{"type":"Feature","id":7}""", export.payload)
        assertEquals(valid.length().toInt(), export.bytesRead)
    }

    @Test
    fun readBoundedDriveTracksPayload_handlesZeroAndNegativeCaps() {
        val emptyFile = tempFolder.newFile("empty.geojsonl")
        val nonEmptyFile = tempFolder.newFile("non_empty.geojsonl").apply { writeText("abc") }

        val emptyAtZero = readBoundedDriveTracksPayload(listOf(emptyFile), maxBytes = 0)
        assertFalse(emptyAtZero.truncated)
        assertEquals("", emptyAtZero.payload)
        assertEquals(0, emptyAtZero.bytesRead)

        val nonEmptyAtZero = readBoundedDriveTracksPayload(listOf(nonEmptyFile), maxBytes = 0)
        assertTrue(nonEmptyAtZero.truncated)
        assertEquals("", nonEmptyAtZero.payload)
        assertEquals(0, nonEmptyAtZero.bytesRead)

        val negativeCap = readBoundedDriveTracksPayload(listOf(nonEmptyFile), maxBytes = -100)
        assertTrue(negativeCap.truncated)
        assertEquals(0, negativeCap.bytesRead)
    }

    @Test
    fun readBoundedDriveTracksPayload_truncatesAcrossFileBoundariesAndExactSeparatorLimit() {
        val first = tempFolder.newFile("a.geojsonl").apply { writeText("12345") }
        val second = tempFolder.newFile("b.geojsonl").apply { writeText("67890") }

        // Cap equals first file size exactly -> stops before reading second file, marks truncated
        val exactFirstCap = readBoundedDriveTracksPayload(listOf(first, second), maxBytes = 5)
        assertTrue(exactFirstCap.truncated)
        assertEquals("12345", exactFirstCap.payload)
        assertEquals(5, exactFirstCap.bytesRead)

        // Cap = first + 1 -> newline separator alone would hit cap (output.size() + 1 >= cap)
        val noRoomAfterNewline = readBoundedDriveTracksPayload(listOf(first, second), maxBytes = 6)
        assertTrue(noRoomAfterNewline.truncated)
        assertEquals("12345", noRoomAfterNewline.payload)
        assertEquals(5, noRoomAfterNewline.bytesRead)

        // Cap = first + 3 -> writes newline + 2 bytes of second file, then truncates
        val partialSecond = readBoundedDriveTracksPayload(listOf(first, second), maxBytes = 8)
        assertTrue(partialSecond.truncated)
        assertEquals("12345\n67", partialSecond.payload)
        assertEquals(8, partialSecond.bytesRead)

        // Exact fit across single file -> not truncated
        val exactSingle = readBoundedDriveTracksPayload(listOf(first), maxBytes = 5)
        assertFalse(exactSingle.truncated)
        assertEquals("12345", exactSingle.payload)
    }

    @Test
    fun readBoundedDriveTracksPayload_handlesMultiBufferFileWithoutTruncationAndTrimsWhitespace() {
        val largeContent = "x".repeat(12 * 1024)
        val multiChunk = tempFolder.newFile("chunked.geojsonl").apply {
            writeText("  $largeContent  \n")
        }

        val exactFit = readBoundedDriveTracksPayload(listOf(multiChunk), maxBytes = multiChunk.length().toInt())
        assertFalse(exactFit.truncated)
        assertEquals(largeContent, exactFit.payload)
        assertEquals(multiChunk.length().toInt(), exactFit.bytesRead)

        val whitespaceOnly = tempFolder.newFile("spaces.geojsonl").apply { writeText("   \n\t  ") }
        val trimmed = readBoundedDriveTracksPayload(listOf(whitespaceOnly), maxBytes = 128)
        assertFalse(trimmed.truncated)
        assertEquals("", trimmed.payload)
    }

    @Test
    fun exportDriveTracksToClipboard_reportsEmptyAndMissingStorageStates() {
        val app = RuntimeEnvironment.getApplication()

        assertEquals(
            "No local drive-track files recorded yet.",
            exportDriveTracksToClipboard(app, DriveTrackLoggingState(enabled = false, fileCount = 0)),
        )

        // Non-zero state but missing directory
        assertEquals(
            "No local drive-track files found in storage.",
            exportDriveTracksToClipboard(app, DriveTrackLoggingState(enabled = true, fileCount = 1)),
        )

        // Directory exists with only non-.geojsonl file and a directory ending in .geojsonl
        logDir.mkdirs()
        File(logDir, "notes.txt").writeText("ignored")
        File(logDir, "subdir.geojsonl").mkdirs()
        assertEquals(
            "No local drive-track files found in storage.",
            exportDriveTracksToClipboard(app, DriveTrackLoggingState(enabled = true, fileCount = 1)),
        )

        // Only whitespace/empty .geojsonl file
        File(logDir, "empty.geojsonl").writeText("   \n")
        assertEquals(
            "Local drive-track files are empty.",
            exportDriveTracksToClipboard(app, DriveTrackLoggingState(enabled = true, fileCount = 1)),
        )
    }

    @Test
    fun exportDriveTracksToClipboard_copiesSortedTracksWithSensitiveExtra() {
        val app = RuntimeEnvironment.getApplication()
        logDir.mkdirs()
        File(logDir, "track_02.geojsonl").writeText("""{"type":"Feature","id":2}""")
        File(logDir, "track_01.geojsonl").writeText("""{"type":"Feature","id":1}""")
        File(logDir, "ignored.json").writeText("""{"ignored":true}""")

        val message = exportDriveTracksToClipboard(
            app,
            DriveTrackLoggingState(enabled = true, fileCount = 2, totalBytes = 64L),
        )

        assertTrue(message.startsWith("Copied 2 track file(s) ("))
        assertTrue(message.endsWith(") to clipboard."))

        val clipboard = app.getSystemService(ClipboardManager::class.java)
        val clip = clipboard?.primaryClip
        assertNotNull(clip)
        assertEquals("GeoSweep Drive Tracks (.geojsonl)", clip!!.description.label)
        assertTrue(clip.description.extras?.getBoolean(EXTRA_IS_SENSITIVE, false) == true)
        assertEquals(
            """{"type":"Feature","id":1}""" + "\n" + """{"type":"Feature","id":2}""",
            clip.getItemAt(0).text.toString(),
        )
    }

    @Test
    fun exportDriveTracksToClipboard_capsLargePayloadAt256KbAndReportsTruncation() {
        val app = RuntimeEnvironment.getApplication()
        logDir.mkdirs()
        File(logDir, "track_a.geojsonl").writeText("A".repeat(200 * 1024))
        File(logDir, "track_b.geojsonl").writeText("B".repeat(200 * 1024))

        val message = exportDriveTracksToClipboard(
            app,
            DriveTrackLoggingState(enabled = true, fileCount = 2, totalBytes = 400L * 1024L),
        )

        assertEquals(
            "Copied first ${formatTrackBytes(MAX_CLIPBOARD_TRACK_EXPORT_BYTES.toLong())} of 2 track file(s) to clipboard (capped at 256 KB).",
            message,
        )

        val clipboard = app.getSystemService(ClipboardManager::class.java)
        val copiedText = clipboard?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        assertEquals(MAX_CLIPBOARD_TRACK_EXPORT_BYTES, copiedText.length)
        assertTrue(clipboard?.primaryClip?.description?.extras?.getBoolean(EXTRA_IS_SENSITIVE) == true)
    }

    @Test
    fun exportDriveTracksToClipboard_returnsErrorWhenClipboardServiceUnavailable() {
        val app = RuntimeEnvironment.getApplication()
        logDir.mkdirs()
        File(logDir, "track_01.geojsonl").writeText("""{"type":"Feature","id":1}""")

        val noClipboardContext = object : ContextWrapper(app) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.CLIPBOARD_SERVICE) null else super.getSystemService(name)
        }

        val message = exportDriveTracksToClipboard(
            noClipboardContext,
            DriveTrackLoggingState(enabled = true, fileCount = 1, totalBytes = 32L),
        )
        assertEquals("Unable to access clipboard to export tracks.", message)
    }

    @Test
    fun formatTrackBytes_formatsZeroKilobytesAndMegabytes() {
        assertEquals("0.0 MB", formatTrackBytes(-500L))
        assertEquals("0.0 MB", formatTrackBytes(0L))
        assertEquals("0.5 KB", formatTrackBytes(512L))
        assertEquals("1.0 KB", formatTrackBytes(1024L))
        assertEquals("50.0 KB", formatTrackBytes(51_200L))
        assertEquals(
            Formatters.formatMegabytesShort(256L * 1024L),
            formatTrackBytes(256L * 1024L),
        )
        assertEquals("1.5 MB", formatTrackBytes(1_572_864L))
    }
}
