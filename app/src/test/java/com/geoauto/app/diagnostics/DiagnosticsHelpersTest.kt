package com.geoauto.app.diagnostics

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsHelpersTest {
    @Test
    fun httpDiagnosticsAreBoundedAndRedactQueryValues() {
        val logger = DiagnosticsLogger(capacity = 2)
        logger.record(1, "GET", "https://user:secret@example.test/a?token=secret", 200, 8)
        logger.record(2, "GET", "https://example.test/b?key=private", 500, 9)
        logger.record(3, "POST", "https://example.test/c", 204, 10)

        val events = logger.recentEvents()
        assertEquals(2, events.size)
        assertEquals(2L, events.first().timestampMillis)
        assertTrue(events.joinToString { it.url }.contains("[REDACTED]"))
        assertTrue(events.all { !it.url.contains("private") && !it.url.contains("secret") })
    }

    @Test
    fun trackGeoJsonContainsCoordinatesAndNumericEdrSamples() {
        val recorder = TrackRecorder()
        recorder.record(
            TrackSample(
                timestampMillis = 1234,
                longitude = -122.0,
                latitude = 47.0,
                edrValues = mapOf("temperature" to 280.5)
            )
        )
        val feature = JSONObject(recorder.exportGeoJson())
            .getJSONArray("features")
            .getJSONObject(0)
        assertEquals(-122.0, feature.getJSONObject("geometry").getJSONArray("coordinates").getDouble(0), 0.0)
        assertEquals(47.0, feature.getJSONObject("geometry").getJSONArray("coordinates").getDouble(1), 0.0)
        assertEquals(280.5, feature.getJSONObject("properties").getDouble("temperature"), 0.0)
    }
}
