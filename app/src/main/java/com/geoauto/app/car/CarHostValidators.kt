package com.geoauto.app.car

import android.annotation.SuppressLint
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

    // The library's sample signing allowlist is intentionally used as the release trust anchor.
    // This resource is private in the library metadata, so keep the narrow suppression here.
    @SuppressLint("PrivateResource")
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
