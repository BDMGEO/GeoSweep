package com.geoauto.app.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

enum class GnssConstellation(val label: String) {
    GPS("GPS"),
    GALILEO("Galileo"),
    GLONASS("GLONASS"),
    BEIDOU("BeiDou"),
    QZSS("QZSS"),
    SBAS("SBAS"),
    NAVIC("NavIC"),
    OTHER("Other"),
    ;
    companion object {
        fun fromCompat(type: Int) = when (type) {
            android.location.GnssStatus.CONSTELLATION_GPS -> GPS
            android.location.GnssStatus.CONSTELLATION_GALILEO -> GALILEO
            android.location.GnssStatus.CONSTELLATION_GLONASS -> GLONASS
            android.location.GnssStatus.CONSTELLATION_BEIDOU -> BEIDOU
            android.location.GnssStatus.CONSTELLATION_QZSS -> QZSS
            android.location.GnssStatus.CONSTELLATION_SBAS -> SBAS
            android.location.GnssStatus.CONSTELLATION_IRNSS -> NAVIC
            else -> OTHER
        }
    }
}

data class ConstellationStats(val constellation: GnssConstellation, val visibleCount: Int, val usedInFixCount: Int)

sealed interface GnssMonitorState {
    data object FinePermissionRequired : GnssMonitorState
    data object HardwareUnavailable : GnssMonitorState
    data object LocationDisabled : GnssMonitorState
    data object Standby : GnssMonitorState
    data object CallbackFailed : GnssMonitorState
    data class Active(
        val visibleTotal: Int,
        val usedInFixTotal: Int,
        val ttffMillis: Int?,
        val meanUsedCn0DbHz: Float?,
        val constellations: List<ConstellationStats>,
        val updatedAtRealtimeMs: Long,
        val signals: List<GnssSignal> = emptyList(),
        val sessionStartedAtMs: Long? = null,
    ) : GnssMonitorState
}

class GnssStatusMonitor(context: Context) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val handler = Handler(Looper.getMainLooper())
    fun hasFinePermission() = ContextCompat.checkSelfPermission(
        appContext,
        Manifest.permission.ACCESS_FINE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun observeGnssStatus(): Flow<GnssMonitorState> = callbackFlow {
        if (!hasFinePermission()) {
            trySend(GnssMonitorState.FinePermissionRequired)
            close()
            return@callbackFlow
        }
        if (!LocationManagerCompat.hasProvider(manager, LocationManager.GPS_PROVIDER)) {
            trySend(GnssMonitorState.HardwareUnavailable)
            close()
            return@callbackFlow
        }
        if (!runCatching { manager.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)) {
            trySend(GnssMonitorState.LocationDisabled)
            close()
            return@callbackFlow
        }
        trySend(GnssMonitorState.Standby)
        var ttff: Int? = GnssSessionTtff.currentMillis
        val callback = object : android.location.GnssStatus.Callback() {
            override fun onStarted() {
                ttff = GnssSessionTtff.currentMillis
                trySend(GnssMonitorState.Standby)
            }
            override fun onStopped() { ttff = null; trySend(GnssMonitorState.Standby) }
            override fun onFirstFix(ttffMillis: Int) {
                ttff = ttffMillis
            }
            override fun onSatelliteStatusChanged(status: android.location.GnssStatus) {
                val visible = linkedMapOf<GnssConstellation, Int>()
                val used = linkedMapOf<GnssConstellation, Int>()
                var cn0 = 0f; var cn0Count = 0; var usedTotal = 0
                val signals = ArrayList<GnssSignal>(status.satelliteCount)
                for (i in 0 until status.satelliteCount) {
                    val constellation = GnssConstellation.fromCompat(status.getConstellationType(i))
                    val usedInFix = status.usedInFix(i)
                    visible[constellation] = (visible[constellation] ?: 0) + 1
                    if (usedInFix) {
                        used[constellation] = (used[constellation] ?: 0) + 1; usedTotal++
                        status.getCn0DbHz(i).takeIf { it.isFinite() && it > 0f }?.let { cn0 += it; cn0Count++ }
                    }
                    signals += GnssSignal(
                        constellation = constellation.name,
                        svid = status.getSvid(i),
                        cn0DbHz = status.getCn0DbHz(i),
                        elevationDeg = status.getElevationDegrees(i),
                        azimuthDeg = status.getAzimuthDegrees(i),
                        used = usedInFix,
                        carrierHz = if (status.hasCarrierFrequencyHz(i)) status.getCarrierFrequencyHz(i) else null,
                        basebandDbHz = if (
                            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R &&
                            status.hasBasebandCn0DbHz(i)
                        ) {
                            status.getBasebandCn0DbHz(i)
                        } else null,
                        hasEphemeris = status.hasEphemerisData(i),
                        hasAlmanac = status.hasAlmanacData(i),
                        codeType = if (android.os.Build.VERSION.SDK_INT >= 37 && status.hasCodeType(i)) {
                            status.getCodeType(i)
                        } else {
                            null
                        },
                    )
                }
                val stats = visible.keys.map { ConstellationStats(it, visible[it] ?: 0, used[it] ?: 0) }
                trySend(
                    GnssMonitorState.Active(
                        visibleTotal = status.satelliteCount,
                        usedInFixTotal = usedTotal,
                        ttffMillis = ttff,
                        meanUsedCn0DbHz = if (cn0Count == 0) null else cn0 / cn0Count,
                        constellations = stats,
                        updatedAtRealtimeMs = SystemClock.elapsedRealtime(),
                        signals = signals,
                        sessionStartedAtMs = GnssSessionTtff.startedAtMs,
                    ),
                )
            }
        }
        val registered = runCatching {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                manager.registerGnssStatusCallback(ContextCompat.getMainExecutor(appContext), callback)
            } else {
                manager.registerGnssStatusCallback(callback, handler)
            }
        }.getOrDefault(false)
        if (!registered) { trySend(GnssMonitorState.CallbackFailed); close(); return@callbackFlow }
        awaitClose { runCatching { manager.unregisterGnssStatusCallback(callback) } }
    }
}

/** TTFF belongs to the receiver session, not the diagnostics sheet subscription. */
internal object GnssSessionTtff {
    @Volatile var currentMillis: Int? = null
        private set

    fun record(ttffMillis: Int) { currentMillis = ttffMillis.takeIf { it >= 0 } }
    @Volatile var startedAtMs: Long? = null
        private set

    fun start() {
        currentMillis = null
        startedAtMs = SystemClock.elapsedRealtime()
    }

    fun reset() {
        currentMillis = null
        startedAtMs = null
    }
}

/** Lightweight callback held with the shared foreground location lease. */
class GnssSessionTracker(context: Context) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val handler = Handler(Looper.getMainLooper())
    private var callback: androidx.core.location.GnssStatusCompat.Callback? = null

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (callback != null || ContextCompat.checkSelfPermission(
                appContext, Manifest.permission.ACCESS_FINE_LOCATION,
            ) != PackageManager.PERMISSION_GRANTED ||
            !LocationManagerCompat.hasProvider(manager, LocationManager.GPS_PROVIDER)
        ) return false
        GnssSessionTtff.start()
        val next = object : androidx.core.location.GnssStatusCompat.Callback() {
            override fun onStarted() { GnssSessionTtff.start() }
            override fun onStopped() { GnssSessionTtff.reset() }
            override fun onFirstFix(ttffMillis: Int) { GnssSessionTtff.record(ttffMillis) }
        }
        val registered = runCatching {
            LocationManagerCompat.registerGnssStatusCallback(manager, next, handler)
        }.getOrDefault(false)
        if (registered) callback = next else GnssSessionTtff.reset()
        return registered
    }

    fun stop() {
        callback?.let { runCatching { LocationManagerCompat.unregisterGnssStatusCallback(manager, it) } }
        callback = null
        GnssSessionTtff.reset()
    }
}
