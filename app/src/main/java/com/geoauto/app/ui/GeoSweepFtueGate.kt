package com.geoauto.app.ui

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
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
        prefs.edit {
            putBoolean(key, value)
        }
    }
}

enum class LocationResolution {
    CAN_RETRY,
    OPEN_SETTINGS,
}

sealed interface FtueStep {
    data object AwaitingSafetyNotice : FtueStep
    data object SafetyAcceptedPendingSync : FtueStep
    data class LocationRationale(val resolution: LocationResolution) : FtueStep
    data class RequestingLocationPermission(val resolution: LocationResolution) : FtueStep
    data class GpsOff(val resolution: LocationResolution) : FtueStep
    data object LocationGranted : FtueStep
}

enum class NotificationPrompt {
    IDLE,
    SHOWING_RATIONALE,
}

sealed interface FtueEffect {
    data object RequestLocationPermission : FtueEffect
    data object RequestNotificationPermission : FtueEffect
    data object OpenAppSettings : FtueEffect
}

data class FtueUiState(
    val step: FtueStep = FtueStep.AwaitingSafetyNotice,
    val notificationPrompt: NotificationPrompt = NotificationPrompt.IDLE,
) {
    val hasAcceptedSafetyNotice: Boolean
        get() = step !is FtueStep.AwaitingSafetyNotice
}

/**
 * Coordinates the First-Time User Experience (FTUE) safety disclosure and contextual
 * permission sequencing (`U-15`) via an explicit sealed state machine.
 *
 * Persists `"has_accepted_safety_notice"` in `"geosweep_ftue_prefs"` SharedPreferences so both
 * phone and Android Auto entry points share the safety acknowledgement state.
 */
class GeoSweepFtueGate(
    private val storage: FtuePreferencesStorage
) {
    constructor(context: Context) : this(SharedPreferencesFtueStorage(context))

    private val _state = MutableStateFlow(
        FtueUiState(
            step = if (hasAcceptedSafetyNotice()) {
                FtueStep.SafetyAcceptedPendingSync
            } else {
                FtueStep.AwaitingSafetyNotice
            }
        )
    )
    val state: StateFlow<FtueUiState> = _state.asStateFlow()

    private val _effects = MutableSharedFlow<FtueEffect>(extraBufferCapacity = 8)
    val effects: SharedFlow<FtueEffect> = _effects.asSharedFlow()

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
                FtueUiState(
                    step = FtueStep.AwaitingSafetyNotice,
                    notificationPrompt = NotificationPrompt.IDLE,
                )
            }
            return
        }

        _state.update { current ->
            val nextStep = when {
                hasLocationPermission -> FtueStep.LocationGranted
                autoSetupHandoff -> {
                    val resolution = when (val step = current.step) {
                        is FtueStep.GpsOff -> step.resolution
                        is FtueStep.LocationRationale -> step.resolution
                        is FtueStep.RequestingLocationPermission -> step.resolution
                        FtueStep.AwaitingSafetyNotice,
                        FtueStep.SafetyAcceptedPendingSync,
                        FtueStep.LocationGranted -> LocationResolution.CAN_RETRY
                    }
                    FtueStep.LocationRationale(resolution)
                }
                else -> when (current.step) {
                    FtueStep.AwaitingSafetyNotice,
                    FtueStep.SafetyAcceptedPendingSync,
                    FtueStep.LocationGranted -> FtueStep.LocationRationale(LocationResolution.CAN_RETRY)
                    is FtueStep.LocationRationale,
                    is FtueStep.RequestingLocationPermission,
                    is FtueStep.GpsOff -> current.step
                }
            }
            val nextNotificationPrompt = if (nextStep is FtueStep.LocationRationale) {
                NotificationPrompt.IDLE
            } else {
                current.notificationPrompt
            }
            current.copy(step = nextStep, notificationPrompt = nextNotificationPrompt)
        }
    }

    fun onSafetyAccepted(hasLocationPermission: Boolean) {
        storage.putBoolean(KEY_HAS_ACCEPTED_SAFETY_NOTICE, true)
        _state.update {
            FtueUiState(
                step = if (hasLocationPermission) {
                    FtueStep.LocationGranted
                } else {
                    FtueStep.LocationRationale(LocationResolution.CAN_RETRY)
                },
                notificationPrompt = NotificationPrompt.IDLE,
            )
        }
    }

    fun onAutoSetupHandoff(hasLocationPermission: Boolean) {
        syncInitialState(hasLocationPermission = hasLocationPermission, autoSetupHandoff = true)
    }

    fun onLocationRationaleConfirmed() {
        var shouldRequest = false
        _state.update { current ->
            val step = current.step
            if (step is FtueStep.LocationRationale) {
                shouldRequest = true
                current.copy(step = FtueStep.RequestingLocationPermission(step.resolution))
            } else {
                current
            }
        }
        if (shouldRequest) {
            _effects.tryEmit(FtueEffect.RequestLocationPermission)
        }
    }

    fun onLocationRationaleDismissed() {
        _state.update { current ->
            val step = current.step
            if (step is FtueStep.LocationRationale) {
                current.copy(step = FtueStep.GpsOff(step.resolution))
            } else {
                current
            }
        }
    }

    fun onLocationPermissionResult(
        granted: Boolean,
        shouldShowRequestRationale: Boolean
    ) {
        _state.update { current ->
            if (current.step is FtueStep.AwaitingSafetyNotice) {
                return@update current
            }
            val nextStep = if (granted) {
                FtueStep.LocationGranted
            } else {
                FtueStep.GpsOff(
                    if (shouldShowRequestRationale) {
                        LocationResolution.CAN_RETRY
                    } else {
                        LocationResolution.OPEN_SETTINGS
                    }
                )
            }
            current.copy(step = nextStep)
        }
    }

    fun onEnableGpsTapped(hasLocationPermission: Boolean) {
        if (hasLocationPermission) {
            onLocationPermissionResult(granted = true, shouldShowRequestRationale = false)
            return
        }
        var shouldOpenSettings = false
        _state.update { current ->
            when (val step = current.step) {
                FtueStep.AwaitingSafetyNotice -> current
                is FtueStep.GpsOff -> when (step.resolution) {
                    LocationResolution.CAN_RETRY -> current.copy(
                        step = FtueStep.LocationRationale(LocationResolution.CAN_RETRY),
                        notificationPrompt = NotificationPrompt.IDLE,
                    )
                    LocationResolution.OPEN_SETTINGS -> {
                        shouldOpenSettings = true
                        current
                    }
                }
                FtueStep.SafetyAcceptedPendingSync,
                FtueStep.LocationGranted -> current.copy(
                    step = FtueStep.LocationRationale(LocationResolution.CAN_RETRY),
                    notificationPrompt = NotificationPrompt.IDLE,
                )
                is FtueStep.LocationRationale,
                is FtueStep.RequestingLocationPermission -> current
            }
        }
        if (shouldOpenSettings) {
            _effects.tryEmit(FtueEffect.OpenAppSettings)
        }
    }

    /**
     * Requests `POST_NOTIFICATIONS` (API 33+) with contextual rationale only when starting
     * foreground location tracking. Returns true if foreground tracking can start immediately.
     */
    fun onStartForegroundTrackingRequested(needsNotificationPermission: Boolean): Boolean {
        if (!needsNotificationPermission) {
            _state.update { it.copy(notificationPrompt = NotificationPrompt.IDLE) }
            return true
        }
        _state.update { current ->
            when (current.step) {
                FtueStep.AwaitingSafetyNotice,
                is FtueStep.LocationRationale,
                is FtueStep.RequestingLocationPermission -> current
                FtueStep.SafetyAcceptedPendingSync,
                is FtueStep.GpsOff,
                FtueStep.LocationGranted ->
                    current.copy(notificationPrompt = NotificationPrompt.SHOWING_RATIONALE)
            }
        }
        return false
    }

    fun onNotificationRationaleConfirmed() {
        var shouldRequest = false
        _state.update { current ->
            if (current.notificationPrompt == NotificationPrompt.SHOWING_RATIONALE) {
                shouldRequest = true
                current.copy(notificationPrompt = NotificationPrompt.IDLE)
            } else {
                current
            }
        }
        if (shouldRequest) {
            _effects.tryEmit(FtueEffect.RequestNotificationPermission)
        }
    }

    fun onNotificationRationaleDismissed() {
        _state.update { it.copy(notificationPrompt = NotificationPrompt.IDLE) }
    }

    companion object {
        const val PREFS_NAME = "geosweep_ftue_prefs"
        const val KEY_HAS_ACCEPTED_SAFETY_NOTICE = "has_accepted_safety_notice"
        private const val KEY_HAS_PROMPTED_WIDGET_PIN = "has_prompted_widget_pin"
        const val EXTRA_AUTO_SETUP_HANDOFF = "com.geoauto.app.extra.AUTO_SETUP_HANDOFF"

        /**
         * Returns the persisted safety-notice acknowledgement, defaulting to `true` when the key
         * has never been written (used by Android Auto setup gating).
         */
        fun hasAcceptedSafetyNoticeOrUnset(context: Context): Boolean {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return !prefs.contains(KEY_HAS_ACCEPTED_SAFETY_NOTICE) ||
                prefs.getBoolean(KEY_HAS_ACCEPTED_SAFETY_NOTICE, true)
        }
    }
}
