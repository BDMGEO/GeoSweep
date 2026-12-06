package app.geosweep

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.PowerManager
import app.geosweep.ogc.FairUseBackoffInterceptor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Cache
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

enum class ThermalTier(val phoneMaxFps: Int, val autoMaxFps: Int, val allowPlayback: Boolean) {
    NOMINAL(60, 30, true),
    MODERATE(30, 30, true),
    SEVERE(15, 15, false),
    CRITICAL(0, 0, false),
}

class SurfacePriorityArbiter {
    private val _isCarSurfaceActive = MutableStateFlow(false)
    val isCarSurfaceActive: StateFlow<Boolean> = _isCarSurfaceActive.asStateFlow()

    fun setCarSurfaceActive(active: Boolean) {
        _isCarSurfaceActive.value = active
    }

    fun shouldPausePhoneGlLoop(phoneIsStopped: Boolean): Boolean =
        phoneIsStopped && _isCarSurfaceActive.value
}

class AppServicesContainer(val appContext: Context) {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val safeModeGuard = CrashLoopSafeModeGuard(appContext)
    val surfacePriorityArbiter = SurfacePriorityArbiter()

    private val _thermalTier = MutableStateFlow(ThermalTier.NOMINAL)
    val thermalTier: StateFlow<ThermalTier> = _thermalTier.asStateFlow()

    // ADR-003: Strict Tier-1 (persistent offline) vs. Tier-2 (ephemeral LRU) separation
    val tier1BasemapsDir: File = File(appContext.filesDir, "basemaps").apply { mkdirs() }
    val tier2TileCacheDir: File = File(appContext.cacheDir, "ogc_tiles").apply { mkdirs() }
    val driveLogsDir: File = File(appContext.filesDir, "drive_tracks").apply { mkdirs() }

    val fairUseInterceptor = FairUseBackoffInterceptor()

    // D-05 / Pillar 4 / S-26: Single shared OkHttpClient across MapLibre, EDR, and Widgets
    val sharedHttpClient: OkHttpClient by lazy {
        val dispatcher = Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 6
        }
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .cache(Cache(tier2TileCacheDir, 250L * 1024L * 1024L))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header("User-Agent", "GeoSweep/${BuildConfig.VERSION_NAME} (+https://geosweep.app; support@geosweep.app)")
                    .build()
                chain.proceed(req)
            }
            .addInterceptor(fairUseInterceptor)
            .build()
    }

    // D-06: Reference-counted location lifecycle across Phone + Car
    private val locationConsumers = AtomicInteger(0)

    fun acquireLocationUpdates(onStart: () -> Unit) {
        if (locationConsumers.incrementAndGet() == 1) onStart()
    }

    fun releaseLocationUpdates(onStop: () -> Unit) {
        val remaining = locationConsumers.decrementAndGet().coerceAtLeast(0)
        if (remaining == 0) {
            locationConsumers.set(0)
            onStop()
        }
    }

    fun startSystemMonitors() {
        registerNetworkHandoffEviction()
        registerThermalListener()
    }

    // S-26: Evict stale HTTP/2 sockets across Wi-Fi <-> 5G (NAT64) <-> Tailscale VPN handoffs
    private fun registerNetworkHandoffEviction() {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                sharedHttpClient.connectionPool.evictAll()
            }

            override fun onLost(network: Network) {
                sharedHttpClient.connectionPool.evictAll()
            }
        })
    }

    private fun registerThermalListener() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val pm = appContext.getSystemService(PowerManager::class.java) ?: return
        pm.addThermalStatusListener { status ->
            _thermalTier.value = when (status) {
                PowerManager.THERMAL_STATUS_NONE,
                PowerManager.THERMAL_STATUS_LIGHT -> ThermalTier.NOMINAL
                PowerManager.THERMAL_STATUS_MODERATE -> ThermalTier.MODERATE
                PowerManager.THERMAL_STATUS_SEVERE -> ThermalTier.SEVERE
                else -> ThermalTier.CRITICAL
            }
        }
    }
}
