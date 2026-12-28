package com.geoauto.app.ui.diagnostics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Immutable snapshot of dismissed alert fingerprints inside the Diagnostics sheet.
 */
@Immutable
data class DiagnosticsAlertDismissState(
    val dismissedFailureKey: String? = null,
    val dismissedCooldownKeys: Set<String> = emptySet(),
) {
    fun isFailureVisible(alert: RecentFailureAlert?): Boolean {
        if (alert == null) return false
        return dismissedFailureKey != alert.dismissKey
    }

    fun isCooldownVisible(alert: RateLimitCooldownAlert?): Boolean {
        if (alert == null || !alert.isActive) return false
        return alert.dismissKey !in dismissedCooldownKeys
    }

    fun visibleCooldowns(alerts: List<RateLimitCooldownAlert>): List<RateLimitCooldownAlert> =
        alerts.filter { isCooldownVisible(it) }

    fun hiddenActiveCooldowns(alerts: List<RateLimitCooldownAlert>): List<RateLimitCooldownAlert> =
        alerts.filter { it.isActive && it.dismissKey in dismissedCooldownKeys }
}

/**
 * Session-scoped state holder for dismissing Diagnostics alerts.
 *
 * Hoist this controller in `MainViewModel` (or a diagnostics state holder) so dismissals persist
 * if the user closes and reopens the Diagnostics sheet during the same app session. For purely
 * local sheet-scoped persistence across configuration changes, use
 * [rememberDiagnosticsAlertDismissStateHolder].
 *
 * Invariant: Calling [dismissCooldown] never modifies `FairUseBackoffInterceptor` timers.
 */
class DiagnosticsAlertDismissController(
    initialState: DiagnosticsAlertDismissState = DiagnosticsAlertDismissState(),
) {
    private val _state = MutableStateFlow(initialState)
    val state: StateFlow<DiagnosticsAlertDismissState> = _state.asStateFlow()

    fun dismissFailure(alert: RecentFailureAlert) {
        _state.update { current ->
            current.copy(dismissedFailureKey = alert.dismissKey)
        }
    }

    fun dismissCooldown(alert: RateLimitCooldownAlert) {
        _state.update { current ->
            current.copy(dismissedCooldownKeys = current.dismissedCooldownKeys + alert.dismissKey)
        }
    }

    fun restoreAllCooldowns() {
        _state.update { current ->
            current.copy(dismissedCooldownKeys = emptySet())
        }
    }

    /**
     * Drops stale cooldown fingerprints once their upstream cooldown windows have elapsed so
     * dismissed keys do not accumulate over long sessions.
     */
    fun pruneExpiredCooldowns(activeAlerts: List<RateLimitCooldownAlert>) {
        val activeKeys = activeAlerts
            .asSequence()
            .filter { it.isActive }
            .map { it.dismissKey }
            .toSet()

        _state.update { current ->
            val pruned = current.dismissedCooldownKeys.intersect(activeKeys)
            if (pruned == current.dismissedCooldownKeys) current
            else current.copy(dismissedCooldownKeys = pruned)
        }
    }

    /**
     * Resets all alert dismissals. Call when the user taps "Reset Network" or "Reset Cache Stats".
     */
    fun clearAllDismissals() {
        _state.value = DiagnosticsAlertDismissState()
    }
}

/**
 * Compose-local state holder that survives configuration changes via [rememberSaveable].
 * Use when ViewModel hoisting is not yet wired.
 */
@Stable
class ComposeDiagnosticsAlertDismissHolder(
    initialState: DiagnosticsAlertDismissState = DiagnosticsAlertDismissState(),
) {
    var state by mutableStateOf(initialState)
        private set

    fun dismissFailure(alert: RecentFailureAlert) {
        state = state.copy(dismissedFailureKey = alert.dismissKey)
    }

    fun dismissCooldown(alert: RateLimitCooldownAlert) {
        state = state.copy(dismissedCooldownKeys = state.dismissedCooldownKeys + alert.dismissKey)
    }

    fun restoreAllCooldowns() {
        state = state.copy(dismissedCooldownKeys = emptySet())
    }

    fun pruneExpiredCooldowns(activeAlerts: List<RateLimitCooldownAlert>) {
        val activeKeys = activeAlerts
            .asSequence()
            .filter { it.isActive }
            .map { it.dismissKey }
            .toSet()
        val pruned = state.dismissedCooldownKeys.intersect(activeKeys)
        if (pruned != state.dismissedCooldownKeys) {
            state = state.copy(dismissedCooldownKeys = pruned)
        }
    }

    fun clearAllDismissals() {
        state = DiagnosticsAlertDismissState()
    }

    companion object {
        val Saver: Saver<ComposeDiagnosticsAlertDismissHolder, Any> = listSaver<ComposeDiagnosticsAlertDismissHolder, String>(
            save = { holder ->
                buildList {
                    add(holder.state.dismissedFailureKey.orEmpty())
                    addAll(holder.state.dismissedCooldownKeys.sorted())
                }
            },
            restore = { saved ->
                val failureKey = saved.firstOrNull()?.takeIf { it.isNotEmpty() }
                val cooldownKeys = saved.drop(1).toSet()
                ComposeDiagnosticsAlertDismissHolder(
                    DiagnosticsAlertDismissState(
                        dismissedFailureKey = failureKey,
                        dismissedCooldownKeys = cooldownKeys,
                    )
                )
            },
        )
    }
}

@Composable
fun rememberDiagnosticsAlertDismissStateHolder(): ComposeDiagnosticsAlertDismissHolder =
    rememberSaveable(saver = ComposeDiagnosticsAlertDismissHolder.Saver) {
        ComposeDiagnosticsAlertDismissHolder()
    }
