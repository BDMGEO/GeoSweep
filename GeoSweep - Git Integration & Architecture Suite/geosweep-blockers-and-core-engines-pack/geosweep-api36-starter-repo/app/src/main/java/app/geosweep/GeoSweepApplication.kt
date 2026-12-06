package app.geosweep

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import app.geosweep.auto.CarHostValidationProvider
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil

/**
 * Implements CarHostValidationProvider so :feature-auto honors BOTH debug AND sideloadRelease
 * BuildConfig.ALLOW_ALL_CAR_HOSTS flags while keeping playRelease strictly allowlisted (Blocker 2).
 */
class GeoSweepApplication : Application(), CarHostValidationProvider {

    lateinit var services: AppServicesContainer
        private set

    var isSafeModeBoot: Boolean = false
        private set

    override val allowAllCarHosts: Boolean
        get() = BuildConfig.ALLOW_ALL_CAR_HOSTS

    override fun onCreate() {
        super.onCreate()
        services = AppServicesContainer(applicationContext)
        isSafeModeBoot = services.safeModeGuard.onAppStart()

        if (isSafeModeBoot) {
            services.tier2TileCacheDir.deleteRecursively()
            services.tier2TileCacheDir.mkdirs()
        } else {
            MapLibre.getInstance(applicationContext)
            HttpRequestUtil.setOkHttpClient(services.sharedHttpClient)
            services.startSystemMonitors()
        }
    }

    fun markFirstFrameHealthy() {
        Handler(Looper.getMainLooper()).postDelayed({
            services.safeModeGuard.markBootHealthy()
        }, 10_000L)
    }

    fun resetSafeModeAndClearVolatileCaches() {
        services.tier2TileCacheDir.deleteRecursively()
        services.tier2TileCacheDir.mkdirs()
        services.catalogCacheDir.deleteRecursively()
        services.catalogCacheDir.mkdirs()
        services.safeModeGuard.markBootHealthy()
        isSafeModeBoot = false
    }
}

class CrashLoopSafeModeGuard(context: Context) {
    private val prefs = context.getSharedPreferences("geosweep_boot_health", Context.MODE_PRIVATE)

    fun onAppStart(): Boolean {
        val count = prefs.getInt(KEY_CRASH_COUNT, 0) + 1
        prefs.edit().putInt(KEY_CRASH_COUNT, count).commit()
        return count >= 3
    }

    fun markBootHealthy() {
        prefs.edit().putInt(KEY_CRASH_COUNT, 0).apply()
    }

    companion object {
        private const val KEY_CRASH_COUNT = "consecutive_boot_failures"
    }
}
