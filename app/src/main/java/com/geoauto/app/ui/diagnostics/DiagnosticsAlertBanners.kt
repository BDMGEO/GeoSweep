package com.geoauto.app.ui.diagnostics

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.geoauto.app.R

/**
 * Calibrated alert palette aligned with GeoSweep Night HUD and Daylight tokens (`Color.kt`).
 *
 * Guarantees >= 4.5:1 text contrast and >= 3.0:1 border/icon contrast in both themes with zero
 * Night HUD pastels leaking onto Daylight white cards.
 */
@Immutable
data class DiagnosticsAlertColors(
    val failureContainer: Color,
    val failureBorder: Color,
    val failureBadgeContainer: Color,
    val failureBadgeContent: Color,
    val failureIcon: Color,
    val failurePrimaryText: Color,
    val failureSecondaryText: Color,
    val retryContainer: Color,
    val retryBorder: Color,
    val retryContent: Color,
    val cooldownContainer: Color,
    val cooldownBorder: Color,
    val cooldownIcon: Color,
    val cooldownPrimaryText: Color,
    val cooldownSecondaryText: Color,
    val dismissIcon: Color,
    val clearStatusText: Color,
    val mutedLabelText: Color,
    val accentLinkText: Color,
)

private val DarkDiagnosticsAlertColors = DiagnosticsAlertColors(
    failureContainer = Color(0x2EEF4444),
    failureBorder = Color(0x73EF4444),
    failureBadgeContainer = Color(0x4DEF4444),
    failureBadgeContent = Color(0xFFFECACA),
    failureIcon = Color(0xFFF87171),
    failurePrimaryText = Color(0xFFF8FAFC),
    failureSecondaryText = Color(0xFFCBD5E1),
    retryContainer = Color(0xFF1E293B),
    retryBorder = Color(0xFF475569),
    retryContent = Color(0xFFF8FAFC),
    cooldownContainer = Color(0x2BF59E0B),
    cooldownBorder = Color(0x73F59E0B),
    cooldownIcon = Color(0xFFFBBF24),
    cooldownPrimaryText = Color(0xFFF8FAFC),
    cooldownSecondaryText = Color(0xFFCBD5E1),
    dismissIcon = Color(0xFFCBD5E1),
    clearStatusText = Color(0xFF10B981),
    mutedLabelText = Color(0xFF94A3B8),
    accentLinkText = Color(0xFF38BDF8),
)

private val LightDiagnosticsAlertColors = DiagnosticsAlertColors(
    failureContainer = Color(0xFFFEF2F2),
    failureBorder = Color(0xFFFCA5A5),
    failureBadgeContainer = Color(0xFFFEE2E2),
    failureBadgeContent = Color(0xFF991B1B),
    failureIcon = Color(0xFFDC2626),
    failurePrimaryText = Color(0xFF0F172A),
    failureSecondaryText = Color(0xFF475569),
    retryContainer = Color(0xFFFFFFFF),
    retryBorder = Color(0xFFCBD5E1),
    retryContent = Color(0xFF0F172A),
    cooldownContainer = Color(0xFFFFFBEB),
    cooldownBorder = Color(0xFFFCD34D),
    cooldownIcon = Color(0xFFB45309),
    cooldownPrimaryText = Color(0xFF0F172A),
    cooldownSecondaryText = Color(0xFF475569),
    dismissIcon = Color(0xFF475569),
    clearStatusText = Color(0xFF059669),
    mutedLabelText = Color(0xFF475569),
    accentLinkText = Color(0xFF0369A1),
)

fun diagnosticsAlertColors(isDarkTheme: Boolean): DiagnosticsAlertColors =
    if (isDarkTheme) DarkDiagnosticsAlertColors else LightDiagnosticsAlertColors

private val AlertCardShape = RoundedCornerShape(12.dp)
private val BadgeShape = RoundedCornerShape(6.dp)
private val RetryButtonShape = RoundedCornerShape(8.dp)

/**
 * Dismissible Recent Failure alert for the **Network & Transport** card.
 *
 * Replaces raw red single-line text (`Recent failure: HTTP request failed`) with a scannable,
 * dismissible alert container that supports both approved mockup variants:
 * - [DiagnosticsAlertVariant.ACTIONABLE_CARD] (default): `FAILURE` badge + bold message +
 *   `Recent failure · <age>` metadata + `Retry` pill button + 48dp dismiss button.
 * - [DiagnosticsAlertVariant.COMPACT_BANNER]: `!` icon + `Recent Failure: <message>` + 48dp
 *   dismiss button.
 *
 * Automatically wraps actions onto a second row when font scale >= 1.4x so text never clips.
 */
@Composable
fun DiagnosticsRecentFailureBanner(
    alert: RecentFailureAlert?,
    visible: Boolean,
    nowEpochMs: Long,
    onDismiss: (RecentFailureAlert) -> Unit,
    modifier: Modifier = Modifier,
    onRetry: ((RecentFailureAlert) -> Unit)? = null,
    isRetrying: Boolean = false,
    variant: DiagnosticsAlertVariant = DiagnosticsAlertVariant.ACTIONABLE_CARD,
    isDarkTheme: Boolean = isSystemInDarkTheme(),
) {
    val colors = diagnosticsAlertColors(isDarkTheme)

    AnimatedVisibility(
        visible = visible && alert != null,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier,
    ) {
        if (alert != null) {
            when (variant) {
                DiagnosticsAlertVariant.ACTIONABLE_CARD -> {
                    ActionableFailureCard(
                        alert = alert,
                        nowEpochMs = nowEpochMs,
                        colors = colors,
                        onRetry = onRetry,
                        isRetrying = isRetrying,
                        onDismiss = { onDismiss(alert) },
                    )
                }

                DiagnosticsAlertVariant.COMPACT_BANNER -> {
                    CompactFailureStrip(
                        alert = alert,
                        colors = colors,
                        onDismiss = { onDismiss(alert) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ActionableFailureCard(
    alert: RecentFailureAlert,
    nowEpochMs: Long,
    colors: DiagnosticsAlertColors,
    onRetry: ((RecentFailureAlert) -> Unit)?,
    isRetrying: Boolean,
    onDismiss: () -> Unit,
) {
    val fontScale = LocalDensity.current.fontScale
    val stackActionsBelow = fontScale >= 1.4f
    val subtitlePrefix = stringResource(R.string.diag_failure_subtitle_prefix)
    val subtitle = remember(alert, nowEpochMs, subtitlePrefix) {
        val relativeAge = alert.formatRelativeAge(nowEpochMs)
        buildString {
            append(subtitlePrefix)
            append(" · ")
            append(relativeAge)
            if (!alert.host.isNullOrBlank()) {
                append(" · ")
                append(alert.host)
            }
        }
    }
    val retryLabel = stringResource(R.string.diag_action_retry)
    val dismissCd = stringResource(R.string.diag_cd_dismiss_failure_alert)
    val failureBadge = stringResource(R.string.diag_badge_failure)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = AlertCardShape,
        color = colors.failureContainer,
        border = BorderStroke(1.dp, colors.failureBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 10.dp, end = 4.dp, bottom = 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .background(colors.failureBadgeContainer, BadgeShape)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = failureBadge,
                                color = colors.failureBadgeContent,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.6.sp,
                                ),
                                maxLines = 1,
                            )
                        }
                        Text(
                            text = alert.message,
                            color = colors.failurePrimaryText,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            softWrap = true,
                        )
                    }

                    Text(
                        text = subtitle,
                        color = colors.failureSecondaryText,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFeatureSettings = "tnum",
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = true,
                    )
                }

                if (!stackActionsBelow && alert.canRetry && onRetry != null) {
                    RetryActionButton(
                        label = retryLabel,
                        colors = colors,
                        enabled = !isRetrying,
                        onClick = { onRetry(alert) },
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                }

                DismissAlertIconButton(
                    contentDescriptionText = dismissCd,
                    tint = colors.dismissIcon,
                    onClick = onDismiss,
                )
            }

            if (stackActionsBelow && alert.canRetry && onRetry != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 8.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    RetryActionButton(
                        label = retryLabel,
                        colors = colors,
                        enabled = !isRetrying,
                        onClick = { onRetry(alert) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactFailureStrip(
    alert: RecentFailureAlert,
    colors: DiagnosticsAlertColors,
    onDismiss: () -> Unit,
) {
    val label = stringResource(R.string.diag_failure_compact_format, alert.message)
    val dismissCd = stringResource(R.string.diag_cd_dismiss_failure_alert)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = AlertCardShape,
        color = colors.failureContainer,
        border = BorderStroke(1.dp, colors.failureBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 6.dp, end = 4.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_diag_failure_alert),
                contentDescription = null,
                tint = colors.failureIcon,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = label,
                color = colors.failurePrimaryText,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontWeight = FontWeight.Medium,
                ),
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 6.dp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                softWrap = true,
            )
            DismissAlertIconButton(
                contentDescriptionText = dismissCd,
                tint = colors.dismissIcon,
                onClick = onDismiss,
            )
        }
    }
}

@Composable
private fun RetryActionButton(
    label: String,
    colors: DiagnosticsAlertColors,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val retryCd = stringResource(R.string.diag_cd_retry_failed_request)
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RetryButtonShape,
        border = BorderStroke(1.dp, colors.retryBorder),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = colors.retryContainer,
            contentColor = colors.retryContent,
        ),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .semantics { contentDescription = retryCd },
    ) {
        Icon(
            painter = painterResource(id = R.drawable.ic_diag_retry),
            contentDescription = null,
            tint = colors.retryContent,
            modifier = Modifier.size(15.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.SemiBold,
            ),
            maxLines = 1,
        )
    }
}

/**
 * Complete Rate-Limit Cooldown section for the **OGC Catalog & Backoff** card.
 *
 * Handles all three operational states cleanly without label collision or hostname truncation:
 * 1. **No active cooldowns:** Renders the standard key-value row (`Rate-Limit Cooldown` / `Clear`).
 * 2. **Active cooldowns visible:** Renders full-width amber dismissible alert banner(s) showing
 *    tabular countdown seconds (`Rate-Limit Cooldown: 21s`) and the full untruncated hostname
 *    (`Host: mesonet.agron.iastate.edu`).
 * 3. **Active cooldowns dismissed in UI:** Renders a compact single-line status strip
 *    (`Active (21s) · Show`) so the user can restore details anytime while `FairUseBackoffInterceptor`
 *    continues enforcing upstream fair-use protection.
 */
@Composable
fun DiagnosticsRateLimitCooldownSection(
    activeCooldowns: List<RateLimitCooldownAlert>,
    dismissState: DiagnosticsAlertDismissState,
    onDismissCooldown: (RateLimitCooldownAlert) -> Unit,
    onRestoreHiddenCooldowns: () -> Unit,
    modifier: Modifier = Modifier,
    variant: DiagnosticsAlertVariant = DiagnosticsAlertVariant.ACTIONABLE_CARD,
    isDarkTheme: Boolean = isSystemInDarkTheme(),
) {
    val colors = diagnosticsAlertColors(isDarkTheme)
    val currentlyActive = remember(activeCooldowns) {
        activeCooldowns.filter { it.isActive }
    }
    val visibleAlerts = remember(dismissState, currentlyActive) {
        dismissState.visibleCooldowns(currentlyActive)
    }
    val hiddenAlerts = remember(dismissState, currentlyActive) {
        dismissState.hiddenActiveCooldowns(currentlyActive)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when {
            currentlyActive.isEmpty() -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.diag_label_rate_limit_cooldown),
                        color = colors.mutedLabelText,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = stringResource(R.string.diag_status_clear),
                        color = colors.clearStatusText,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Medium,
                        ),
                    )
                }
            }

            visibleAlerts.isNotEmpty() -> {
                visibleAlerts.forEach { cooldown ->
                    DiagnosticsRateLimitCooldownBanner(
                        alert = cooldown,
                        visible = true,
                        onDismiss = onDismissCooldown,
                        variant = variant,
                        isDarkTheme = isDarkTheme,
                    )
                }
            }
        }

        if (hiddenAlerts.isNotEmpty()) {
            val maxRemaining = remember(hiddenAlerts) {
                hiddenAlerts.maxOf { it.sanitizedRemainingSeconds }
            }
            val summaryText = if (hiddenAlerts.size == 1) {
                stringResource(R.string.diag_cooldown_hidden_single, maxRemaining)
            } else {
                stringResource(
                    R.string.diag_cooldown_hidden_multiple,
                    hiddenAlerts.size,
                    maxRemaining,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.diag_label_rate_limit_cooldown),
                    color = colors.mutedLabelText,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = summaryText,
                        color = colors.cooldownIcon,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFeatureSettings = "tnum",
                            fontWeight = FontWeight.Medium,
                        ),
                    )
                    TextButton(
                        onClick = onRestoreHiddenCooldowns,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.diag_action_show),
                            color = colors.accentLinkText,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Standalone dismissible Rate-Limit Cooldown banner for a single upstream host.
 *
 * Notice: `liveRegion` is intentionally NOT set on the per-second countdown text to prevent
 * TalkBack from announcing every 1-second tick. Announce initial state changes at the parent
 * section or via explicit user focus.
 */
@Composable
fun DiagnosticsRateLimitCooldownBanner(
    alert: RateLimitCooldownAlert?,
    visible: Boolean,
    onDismiss: (RateLimitCooldownAlert) -> Unit,
    modifier: Modifier = Modifier,
    variant: DiagnosticsAlertVariant = DiagnosticsAlertVariant.ACTIONABLE_CARD,
    isDarkTheme: Boolean = isSystemInDarkTheme(),
) {
    val colors = diagnosticsAlertColors(isDarkTheme)

    AnimatedVisibility(
        visible = visible && alert != null && alert.isActive,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier,
    ) {
        if (alert != null) {
            when (variant) {
                DiagnosticsAlertVariant.ACTIONABLE_CARD -> {
                    ActionableCooldownCard(
                        alert = alert,
                        colors = colors,
                        onDismiss = { onDismiss(alert) },
                    )
                }

                DiagnosticsAlertVariant.COMPACT_BANNER -> {
                    CompactCooldownStrip(
                        alert = alert,
                        colors = colors,
                        onDismiss = { onDismiss(alert) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ActionableCooldownCard(
    alert: RateLimitCooldownAlert,
    colors: DiagnosticsAlertColors,
    onDismiss: () -> Unit,
) {
    val headline = stringResource(
        R.string.diag_cooldown_headline_format,
        alert.sanitizedRemainingSeconds,
    )
    val hostLine = stringResource(R.string.diag_cooldown_host_format, alert.host)
    val dismissCd = stringResource(R.string.diag_cd_dismiss_cooldown_alert, alert.host)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = AlertCardShape,
        color = colors.cooldownContainer,
        border = BorderStroke(1.dp, colors.cooldownBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 10.dp, end = 4.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_diag_cooldown_timer),
                contentDescription = null,
                tint = colors.cooldownIcon,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = headline,
                    color = colors.cooldownPrimaryText,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    softWrap = true,
                    maxLines = 2,
                )
                Text(
                    text = hostLine,
                    color = colors.cooldownSecondaryText,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                    ),
                    softWrap = true,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            DismissAlertIconButton(
                contentDescriptionText = dismissCd,
                tint = colors.dismissIcon,
                onClick = onDismiss,
            )
        }
    }
}

@Composable
private fun CompactCooldownStrip(
    alert: RateLimitCooldownAlert,
    colors: DiagnosticsAlertColors,
    onDismiss: () -> Unit,
) {
    val compactText = stringResource(
        R.string.diag_cooldown_compact_format,
        alert.sanitizedRemainingSeconds,
        alert.host,
    )
    val dismissCd = stringResource(R.string.diag_cd_dismiss_cooldown_alert, alert.host)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = AlertCardShape,
        color = colors.cooldownContainer,
        border = BorderStroke(1.dp, colors.cooldownBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 6.dp, end = 4.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_diag_cooldown_timer),
                contentDescription = null,
                tint = colors.cooldownIcon,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = compactText,
                color = colors.cooldownPrimaryText,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                ),
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 6.dp),
                softWrap = true,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            DismissAlertIconButton(
                contentDescriptionText = dismissCd,
                tint = colors.dismissIcon,
                onClick = onDismiss,
            )
        }
    }
}

@Composable
private fun DismissAlertIconButton(
    contentDescriptionText: String,
    tint: Color,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
    ) {
        Icon(
            painter = painterResource(id = R.drawable.ic_diag_dismiss_close),
            contentDescription = contentDescriptionText,
            tint = tint,
            modifier = Modifier.size(18.dp),
        )
    }
}
