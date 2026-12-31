package com.geoauto.app.ogc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileInputStream

class RotatingGeoJsonlLoggerCoverageTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun appendsToExistingEmptyAndUnderCapActiveFileWithoutRotating() {
        val dir = tempFolder.newFolder("under-cap")
        val preExistingEmpty = File(dir, "drive_track_active.geojsonl")
        assertTrue(preExistingEmpty.createNewFile())
        assertEquals(0L, preExistingEmpty.length())

        val logger = RotatingGeoJsonlLogger(
            logDir = dir,
            maxBytesPerFile = 200L
        )
        val activeAfterFirst = logger.appendFeatureLine("""{"id":1}""")
        val activeAfterSecond = logger.appendFeatureLine("""{"id":2}""")

        assertEquals(preExistingEmpty, activeAfterFirst)
        assertEquals(preExistingEmpty, activeAfterSecond)
        val lines = activeAfterSecond.readText(Charsets.UTF_8)
            .split('\n')
            .filter { it.isNotEmpty() }
        assertEquals(2, lines.size)
        val rotated = dir.listFiles { f -> f.name != "drive_track_active.geojsonl" }.orEmpty()
        assertEquals(0, rotated.size)
    }

    @Test
    fun rotationMoveFailureFallsBackWithoutThrowing() {
        val dir = tempFolder.newFolder("move-failure")
        val logger = RotatingGeoJsonlLogger(
            logDir = dir,
            maxBytesPerFile = 20L,
            clockEpochMs = { 10_000L }
        )
        val activeFile = logger.appendFeatureLine("""{"id":1,"pad":"0123456789"}""")
        assertTrue(activeFile.length() >= 20L)

        val lockStream = FileInputStream(activeFile)
        dir.setWritable(false)
        try {
            val resultFile = logger.appendFeatureLine("""{"id":2,"pad":"0123456789"}""")
            assertEquals(activeFile, resultFile)
            assertTrue(resultFile.exists())
        } finally {
            dir.setWritable(true)
            lockStream.close()
        }

        val rotated = File(dir, "drive_track_10000.geojsonl")
        assertFalse(rotated.exists())
    }

    @Test
    fun pruneIgnoresDirectoriesAndNonMatchingFilesAndTieBreaksEqualOrderKeys() {
        val dir = tempFolder.newFolder("prune-filter-tiebreak")
        val subDir = File(dir, "drive_track_subdir.geojsonl")
        assertTrue(subDir.mkdir())
        val wrongPrefix = File(dir, "unrelated.geojsonl")
        wrongPrefix.writeText("keep-prefix\n", Charsets.UTF_8)
        val wrongSuffix = File(dir, "drive_track_100.bak")
        wrongSuffix.writeText("keep-suffix\n", Charsets.UTF_8)

        val alpha = File(dir, "drive_track_alpha.geojsonl").apply {
            writeText("alpha\n", Charsets.UTF_8)
            setLastModified(4_000L)
        }
        val beta = File(dir, "drive_track_beta.geojsonl").apply {
            writeText("beta\n", Charsets.UTF_8)
            setLastModified(4_000L)
        }
        val nonIntCounter = File(dir, "drive_track_6000_nonint.geojsonl").apply {
            writeText("nonint\n", Charsets.UTF_8)
            setLastModified(6_000L)
        }

        val logger = RotatingGeoJsonlLogger(
            logDir = dir,
            maxBytesPerFile = 1024L,
            maxRotatedFiles = 2,
            maxTotalBytes = 10_000L
        )
        logger.appendFeatureLine("""{"id":1}""")

        assertTrue(subDir.isDirectory)
        assertTrue(wrongPrefix.exists())
        assertTrue(wrongSuffix.exists())
        assertFalse(alpha.exists())
        assertTrue(beta.exists())
        assertTrue(nonIntCounter.exists())
    }

    @Test
    fun pruneHandlesUndeletableOldestFileAndUnreadableDirectory() {
        val dir = tempFolder.newFolder("prune-undeletable")
        val logger = RotatingGeoJsonlLogger(
            logDir = dir,
            maxBytesPerFile = 1024L,
            maxRotatedFiles = 0,
            maxTotalBytes = 10_000L
        )
        val activeFile = logger.appendFeatureLine("""{"id":1}""")
        val oldest = File(dir, "drive_track_1000.geojsonl").apply {
            writeText("locked-old\n", Charsets.UTF_8)
        }

        val lockStream = FileInputStream(oldest)
        dir.setWritable(false)
        try {
            logger.appendFeatureLine("""{"id":2}""")
        } finally {
            dir.setWritable(true)
            lockStream.close()
        }

        assertTrue(oldest.exists())
        assertTrue(activeFile.readText(Charsets.UTF_8).contains("\"id\":2"))

        val unreadableDir = tempFolder.newFolder("unreadable-dir")
        val unreadableLogger = RotatingGeoJsonlLogger(logDir = unreadableDir)
        val unreadableActive = unreadableLogger.appendFeatureLine("""{"id":1}""")
        unreadableDir.setReadable(false)
        try {
            unreadableLogger.appendFeatureLine("""{"id":2}""")
        } finally {
            unreadableDir.setReadable(true)
        }
        assertTrue(unreadableActive.readText(Charsets.UTF_8).contains("\"id\":2"))
    }
}
