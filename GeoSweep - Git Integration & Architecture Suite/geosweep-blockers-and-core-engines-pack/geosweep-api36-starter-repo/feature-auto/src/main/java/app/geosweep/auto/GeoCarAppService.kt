package app.geosweep.auto

import android.content.Intent
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator

/**
 * ADR-002 (S-20) & Blocker 2:
 * Registered under androidx.car.app.category.WEATHER.
 * Allows all hosts on debug AND sideloadRelease builds via CarHostValidationProvider;
 * enforces R.array.hosts_allowlist_sample strictly on playRelease builds.
 */
class GeoCarAppService : CarAppService() {

    override fun createHostValidator(): HostValidator {
        val allowAll = (applicationContext as? CarHostValidationProvider)?.allowAllCarHosts
            ?: BuildConfig.DEBUG
        return if (allowAll) {
            HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        } else {
            HostValidator.Builder(applicationContext)
                .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
                .build()
        }
    }

    override fun onCreateSession(): Session = object : Session() {
        override fun onCreateScreen(intent: Intent): Screen {
            return GeoWeatherCarScreen(carContext)
        }
    }
}
