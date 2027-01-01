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
import androidx.core.location.GnssStatusCompat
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
            GnssStatusCompat.CONSTELLATION_GPS -> GPS
            GnssStatusCompat.CONSTELLATION_GALILEO -> GALILEO
            GnssStatusCompat.CONSTELLATION_GLONASS -> GLONASS
            GnssStatusCompat.CONSTELLATION_BEIDOU -> BEIDOU
            GnssStatusCompat.CONSTELLATION_QZSS -> QZSS
            GnssStatusCompat.CONSTELLATION_SBAS -> SBAS
            GnssStatusCompat.CONSTELLATION_IRNSS -> NAVIC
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
        var ttff: Int? = null
        val callback = object : GnssStatusCompat.Callback() {
            override fun onStarted() { trySend(GnssMonitorState.Standby) }
            override fun onStopped() { ttff = null; trySend(GnssMonitorState.Standby) }
            override fun onFirstFix(ttffMillis: Int) { ttff = ttffMillis }
            override fun onSatelliteStatusChanged(status: GnssStatusCompat) {
                val visible = linkedMapOf<GnssConstellation, Int>()
                val used = linkedMapOf<GnssConstellation, Int>()
                var cn0 = 0f; var cn0Count = 0; var usedTotal = 0
                for (i in 0 until status.satelliteCount) {
                    val constellation = GnssConstellation.fromCompat(status.getConstellationType(i))
                    visible[constellation] = (visible[constellation] ?: 0) + 1
                    if (status.usedInFix(i)) {
                        used[constellation] = (used[constellation] ?: 0) + 1; usedTotal++
                        status.getCn0DbHz(i).takeIf { it.isFinite() && it > 0f }?.let { cn0 += it; cn0Count++ }
                    }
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
                    ),
                )
            }
        }
        val registered = runCatching {
            LocationManagerCompat.registerGnssStatusCallback(manager, callback, handler)
        }.getOrDefault(false)
        if (!registered) { trySend(GnssMonitorState.CallbackFailed); close(); return@callbackFlow }
        awaitClose { runCatching { LocationManagerCompat.unregisterGnssStatusCallback(manager, callback) } }
    }
}
