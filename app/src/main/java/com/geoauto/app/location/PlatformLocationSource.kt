package com.geoauto.app.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.location.LocationRequestCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** Location request cadence retained from the shipping session manager. */
enum class LocationPowerProfile(val intervalMs: Long, val minDistanceMeters: Float) {
    ACTIVE_HUD(ACTIVE_HUD_INTERVAL_MS, 0f),
    BALANCED(BALANCED_INTERVAL_MS, 0f),
}

private const val ACTIVE_HUD_INTERVAL_MS = 2_000L
private const val BALANCED_INTERVAL_MS = 10_000L

class PlatformLocationSource(context: Context) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    fun hasFinePermission(): Boolean = permitted(Manifest.permission.ACCESS_FINE_LOCATION)
    fun hasCoarsePermission(): Boolean = hasFinePermission() || permitted(Manifest.permission.ACCESS_COARSE_LOCATION)

    private fun permitted(permission: String) =
        ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun getBestLastKnownLocation(): Location? {
        if (!hasCoarsePermission()) return null
        var best: Location? = null
        for (provider in availableProviders()) {
            val location = runCatching { manager.getLastKnownLocation(provider) }.getOrNull() ?: continue
            if (isBetterLocation(location, best)) best = location
        }
        return best
    }

    @SuppressLint("MissingPermission")
    fun observeLocation(profile: LocationPowerProfile): Flow<Location> = callbackFlow {
        if (!hasCoarsePermission()) {
            close(SecurityException("Location permission was revoked"))
            return@callbackFlow
        }
        val providers = availableProviders().filter { provider ->
            provider != LocationManager.GPS_PROVIDER || hasFinePermission()
        }
        if (providers.isEmpty()) {
            close(IllegalStateException("No enabled permitted location provider"))
            return@callbackFlow
        }
        val quality = if (hasFinePermission()) {
            LocationRequestCompat.QUALITY_HIGH_ACCURACY
        } else {
            LocationRequestCompat.QUALITY_LOW_POWER
        }
        val request = LocationRequestCompat.Builder(profile.intervalMs)
            .setMinUpdateIntervalMillis(profile.intervalMs / 2)
            .setMinUpdateDistanceMeters(profile.minDistanceMeters)
            .setQuality(quality)
            .build()
        val fineAtRegistration = hasFinePermission()
        var best: Location? = null
        val listener = LocationListenerCompat { location ->
            if (!hasCoarsePermission() || fineAtRegistration != hasFinePermission()) {
                close(SecurityException("Location permission changed during tracking"))
            } else if (isBetterLocation(location, best)) {
                best = location
                trySend(location)
            }
        }
        val registered = mutableListOf<String>()
        for (provider in providers) {
            val ok = runCatching {
                LocationManagerCompat.requestLocationUpdates(
                    manager,
                    provider,
                    request,
                    ContextCompat.getMainExecutor(appContext),
                    listener,
                )
            }.isSuccess
            if (ok) registered += provider
        }
        if (registered.isEmpty()) {
            close(IllegalStateException("Location provider registration failed"))
            return@callbackFlow
        }
        awaitClose { runCatching { LocationManagerCompat.removeUpdates(manager, listener) } }
    }

    @SuppressLint("MissingPermission")
    fun selectedProviderNames(): List<String> = availableProviders().filter {
        it != LocationManager.GPS_PROVIDER || hasFinePermission()
    }

    private fun availableProviders(): List<String> {
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }
        return candidates.filter { provider ->
            LocationManagerCompat.hasProvider(manager, provider) &&
                runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
        }
    }

    companion object {
        private const val SIGNIFICANT_TIME_DELTA_NS = 20_000_000_000L
        private const val SIGNIFICANTLY_LESS_ACCURATE_METERS = 100f
        @Suppress("ReturnCount")
        fun isBetterLocation(candidate: Location, currentBest: Location?): Boolean {
            if (candidate.elapsedRealtimeNanos <= 0L) return false
            if (currentBest == null) return true
            val dt = candidate.elapsedRealtimeNanos - currentBest.elapsedRealtimeNanos
            val candidateAcc = if (candidate.hasAccuracy()) candidate.accuracy else Float.MAX_VALUE
            val currentAcc = if (currentBest.hasAccuracy()) currentBest.accuracy else Float.MAX_VALUE
            val accuracyDelta = candidateAcc - currentAcc
            val isSameProvider = candidate.provider == currentBest.provider
            return when {
                dt > SIGNIFICANT_TIME_DELTA_NS -> true
                dt < 0L -> false
                accuracyDelta < 0f -> true
                dt > 0L && accuracyDelta <= 0f -> true
                dt > 0L && isSameProvider && accuracyDelta <= SIGNIFICANTLY_LESS_ACCURATE_METERS -> true
                else -> false
            }
        }
    }
}
