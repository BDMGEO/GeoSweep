package com.geoauto.app.location

import android.location.Location
import androidx.core.location.LocationCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class DiagnosticsGnssMonitorTest {
    @Test
    fun nmeaSanitizationKeepsDiagnosticsAndRemovesPositionFields() {
        val gga = sanitizeNmeaCoordinates("\$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*47")
        assertEquals("\$GPGGA,123519,,,,,1,08,0.9,545.4,M,46.9,M,,", gga)

        val rmc = sanitizeNmeaCoordinates("\$GPRMC,123519,A,4807.038,N,01131.000,E,022.4,084.4,230394,003.1,W*6A")
        assertFalse(rmc.contains("4807.038"))
        assertFalse(rmc.contains("01131.000"))
        assertTrue(rmc.contains(",A,,,,,022.4,"))
    }

    @Test
    fun locationTelemetryReportsMockAltitudeAndMslSeparation() {
        val location = Location("gps").apply {
            latitude = 40.0
            longitude = -105.0
            altitude = 1_650.0
            setMslAltitudeMeters(1_600.0)
            setMslAltitudeAccuracyMeters(2f)
            verticalAccuracyMeters = 3f
        }
        LocationCompat.setMock(location, true)

        val telemetry = locationTelemetry(location)
        assertTrue(telemetry.isMock)
        assertEquals("gps", telemetry.provider)
        assertEquals(1_650.0, telemetry.altitudeM!!, 0.001)
        assertEquals(1_600.0, telemetry.mslAltitudeM!!, 0.001)
        assertEquals(50.0, telemetry.geoidSeparationM!!, 0.001)
        assertEquals(3f, telemetry.verticalAccuracyM!!, 0.001f)
    }
}
