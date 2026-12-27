package com.geoauto.app.ui.map.overlays

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * UI-level controller for coordinating the `SingleLineFeedStatusPill` and `FeedStatusBottomSheet`.
 * Allows both the top `STALE` freshness pill and the status capsule to open the same sheet.
 */
@Stable
class HudFeedStatusSheetState(initialOpen: Boolean = false) {
    var isSheetOpen: Boolean by mutableStateOf(initialOpen)
        private set

    fun openSheet() {
        isSheetOpen = true
    }

    fun closeSheet() {
        isSheetOpen = false
    }
}

@Composable
fun rememberHudFeedStatusSheetState(initialOpen: Boolean = false): HudFeedStatusSheetState =
    remember { HudFeedStatusSheetState(initialOpen = initialOpen) }

/**
 * Drop-in orchestrator placed directly below `LiveStatusPill` inside `MainMapHudScreen`.
 *
 * Renders at most one `SingleLineFeedStatusPill` when an undismissed feed alert is active and
 * hosts `FeedStatusBottomSheet` when the user taps either the capsule or the `STALE` pill.
 */
@Composable
fun HudFeedStatusHost(
    resolvedStatus: ResolvedHudFeedStatus,
    isDarkTheme: Boolean,
    onRetryNow: () -> Unit,
    onDismissKeys: (Set<String>) -> Unit,
    onOpenDiagnostics: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: HudFeedStatusSheetState = rememberHudFeedStatusSheetState(),
    dismissBehavior: HudDismissBehavior = HudDismissBehavior.DISMISS_CURRENT_INCIDENT,
    palette: HudFeedPillPalette = HudFeedPillPalette.forTheme(isDarkTheme),
    sideRailClearance: Dp = 68.dp,
) {
    val activePillAlert = resolvedStatus.topPillAlert

    if (activePillAlert != null) {
        SingleLineFeedStatusPill(
            alert = activePillAlert,
            suppressedCount = resolvedStatus.suppressedCount,
            isDarkTheme = isDarkTheme,
            palette = palette,
            sideRailClearance = sideRailClearance,
            onOpenDetails = sheetState::openSheet,
            onRetry = onRetryNow,
            onDismiss = {
                onDismissKeys(resolvedStatus.keysToDismissOnPillClose(dismissBehavior))
            },
            modifier = modifier,
        )
    }

    if (sheetState.isSheetOpen) {
        FeedStatusBottomSheet(
            status = resolvedStatus,
            isDarkTheme = isDarkTheme,
            palette = palette,
            onRetryNow = {
                if (resolvedStatus.canRetryInSheet) {
                    sheetState.closeSheet()
                    onRetryNow()
                }
            },
            onOpenDiagnostics = {
                sheetState.closeSheet()
                onOpenDiagnostics()
            },
            onDismiss = sheetState::closeSheet,
        )
    }
}
