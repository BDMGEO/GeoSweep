package app.geosweep.auto

/**
 * Implemented by GeoSweepApplication so :feature-auto honors the app-module's
 * BuildConfig.ALLOW_ALL_CAR_HOSTS flag across both debug and sideloadRelease builds (Blocker 2).
 */
interface CarHostValidationProvider {
    val allowAllCarHosts: Boolean
}
