package com.geoauto.app.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.GnssMeasurementsEvent
import android.location.GnssMeasurement
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

data class GnssCapabilitySummary(
    val rawMeasurements: Boolean = false,
    val navigationMessages: Boolean = false,
    val antennaInfo: Boolean = false,
    val satelliteBlocklist: Boolean = false,
    val correlationVectors: Boolean = false,
    val measurementCorrections: Boolean = false,
    val satellitePvt: Boolean = false,
    val lowPowerMode: Boolean = false,
    val accumulatedDeltaRangeCapability: Int? = null,
    val signalTypes: List<String> = emptyList(),
    val engineRestartAfterPowerModeChange: Boolean = false,
)

data class GnssMeasurementSummary(
    val satelliteCount: Int,
    val constellationCounts: Map<String, Int>,
    val meanCn0DbHz: Float?,
    val meanBasebandCn0DbHz: Float?,
    val carrierFrequenciesHz: List<Float>,
    val clockBiasNs: Double?,
    val clockDriftNsPerSecond: Double?,
    val clockTimeNanos: Long,
    val clockFullBiasNanos: Long?,
    val clockLeapSeconds: Int?,
    val clockBiasUncertaintyNs: Double?,
    val clockDiscontinuityCount: Int?,
    val multipathSatellites: Set<Pair<String, Int>>,
    val cycleSlips: Int,
    val resets: Int,
    val halfCyclesResolved: Int,
    val interSignalBiasNs: Double?,
    val agcDb: List<Double>,
    val receivedAtRealtimeMs: Long,
)

data class GnssDiagnosticsState(
    val capabilities: GnssCapabilitySummary = GnssCapabilitySummary(),
    val measurement: GnssMeasurementSummary? = null,
    val latestNmea: String? = null,
    val updatedAtRealtimeMs: Long = 0L,
    val nmea: NmeaSummary? = null,
    val integrity: GnssIntegrityTelemetry = GnssIntegrityTelemetry(),
)

data class NmeaSummary(
    val sentenceType: String,
    val fixQuality: Int? = null,
    val fixMode: Int? = null,
    val satellitesUsed: Int? = null,
    val hdop: Double? = null,
    val pdop: Double? = null,
    val vdop: Double? = null,
    val altitudeM: Double? = null,
    val geoidSeparationM: Double? = null,
)

data class LocationTelemetry(
    val provider: String?,
    val isMock: Boolean,
    val altitudeM: Double?,
    val mslAltitudeM: Double?,
    val geoidSeparationM: Double?,
    val verticalAccuracyM: Float?,
    val ageMs: Long,
    val fixElapsedMs: Long,
    val cadenceHz: Double? = null,
    val speedMps: Float?,
    val speedAccuracyMps: Float?,
    val bearingDeg: Float?,
    val bearingAccuracyDeg: Float?,
    val mslAltitudeAccuracyM: Float?,
)

@Suppress("MagicNumber", "CyclomaticComplexMethod", "MaxLineLength")
fun locationTelemetry(location: android.location.Location): LocationTelemetry {
    val altitude = location.altitude.takeIf { location.hasAltitude() && it.isFinite() }
    val msl = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && location.hasMslAltitude()) {
        location.mslAltitudeMeters.takeIf { it.isFinite() }
    } else null
    return LocationTelemetry(
        provider = location.provider,
        isMock = androidx.core.location.LocationCompat.isMock(location),
        altitudeM = altitude,
        mslAltitudeM = msl,
        geoidSeparationM = if (altitude != null && msl != null) altitude - msl else null,
        verticalAccuracyM = if (location.hasVerticalAccuracy()) {
            location.verticalAccuracyMeters.takeIf { it.isFinite() }
        } else null,
        fixElapsedMs = location.elapsedRealtimeNanos / 1_000_000L,
        ageMs = (android.os.SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos)
            .coerceAtLeast(0L) / 1_000_000L,
        speedMps = location.speed.takeIf { location.hasSpeed() && it.isFinite() },
        speedAccuracyMps = if (location.hasSpeedAccuracy()) {
            location.speedAccuracyMetersPerSecond.takeIf { it.isFinite() }
        } else null,
        bearingDeg = location.bearing.takeIf { location.hasBearing() && it.isFinite() },
        bearingAccuracyDeg = if (location.hasBearingAccuracy()) {
            location.bearingAccuracyDegrees.takeIf { it.isFinite() }
        } else null,
        mslAltitudeAccuracyM = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            location.hasMslAltitudeAccuracy()) {
            location.mslAltitudeAccuracyMeters.takeIf { it.isFinite() }
        } else null,
    )
}

/** On-demand raw receiver instrumentation. The callback registrations end with collection. */
class DiagnosticsGnssMonitor(context: Context) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val altitudeConverter by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            android.location.altitude.AltitudeConverter()
        } else null
    }
    @SuppressLint("MissingPermission")
    @Suppress("MagicNumber", "ReturnCount", "MaxLineLength")
    private fun independentFix(provider: String): IntegrityPositionFix? {
        val location = runCatching { manager.getLastKnownLocation(provider) }.getOrNull() ?: return null
        val elapsed = location.elapsedRealtimeNanos / 1_000_000L
        if (android.os.SystemClock.elapsedRealtime() - elapsed !in 0L..30_000L) return null
        return IntegrityPositionFix(
            location.provider, location.latitude, location.longitude,
            location.accuracy.takeIf { location.hasAccuracy() }, elapsed,
            androidx.core.location.LocationCompat.isMock(location),
        )
    }

    suspend fun convertLocationAltitude(location: android.location.Location): LocationTelemetry =
        withContext(Dispatchers.IO) {
            val converted = android.location.Location(location)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                && converted.hasAltitude() && !converted.hasMslAltitude()) {
                runCatching { altitudeConverter?.addMslAltitudeToLocation(appContext, converted) }
            }
            locationTelemetry(converted)
        }

    @SuppressLint("MissingPermission")
    @Suppress("MagicNumber", "LongMethod", "CyclomaticComplexMethod", "MaxLineLength")
    fun observeDiagnostics(fullTracking: Boolean = false): Flow<GnssDiagnosticsState> = callbackFlow {
        if (ContextCompat.checkSelfPermission(
                appContext, Manifest.permission.ACCESS_FINE_LOCATION,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            trySend(GnssDiagnosticsState())
            close()
            return@callbackFlow
        }
        if (!runCatching { manager.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)) {
            close()
            return@callbackFlow
        }
        val capabilities = readCapabilities()
        // Serialize raw and NMEA callbacks away from the map and Compose render thread.
        val worker = HandlerThread("GeoSweep GNSS diagnostics").apply { start() }
        val handler = Handler(worker.looper)
        var latestNmea: String? = null
        var latestNmeaSummary: NmeaSummary? = null
        var latestMeasurement: GnssMeasurementSummary? = null
        var latestIntegrity = GnssIntegrityTelemetry()
        val rfHistory = ArrayDeque<GnssRfSample>()
        var previousClock: GnssClockSample? = null
        var previousNavigationOffsetMs: Double? = null
        var measurementCallback: GnssMeasurementsEvent.Callback? = null
        trySend(GnssDiagnosticsState(capabilities = capabilities))

        if (capabilities.rawMeasurements || Build.VERSION.SDK_INT < 31) {
            val callback = object : GnssMeasurementsEvent.Callback() {
                @Suppress("MagicNumber", "LongMethod", "MaxLineLength", "DEPRECATION")
                @SuppressLint("Deprecated")
                override fun onGnssMeasurementsReceived(eventArgs: GnssMeasurementsEvent) {
                    val measurements = eventArgs.measurements
                    val counts = linkedMapOf<String, Int>()
                    var cn0Sum = 0.0
                    var cn0Count = 0
                    var basebandSum = 0.0
                    var basebandCount = 0
                    val carriers = mutableListOf<Float>()
                    val agc = mutableListOf<Double>()
                    val signalIntegrity = mutableListOf<GnssSignalIntegritySample>()
                    val reflections = mutableSetOf<Pair<String, Int>>()
                    val biases = mutableListOf<Double>()
                    var slips = 0
                    var resets = 0
                    var resolved = 0
                    measurements.forEach { measurement ->
                        val constellation = GnssConstellation.fromCompat(measurement.constellationType).name
                        counts[constellation] = (counts[constellation] ?: 0) + 1
                        measurement.cn0DbHz.takeIf { it.isFinite() && it > 0.0 }?.let {
                            cn0Sum += it; cn0Count++
                        }
                        if (Build.VERSION.SDK_INT >= 30 && measurement.hasBasebandCn0DbHz()) {
                            measurement.basebandCn0DbHz.takeIf { it.isFinite() && it > 0.0 }?.let {
                                basebandSum += it; basebandCount++
                            }
                        }
                        if (measurement.hasCarrierFrequencyHz()) carriers += measurement.carrierFrequencyHz
                        if (Build.VERSION.SDK_INT < 33 && measurement.hasAutomaticGainControlLevelDb()) {
                            measurement.automaticGainControlLevelDb.takeIf { it.isFinite() }?.let(agc::add)
                        }
                        val flags = measurement.accumulatedDeltaRangeState
                        if (flags and GnssMeasurement.ADR_STATE_CYCLE_SLIP != 0) slips++
                        if (flags and GnssMeasurement.ADR_STATE_RESET != 0) resets++
                        if (Build.VERSION.SDK_INT >= 28 && flags and GnssMeasurement.ADR_STATE_HALF_CYCLE_RESOLVED != 0) resolved++
                        if (Build.VERSION.SDK_INT >= 30 && measurement.hasFullInterSignalBiasNanos()) {
                            measurement.fullInterSignalBiasNanos.takeIf { it.isFinite() }?.let(biases::add)
                        }
                        if (measurement.multipathIndicator == GnssMeasurement.MULTIPATH_INDICATOR_DETECTED) {
                            reflections += constellation to measurement.svid
                        }
                        val adrValid = measurement.accumulatedDeltaRangeState and GnssMeasurement.ADR_STATE_VALID != 0
                        val phaseValid = adrValid &&
                            measurement.accumulatedDeltaRangeState and GnssMeasurement.ADR_STATE_CYCLE_SLIP == 0
                        signalIntegrity += GnssSignalIntegritySample(
                            adrValid = adrValid,
                            carrierPhaseValid = phaseValid,
                            multipathDetected = measurement.multipathIndicator == GnssMeasurement.MULTIPATH_INDICATOR_DETECTED,
                        )
                    }
                    if (Build.VERSION.SDK_INT >= 33) {
                        eventArgs.gnssAutomaticGainControls.forEach { gain ->
                            gain.levelDb.takeIf { it.isFinite() }?.let(agc::add)
                        }
                    }
                    val clock = eventArgs.clock
                    val receivedAt = android.os.SystemClock.elapsedRealtime()
                    val clockSample = GnssClockSample(
                        receivedAt,
                        clock.biasNanos.takeIf { clock.hasBiasNanos() },
                        clock.driftNanosPerSecond.takeIf { clock.hasDriftNanosPerSecond() },
                    )
                    val deliveryDelayMs = if (Build.VERSION.SDK_INT >= 29 && clock.hasElapsedRealtimeNanos()) {
                        (receivedAt - clock.elapsedRealtimeNanos / 1_000_000L).coerceAtLeast(0)
                    } else 0L
                    val navOffset = GnssIntegrity.navigationUtcOffsetMillis(
                        clock.timeNanos,
                        clock.fullBiasNanos.takeIf { clock.hasFullBiasNanos() },
                        clock.biasNanos.takeIf { clock.hasBiasNanos() },
                        clock.leapSecond.takeIf { clock.hasLeapSecond() },
                        System.currentTimeMillis() - deliveryDelayMs,
                    )
                    val meanCn0 = if (cn0Count == 0) null else (cn0Sum / cn0Count).toFloat()
                    val meanAgc = agc.takeIf { it.isNotEmpty() }?.average()
                    rfHistory.addLast(GnssRfSample(receivedAt, meanCn0, meanAgc))
                    while (rfHistory.size > 12) rfHistory.removeFirst()
                    val integrity = GnssIntegrity.evaluate(
                        rfHistory = rfHistory.toList(),
                        previousClock = previousClock,
                        currentClock = clockSample,
                        previousNavigationUtcOffsetMs = previousNavigationOffsetMs,
                        currentNavigationUtcOffsetMs = navOffset,
                        signalSamples = signalIntegrity,
                        gpsFix = independentFix(LocationManager.GPS_PROVIDER),
                        networkFix = independentFix(LocationManager.NETWORK_PROVIDER),
                        nowElapsedRealtimeMs = receivedAt,
                    )
                    previousClock = clockSample
                    previousNavigationOffsetMs = navOffset
                    latestIntegrity = integrity
                    val summary = GnssMeasurementSummary(
                        satelliteCount = measurements.size,
                        constellationCounts = counts,
                        meanCn0DbHz = meanCn0,
                        meanBasebandCn0DbHz = if (basebandCount == 0) null else (basebandSum / basebandCount).toFloat(),
                        carrierFrequenciesHz = carriers,
                        clockBiasNs = clock.biasNanos.takeIf { clock.hasBiasNanos() },
                        clockDriftNsPerSecond = clock.driftNanosPerSecond.takeIf { clock.hasDriftNanosPerSecond() },
                        clockTimeNanos = clock.timeNanos,
                        clockFullBiasNanos = clock.fullBiasNanos.takeIf { clock.hasFullBiasNanos() },
                        clockLeapSeconds = clock.leapSecond.takeIf { clock.hasLeapSecond() },
                        clockBiasUncertaintyNs = clock.biasUncertaintyNanos.takeIf { clock.hasBiasUncertaintyNanos() },
                        clockDiscontinuityCount = clock.hardwareClockDiscontinuityCount,
                        multipathSatellites = reflections,
                        cycleSlips = slips,
                        resets = resets,
                        halfCyclesResolved = resolved,
                        interSignalBiasNs = biases.average().takeIf { it.isFinite() },
                        agcDb = agc,
                        receivedAtRealtimeMs = receivedAt,
                    )
                    latestMeasurement = summary
                    trySend(GnssDiagnosticsState(capabilities.copy(rawMeasurements = true), summary, latestNmea, summary.receivedAtRealtimeMs,
                        latestNmeaSummary, integrity))
                }
            }
            val registered = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val request = android.location.GnssMeasurementRequest.Builder()
                        .setFullTracking(fullTracking)
                        .build()
                    manager.registerGnssMeasurementsCallback(
                        request, java.util.concurrent.Executor { runnable -> handler.post(runnable) }, callback,
                    )
                } else {
                    manager.registerGnssMeasurementsCallback(callback, handler)
                }
            }.getOrDefault(false)
            if (registered) {
                measurementCallback = callback
            }
        }
        val nmeaListener = android.location.OnNmeaMessageListener { message, _ ->
            latestNmea = sanitizeNmeaCoordinates(message)
            parseNmeaSummary(message)?.let { sentence ->
                val previous = latestNmeaSummary
                latestNmeaSummary = when (sentence.sentenceType) {
                    "GSA" -> sentence.copy(fixQuality = previous?.fixQuality, satellitesUsed = previous?.satellitesUsed,
                        altitudeM = previous?.altitudeM, geoidSeparationM = previous?.geoidSeparationM)
                    "GGA" -> sentence.copy(fixMode = previous?.fixMode, pdop = previous?.pdop, vdop = previous?.vdop)
                    else -> previous
                }
            }
            trySend(GnssDiagnosticsState(capabilities.copy(rawMeasurements = capabilities.rawMeasurements || latestMeasurement != null), latestMeasurement, latestNmea,
                updatedAtRealtimeMs = android.os.SystemClock.elapsedRealtime(), nmea = latestNmeaSummary,
                integrity = latestIntegrity))
        }
        val nmeaRegistered = runCatching { manager.addNmeaListener(nmeaListener, handler) }.getOrDefault(false)
        awaitClose {
            measurementCallback?.let { runCatching { manager.unregisterGnssMeasurementsCallback(it) } }
            if (nmeaRegistered) runCatching { manager.removeNmeaListener(nmeaListener) }
            worker.quitSafely()
        }
    }

    @Suppress("ReturnCount", "MagicNumber", "MaxLineLength", "DEPRECATION")
    private fun readCapabilities(): GnssCapabilitySummary {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return GnssCapabilitySummary()
        val caps = runCatching { manager.gnssCapabilities }.getOrNull() ?: return GnssCapabilitySummary()
        return GnssCapabilitySummary(
            rawMeasurements = if (Build.VERSION.SDK_INT >= 31) caps.hasMeasurements() else true,
            navigationMessages = Build.VERSION.SDK_INT >= 31 && caps.hasNavigationMessages(),
            antennaInfo = if (Build.VERSION.SDK_INT >= 31) caps.hasAntennaInfo() else caps.hasGnssAntennaInfo(),
            satelliteBlocklist = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) caps.hasSatelliteBlocklist() else false,
            correlationVectors = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && caps.hasMeasurementCorrelationVectors(),
            measurementCorrections = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && caps.hasMeasurementCorrections(),
            satellitePvt = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && caps.hasSatellitePvt(),
            lowPowerMode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && caps.hasLowPowerMode(),
            accumulatedDeltaRangeCapability = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) caps.hasAccumulatedDeltaRange() else null,
            signalTypes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) caps.gnssSignalTypes.map { it.toString() } else emptyList(),
            engineRestartAfterPowerModeChange = Build.VERSION.SDK_INT >= 37 && caps.hasGnssEngineRestartAfterPowerModeChange(),
        )
    }
}

@Suppress("MagicNumber")
private fun parseNmeaSummary(message: String): NmeaSummary? {
    val fields = message.trim().substringBefore('*').split(',')
    val type = fields.firstOrNull().orEmpty().takeLast(3).takeIf { it.isNotBlank() } ?: return null
    fun int(index: Int) = fields.getOrNull(index)?.toIntOrNull()
    fun double(index: Int) = fields.getOrNull(index)?.toDoubleOrNull()?.takeIf { it.isFinite() }
    return when (type) {
        "GGA" -> NmeaSummary(type, fixQuality = int(6), satellitesUsed = int(7), hdop = double(8),
            altitudeM = double(9), geoidSeparationM = double(11))
        "GSA" -> NmeaSummary(type, fixMode = int(2), pdop = double(15), hdop = double(16), vdop = double(17))
        else -> NmeaSummary(type)
    }
}

/** Keeps sentence diagnostics while removing fields that can encode a precise position. */
@Suppress("MagicNumber")
internal fun sanitizeNmeaCoordinates(message: String): String {
    val sentence = message.trim()
    val fields = sentence.substringBefore('*').split(',').toMutableList()
    val type = fields.firstOrNull().orEmpty().takeLast(3)
    val coordinateFields = when (type) {
        "GGA" -> 2..5
        "RMC" -> 3..6
        "GLL" -> 1..4
        "GSA", "GSV", "VTG", "GST", "ZDA" -> IntRange.EMPTY
        else -> return "Unsupported sentence withheld"
    }
    coordinateFields.forEach { index -> if (index in fields.indices) fields[index] = "" }
    return fields.joinToString(",")
}
