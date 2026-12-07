package com.geoauto.app.ui

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

interface FtuePreferencesStorage {
    fun getBoolean(key: String, defaultValue: Boolean): Boolean
    fun putBoolean(key: String, value: Boolean)
}

class SharedPreferencesFtueStorage(
    context: Context
) : FtuePreferencesStorage {
    private val prefs = context.applicationContext.getSharedPreferences(
        GeoSweepFtueGate.PREFS_NAME,
        Context.MODE_PRIVATE
    )

    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        prefs.getBoolean(key, defaultValue)

    override fun putBoolean(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }
}

data class FtueUiState(
    val hasAcceptedSafetyNotice: Boolean = false,
    val showSafetyModal: Boolean = false,
    val showLocationRationale: Boolean = false,
    val showGpsOffBanner: Boolean = false,
    val openAppSettingsForLocation: Boolean = false,
    val showNotificationRationale: Boolean = false,
    val locationPermissionRequestNonce: Int = 0,
    val notificationPermissionRequestNonce: Int = 0,
    val foregroundTrackingRequested: Boolean = false
)

/**
 * Coordinates the First-Time User Experience (FTUE) safety disclosure and contextual
 * permission sequencing (`U-15`).
 *
 * Persists `"has_accepted_safety_notice"` in `"geosweep_ftue_prefs"` SharedPreferences so both
 * phone and Android Auto entry points share the safety acknowledgement state.
 */
class GeoSweepFtueGate(
    private val storage: FtuePreferencesStorage
) {
    constructor(context: Context) : this(SharedPreferencesFtueStorage(context))

    private var hasPromptedLocationSession = false
    private var lastLocationDeniedWithoutRationale = false

    private val _state = MutableStateFlow(
        FtueUiState(
            hasAcceptedSafetyNotice = hasAcceptedSafetyNotice(),
            showSafetyModal = !hasAcceptedSafetyNotice()
        )
    )
    val state: StateFlow<FtueUiState> = _state.asStateFlow()

    fun hasAcceptedSafetyNotice(): Boolean =
        storage.getBoolean(KEY_HAS_ACCEPTED_SAFETY_NOTICE, false)

    fun hasPromptedWidgetPin(): Boolean =
        storage.getBoolean(KEY_HAS_PROMPTED_WIDGET_PIN, false)

    fun markWidgetPinPrompted() {
        storage.putBoolean(KEY_HAS_PROMPTED_WIDGET_PIN, true)
    }

    fun syncInitialState(
        hasLocationPermission: Boolean,
        autoSetupHandoff: Boolean
    ) {
        val accepted = hasAcceptedSafetyNotice()
        if (!accepted) {
            _state.update {
                it.copy(
                    hasAcceptedSafetyNotice = false,
                    showSafetyModal = true,
                    showLocationRationale = false,
                    showGpsOffBanner = false
                )
            }
            return
        }

        if (hasLocationPermission) {
            _state.update {
                it.copy(
                    hasAcceptedSafetyNotice = true,
                    showSafetyModal = false,
                    showLocationRationale = false,
                    showGpsOffBanner = false,
                    openAppSettingsForLocation = false
                )
            }
        } else if (autoSetupHandoff || !hasPromptedLocationSession) {
            hasPromptedLocationSession = true
            _state.update {
                it.copy(
                    hasAcceptedSafetyNotice = true,
                    showSafetyModal = false,
                    showLocationRationale = true,
                    showGpsOffBanner = false
                )
            }
        } else {
            _state.update {
                it.copy(
                    hasAcceptedSafetyNotice = true,
                    showSafetyModal = false,
                    showLocationRationale = false,
                    showGpsOffBanner = true,
                    openAppSettingsForLocation = lastLocationDeniedWithoutRationale
                )
            }
        }
    }

    fun onSafetyAccepted(hasLocationPermission: Boolean) {
        storage.putBoolean(KEY_HAS_ACCEPTED_SAFETY_NOTICE, true)
        if (hasLocationPermission) {
            _state.update {
                it.copy(
                    hasAcceptedSafetyNotice = true,
                    showSafetyModal = false,
                    showLocationRationale = false,
                    showGpsOffBanner = false
                )
            }
        } else {
            hasPromptedLocationSession = true
            _state.update {
                it.copy(
                    hasAcceptedSafetyNotice = true,
                    showSafetyModal = false,
                    showLocationRationale = true,
                    showGpsOffBanner = false
                )
            }
        }
    }

    fun onAutoSetupHandoff(hasLocationPermission: Boolean) {
        syncInitialState(hasLocationPermission = hasLocationPermission, autoSetupHandoff = true)
    }

    fun onLocationRationaleConfirmed() {
        _state.update {
            it.copy(
                showLocationRationale = false,
                locationPermissionRequestNonce = it.locationPermissionRequestNonce + 1
            )
        }
    }

    fun onLocationRationaleDismissed() {
        hasPromptedLocationSession = true
        _state.update {
            it.copy(
                showLocationRationale = false,
                showGpsOffBanner = true,
                openAppSettingsForLocation = lastLocationDeniedWithoutRationale
            )
        }
    }

    fun onLocationPermissionResult(
        granted: Boolean,
        shouldShowRequestRationale: Boolean
    ) {
        hasPromptedLocationSession = true
        if (granted) {
            lastLocationDeniedWithoutRationale = false
            _state.update {
                it.copy(
                    showLocationRationale = false,
                    showGpsOffBanner = false,
                    openAppSettingsForLocation = false
                )
            }
        } else {
            lastLocationDeniedWithoutRationale = !shouldShowRequestRationale
            _state.update {
                it.copy(
                    showLocationRationale = false,
                    showGpsOffBanner = true,
                    openAppSettingsForLocation = lastLocationDeniedWithoutRationale
                )
            }
        }
    }

    fun onEnableGpsTapped(hasLocationPermission: Boolean) {
        if (hasLocationPermission) {
            onLocationPermissionResult(granted = true, shouldShowRequestRationale = false)
            return
        }
        if (!_state.value.hasAcceptedSafetyNotice) {
            _state.update { it.copy(showSafetyModal = true) }
            return
        }
        if (!lastLocationDeniedWithoutRationale) {
            _state.update {
                it.copy(
                    showLocationRationale = true,
                    showGpsOffBanner = true
                )
            }
        }
    }

    /**
     * Requests `POST_NOTIFICATIONS` (API 33+) with contextual rationale only when starting
     * foreground location tracking. Returns true if foreground tracking can start immediately.
     */
    fun onStartForegroundTrackingRequested(needsNotificationPermission: Boolean): Boolean {
        if (!needsNotificationPermission) {
            _state.update {
                it.copy(
                    showNotificationRationale = false,
                    foregroundTrackingRequested = true
                )
            }
            return true
        }
        _state.update {
            it.copy(
                showNotificationRationale = true,
                foregroundTrackingRequested = true
            )
        }
        return false
    }

    fun onNotificationRationaleConfirmed() {
        _state.update {
            it.copy(
                showNotificationRationale = false,
                notificationPermissionRequestNonce = it.notificationPermissionRequestNonce + 1
            )
        }
    }

    fun onNotificationRationaleDismissed() {
        _state.update {
            it.copy(
                showNotificationRationale = false
            )
        }
    }

    companion object {
        const val PREFS_NAME = "geosweep_ftue_prefs"
        const val KEY_HAS_ACCEPTED_SAFETY_NOTICE = "has_accepted_safety_notice"
        private const val KEY_HAS_PROMPTED_WIDGET_PIN = "has_prompted_widget_pin"
        const val EXTRA_AUTO_SETUP_HANDOFF = "com.geoauto.app.extra.AUTO_SETUP_HANDOFF"
    }
}
