package com.geoauto.app.car

import android.content.Context
import androidx.car.app.validation.HostValidator

/** Implemented by an Application/flavor to say whether any Android Auto host is acceptable. */
interface CarHostValidationProvider {
    val allowAllCarHosts: Boolean
}

/**
 * Host validator factory used by [GeoCarAppService.createHostValidator]: debuggable builds
 * accept any host (for DHU/sideload testing), while release builds enforce the Google allowlist.
 */
object CarHostValidators {
    internal fun shouldAllowAllCarHosts(applicationFlags: Int): Boolean =
        (applicationFlags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0

    fun create(context: Context, allowAll: Boolean): HostValidator =
        if (allowAll) {
            HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        } else {
            HostValidator.Builder(context.applicationContext)
                .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
                .build()
        }

    fun create(context: Context): HostValidator =
        create(context, (context.applicationContext as? CarHostValidationProvider)?.allowAllCarHosts ?: false)
}
