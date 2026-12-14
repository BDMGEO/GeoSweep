package com.geoauto.app.car

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.CarColor
import androidx.car.app.model.Header
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.ParkedOnlyOnClickListener
import androidx.car.app.model.Template
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.geoauto.app.ui.MainActivity

internal object CarSetupRequirements {
    private const val FTUE_PREFS_NAME = "geosweep_ftue_prefs"
    private const val KEY_HAS_ACCEPTED_SAFETY_NOTICE = "has_accepted_safety_notice"

    fun hasFineLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    fun hasAcceptedSafetyNotice(context: Context): Boolean {
        val prefs = context.getSharedPreferences(FTUE_PREFS_NAME, Context.MODE_PRIVATE)
        return !prefs.contains(KEY_HAS_ACCEPTED_SAFETY_NOTICE) ||
            prefs.getBoolean(KEY_HAS_ACCEPTED_SAFETY_NOTICE, true)
    }

    fun needsPhoneSetup(context: Context): Boolean =
        !hasFineLocationPermission(context) || !hasAcceptedSafetyNotice(context)
}

/**
 * Parked-only permission handoff screen shown on Android Auto when ACCESS_FINE_LOCATION
 * or safety notice acceptance has not yet been completed. Allows non-blocking fallback to
 * "View Map Only".
 */
class ParkedPhoneSetupScreen(
    carContext: CarContext,
    private val onContinueWithoutGps: () -> Unit,
) : Screen(carContext), DefaultLifecycleObserver {

    private var continuedToMap = false

    init {
        lifecycle.addObserver(this)
    }

    override fun onResume(owner: LifecycleOwner) {
        if (!CarSetupRequirements.needsPhoneSetup(carContext)) {
            continueToMap()
        }
    }

    override fun onGetTemplate(): Template {
        val setupOnPhoneAction = Action.Builder()
            .setTitle(ACTION_SETUP_ON_PHONE)
            .setBackgroundColor(CarColor.PRIMARY)
            .setOnClickListener(
                ParkedOnlyOnClickListener.create {
                    val handoffIntent = Intent(carContext, MainActivity::class.java).apply {
                        putExtra(EXTRA_AUTO_SETUP_HANDOFF, true)
                        putExtra(MainActivity.EXTRA_AUTO_SETUP_HANDOFF_TOKEN, MainActivity.INTERNAL_HANDOFF_TOKEN)
                        addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP
                        )
                    }
                    carContext.startActivity(handoffIntent)
                    CarToast.makeText(
                        carContext,
                        PHONE_HANDOFF_TOAST,
                        CarToast.LENGTH_LONG
                    ).show()
                }
            )
            .build()

        val viewMapOnlyAction = Action.Builder()
            .setTitle(ACTION_VIEW_MAP_ONLY)
            .setOnClickListener { continueToMap() }
            .build()

        return MessageTemplate.Builder(BODY_TEXT)
            .setHeader(
                Header.Builder()
                    .setTitle(TITLE_TEXT)
                    .setStartHeaderAction(Action.APP_ICON)
                    .build()
            )
            .addAction(setupOnPhoneAction)
            .addAction(viewMapOnlyAction)
            .build()
    }

    private fun continueToMap() {
        if (continuedToMap) return
        continuedToMap = true
        onContinueWithoutGps()
    }

    companion object {
        const val EXTRA_AUTO_SETUP_HANDOFF = "com.geoauto.app.extra.AUTO_SETUP_HANDOFF"
        internal const val TITLE_TEXT = "GeoSweep Setup"
        internal const val BODY_TEXT =
            "Location permission is not enabled yet. Park safely to finish setup on your phone, or view live radar without GPS range rings."
        internal const val ACTION_SETUP_ON_PHONE = "Setup on Phone"
        internal const val ACTION_VIEW_MAP_ONLY = "View Map Only"
        private const val PHONE_HANDOFF_TOAST = "Continue location setup on your phone"
    }
}
