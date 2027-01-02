package com.geoauto.app.location

import android.Manifest
import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.location.OnNmeaMessageListener
import android.os.Build
import android.os.Handler
import androidx.core.location.LocationCompat
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowLocationManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class DiagnosticsGnssMonitorTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Test
    fun observeDiagnosticsWithoutPermissionEmitsEmptyStateAndCloses() = runBlocking {
        val states = DiagnosticsGnssMonitor(app).observeDiagnostics().toList()
        assertEquals(listOf(GnssDiagnosticsState()), states)
    }

    @Test
    fun observeDiagnosticsWhenLocationIsDisabledClosesWithoutTelemetry() = runBlocking {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val manager = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        Shadows.shadowOf(manager).setProviderEnabled(LocationManager.GPS_PROVIDER, false)

        assertTrue(DiagnosticsGnssMonitor(app).observeDiagnostics(fullTracking = true).toList().isEmpty())
    }

    @Test
    @Config(shadows = [NmeaCaptureShadowLocationManager::class])
    fun nmeaCallbackSanitizesPositionAndCarriesForwardGgaFields() = runBlocking {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val manager = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        Shadows.shadowOf(manager).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        NmeaCaptureShadowLocationManager.listener = null

        val states = Channel<GnssDiagnosticsState>(Channel.UNLIMITED)
        val job = launch { DiagnosticsGnssMonitor(app).observeDiagnostics().collect { states.trySend(it) } }
        try {
            kotlinx.coroutines.withTimeout(5000L) { states.receive() }
            val listener = NmeaCaptureShadowLocationManager.listener ?: error("NMEA listener was not registered")
            listener.onNmeaMessage("\$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*47", 1L)
            val first = kotlinx.coroutines.withTimeout(5000L) { states.receive() }
            assertFalse(first.latestNmea!!.contains("4807.038"))
            assertEquals("GGA", checkNotNull(first.nmea).sentenceType)
            assertEquals(1, first.nmea.fixQuality)
            assertEquals(8, first.nmea.satellitesUsed)
            assertEquals(545.4, first.nmea.altitudeM!!, 0.001)

            listener.onNmeaMessage("\$GPGSA,A,3,,,,,,,,,,,,,1.2,0.8,0.9*00", 2L)
            val second = kotlinx.coroutines.withTimeout(5000L) { states.receive() }
            assertEquals("GSA", checkNotNull(second.nmea).sentenceType)
            assertEquals(1, second.nmea.fixQuality)
            assertEquals(8, second.nmea.satellitesUsed)
            assertEquals(3, second.nmea.fixMode)
            assertEquals(1.2, second.nmea.pdop!!, 0.001)

            listener.onNmeaMessage("\$PTEST,secret*00", 3L)
            val unsupported = kotlinx.coroutines.withTimeout(5000L) { states.receive() }
            assertEquals("Unsupported sentence withheld", unsupported.latestNmea)
            assertEquals("GSA", unsupported.nmea!!.sentenceType)
        } finally {
            job.cancel()
            job.join()
        }
    }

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

    @Test
    fun locationTelemetryOmitsUnavailableAndNonFiniteMeasurements() {
        val location = Location("network").apply {
            elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos() + 5_000_000L
            speed = Float.NaN
        }
        val telemetry = locationTelemetry(location)
        assertEquals("network", telemetry.provider)
        assertEquals(null, telemetry.altitudeM)
        assertEquals(null, telemetry.mslAltitudeM)
        assertEquals(null, telemetry.geoidSeparationM)
        assertEquals(null, telemetry.speedMps)
        assertEquals(null, telemetry.bearingDeg)
        assertEquals(0L, telemetry.ageMs)
        assertEquals(null, telemetry.speedAccuracyMps)
        assertEquals(null, telemetry.bearingAccuracyDeg)
        assertEquals(null, telemetry.mslAltitudeAccuracyM)
    }

    @Test
    fun nmeaSanitizerHandlesOtherSupportedTypesAndUnknownInput() {
        assertEquals("\$GPGSA,A,3,,,,,,,,,,,,,1.2,0.8,0.9", sanitizeNmeaCoordinates("\$GPGSA,A,3,,,,,,,,,,,,,1.2,0.8,0.9*00"))
        assertEquals("\$GPGSV,2,1,08,", sanitizeNmeaCoordinates("\$GPGSV,2,1,08,*00"))
        assertEquals("\$GPVTG,1,T,2,M", sanitizeNmeaCoordinates("\$GPVTG,1,T,2,M*00"))
        assertEquals("\$GPGST,1,2,3", sanitizeNmeaCoordinates("\$GPGST,1,2,3*00"))
        assertEquals("\$GPZDA,1,2,3", sanitizeNmeaCoordinates("\$GPZDA,1,2,3*00"))
        assertEquals("Unsupported sentence withheld", sanitizeNmeaCoordinates("\$PTEST,secret,position*00"))
        assertEquals("Unsupported sentence withheld", sanitizeNmeaCoordinates("   "))
    }

    @Implements(LocationManager::class)
    class NmeaCaptureShadowLocationManager : ShadowLocationManager() {
        companion object { @Volatile var listener: OnNmeaMessageListener? = null }

        @Implementation(minSdk = Build.VERSION_CODES.N)
        override fun addNmeaListener(listener: OnNmeaMessageListener, handler: Handler): Boolean {
            NmeaCaptureShadowLocationManager.listener = listener
            return true
        }
    }
}
