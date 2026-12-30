package com.geoauto.app.ui.diagnostics

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.geoauto.app.R
import com.geoauto.app.diagnostics.DiagnosticsLogger
import com.geoauto.app.ui.theme.GeoSweepIcons
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.ThemeMode
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class DiagMessageSeverity { ERROR, WARNING, INFO, SUCCESS }

data class DiagnosticsMessage(
    val severity: DiagMessageSeverity,
    val title: String,
    val detail: String,
    val timestampUtc: String,
)

private val UTC_SHORT_TIME_FORMATTER: DateTimeFormatter =
    com.geoauto.app.format.Formatters.UTC_HH_MM_Z

private val HTTP_ERROR_STATUS_REGEX = Regex("""\bhttp\s+[45]\d{2}\b""")
private val HTTP_429_REGEX = Regex("""\b429\b""")

internal fun formatDiagnosticsShortUtc(timestampMillis: Long = System.currentTimeMillis()): String =
    runCatching { UTC_SHORT_TIME_FORMATTER.format(Instant.ofEpochMilli(timestampMillis)) }
        .getOrDefault("--:--Z")

internal fun mapDiagnosticsMessage(
    rawMessage: String,
    timestampUtc: String = formatDiagnosticsShortUtc(),
): DiagnosticsMessage {
    val detail = DiagnosticsLogger.sanitizeSensitiveText(rawMessage.trim())
    val lower = detail.lowercase(Locale.US)

    val (severity, title) = when {
        lower.contains("unknownhostexception") ||
            lower.contains("unable to resolve host") ||
            lower.contains("no address associated with hostname") ||
            lower.contains("dns lookup failed") ||
            lower.contains("eai_nodata") ||
            lower.contains("eai_noname") ->
            DiagMessageSeverity.ERROR to "DNS lookup failed"

        lower.contains("sockettimeoutexception") ||
            lower.contains("timed out") ||
            lower.contains("timeout") ->
            DiagMessageSeverity.ERROR to "Request timed out"

        lower.contains("sslhandshakeexception") ||
            lower.contains("certpathvalidatorexception") ||
            lower.contains("tls") ->
            DiagMessageSeverity.ERROR to "TLS handshake failed"

        lower.contains("paused") ||
            lower.contains("cooldown") ||
            lower.contains("backoff") ||
            HTTP_429_REGEX.containsMatchIn(lower) ->
            DiagMessageSeverity.WARNING to "Rate-limit cooldown"

        lower.contains("failed") ||
            lower.contains("unable") ||
            lower.contains("error") ||
            lower.contains("exception") ||
            lower.contains("refused") ||
            lower.contains("unreachable") ||
            HTTP_ERROR_STATUS_REGEX.containsMatchIn(lower) ->
            DiagMessageSeverity.ERROR to "Endpoint check failed"

        lower.contains("endpoint ok") ->
            DiagMessageSeverity.SUCCESS to "Endpoint reachable"

        lower.contains("copied") ->
            DiagMessageSeverity.SUCCESS to "Log copied"

        lower.contains("cleared") ->
            DiagMessageSeverity.SUCCESS to "Cache cleared"

        lower.contains("reset") ->
            DiagMessageSeverity.SUCCESS to "Stats reset"

        lower.contains("share sheet") ->
            DiagMessageSeverity.SUCCESS to "Share sheet opened"

        else ->
            DiagMessageSeverity.INFO to "Diagnostics status"
    }

    return DiagnosticsMessage(
        severity = severity,
        title = title,
        detail = detail,
        timestampUtc = timestampUtc,
    )
}

@Composable
fun DiagnosticsMessageCenter(
    message: DiagnosticsMessage,
    onCopyDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GeoSweepThemeTokens.colors
    var expanded by remember(message) { mutableStateOf(false) }

    val accent = when (message.severity) {
        DiagMessageSeverity.ERROR -> colors.errorRed
        DiagMessageSeverity.WARNING -> colors.staleAmber
        DiagMessageSeverity.INFO -> colors.accentRadar
        DiagMessageSeverity.SUCCESS -> colors.liveGreen
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .semantics { liveRegion = LiveRegionMode.Polite }
            .clickable(
                onClickLabel = if (expanded) "Collapse diagnostic details" else "Expand diagnostic details",
            ) { expanded = !expanded }
            .testTag("diagnostics_message_center"),
        shape = RoundedCornerShape(14.dp),
        color = accent.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier.padding(start = 14.dp, end = 0.dp, top = 6.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (message.severity) {
                    DiagMessageSeverity.ERROR -> Icon(
                        painter = painterResource(R.drawable.ic_hud_alert_error),
                        contentDescription = message.severity.name,
                        tint = accent,
                        modifier = Modifier.size(18.dp),
                    )
                    DiagMessageSeverity.WARNING -> Icon(
                        imageVector = GeoSweepIcons.WarningAmber,
                        contentDescription = message.severity.name,
                        tint = accent,
                        modifier = Modifier.size(18.dp),
                    )
                    DiagMessageSeverity.INFO -> Icon(
                        imageVector = GeoSweepIcons.InfoShield,
                        contentDescription = message.severity.name,
                        tint = accent,
                        modifier = Modifier.size(18.dp),
                    )
                    DiagMessageSeverity.SUCCESS -> Icon(
                        imageVector = GeoSweepIcons.CheckCircle,
                        contentDescription = message.severity.name,
                        tint = accent,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text = message.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = message.timestampUtc,
                    style = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontFeatureSettings = "tnum",
                        fontSize = 11.sp,
                        color = colors.textSecondary,
                    ),
                    maxLines = 1,
                )
                IconButton(
                    onClick = { onCopyDetail("${message.title}: ${message.detail}") },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = GeoSweepIcons.ContentCopy,
                        contentDescription = "Copy diagnostic message",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Text(
                text = message.detail,
                style = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontFeatureSettings = "tnum",
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = colors.textPrimary.copy(alpha = 0.85f),
                ),
                maxLines = if (expanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 26.dp, end = 8.dp),
            )
        }
    }
}

@Composable
fun DiagnosticsFooterActions(
    isChecking: Boolean,
    isExporting: Boolean,
    onShareRedactedLog: () -> Unit,
    onRunEndpointCheck: () -> Unit,
    modifier: Modifier = Modifier,
    serviceConfigured: Boolean = true,
) {
    val colors = GeoSweepThemeTokens.colors
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val labelSize = if (maxWidth < 340.dp) 12.sp else 14.sp

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(
                onClick = onShareRedactedLog,
                enabled = !isExporting,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, colors.borderSubtle),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = colors.accentRadar,
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("diagnostics_footer_share_btn"),
            ) {
                Text(
                    text = if (isExporting) "Exporting…" else "Share Log",
                    fontSize = labelSize,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Button(
                onClick = onRunEndpointCheck,
                enabled = !isChecking,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (serviceConfigured) colors.accentPrimary else Color.Transparent,
                    contentColor = if (serviceConfigured) Color.White else colors.textSecondary,
                ),
                border = if (serviceConfigured) null else BorderStroke(1.dp, colors.borderSubtle),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("diagnostics_footer_check_btn"),
            ) {
                Text(
                    text = when {
                        isChecking -> "Checking…"
                        serviceConfigured -> "Run Check"
                        else -> "Set Up Service"
                    },
                    fontSize = labelSize,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Preview(name = "Messaging Center — Night HUD", showBackground = true, backgroundColor = 0xFF090F1A)
@Composable
private fun DiagnosticsMessagingCenterNightPreview() {
    GeoSweepTheme(ThemeMode.NIGHT_HUD) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DiagnosticsMessageCenter(
                message = DiagnosticsMessage(
                    severity = DiagMessageSeverity.ERROR,
                    title = "DNS lookup failed",
                    detail = "edr.geosweep.app: No address associated with hostname",
                    timestampUtc = "18:33Z",
                ),
                onCopyDetail = {},
            )
            DiagnosticsFooterActions(
                isChecking = false,
                isExporting = false,
                onShareRedactedLog = {},
                onRunEndpointCheck = {},
            )
        }
    }
}

@Preview(name = "Messaging Center — Daylight", showBackground = true, backgroundColor = 0xFFF8FAFC)
@Composable
private fun DiagnosticsMessagingCenterDaylightPreview() {
    GeoSweepTheme(ThemeMode.DAYLIGHT) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DiagnosticsMessageCenter(
                message = DiagnosticsMessage(
                    severity = DiagMessageSeverity.WARNING,
                    title = "Rate-limit cooldown",
                    detail = "Retry paused during HTTP 429 fair-use backoff cooldown.",
                    timestampUtc = "18:33Z",
                ),
                onCopyDetail = {},
            )
            DiagnosticsFooterActions(
                isChecking = false,
                isExporting = false,
                onShareRedactedLog = {},
                onRunEndpointCheck = {},
            )
        }
    }
}
