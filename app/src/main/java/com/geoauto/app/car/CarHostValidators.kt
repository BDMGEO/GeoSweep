package com.geoauto.app.car

import android.content.Context
import androidx.car.app.validation.HostValidator

/** Implemented by an Application/flavor to say whether any Android Auto host is acceptable. */
interface CarHostValidationProvider {
    val allowAllCarHosts: Boolean
}

/**
 * Flavor-gatable host validator factory. Unwired: GeoCarAppService currently returns
 * ALLOW_ALL_HOSTS_VALIDATOR unconditionally; a future change could call [create] with a
 * BuildConfig-derived flag so release builds enforce the Google allowlist.
 */
object CarHostValidators {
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
