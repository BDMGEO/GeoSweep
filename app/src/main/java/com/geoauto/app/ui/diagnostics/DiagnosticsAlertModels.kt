package com.geoauto.app.ui.diagnostics

import androidx.compose.runtime.Immutable
import java.net.URI
import java.util.Locale
import kotlin.math.max

/**
 * Visual presentation density for Diagnostics inline alerts.
 *
 * - [ACTIONABLE_CARD]: Default approved design (Option 2). Uses a structured card with a badge or
 *   icon, primary headline, untruncated secondary metadata line, optional Retry pill action, and a
 *   48dp dismiss target.
 * - [COMPACT_BANNER]: Optional single-strip layout (Option 1) for compact viewports or simplified
 *   inline status rows while keeping host text wrapping and dismissibility intact.
 */
enum class DiagnosticsAlertVariant {
    ACTIONABLE_CARD,
    COMPACT_BANNER,
}

/**
 * Structured UI model for the Network & Transport card's recent HTTP/network failure banner.
 *
 * Construct via [DiagnosticsAlertSanitizer.createFailureAlert] so raw URLs, credentials, or
 * duplicate prefixes never leak into the UI.
 */
@Immutable
data class RecentFailureAlert(
    val message: String,
    val occurredAtEpochMs: Long,
    val host: String? = null,
    val httpStatusCode: Int? = null,
    val canRetry: Boolean = true,
) {
    /**
     * Deterministic fingerprint used by [DiagnosticsAlertDismissController].
     *
     * Dismissing this key hides the current failure banner without erasing session telemetry
     * counters. Any newer failure (updated timestamp, host, or message) produces a distinct key
     * and automatically surfaces again.
     */
    val dismissKey: String
        get() = "${message.trim()}|${host.orEmpty().lowercase(Locale.US)}|${httpStatusCode ?: 0}|$occurredAtEpochMs"

    /**
     * Formats a concise relative age string (e.g., "Just now", "24s ago", "1m ago", "2h ago")
     * using [Locale.US] for consistent tabular numeral rendering.
     */
    fun formatRelativeAge(nowEpochMs: Long): String {
        val elapsedSeconds = max(0L, (nowEpochMs - occurredAtEpochMs) / 1_000L)
        return when {
            elapsedSeconds < 5L -> "Just now"
            elapsedSeconds < 60L -> "${elapsedSeconds}s ago"
            elapsedSeconds < 3_600L -> "${elapsedSeconds / 60L}m ago"
            elapsedSeconds < 86_400L -> "${elapsedSeconds / 3_600L}h ago"
            else -> "${elapsedSeconds / 86_400L}d ago"
        }
    }
}

/**
 * Structured UI model for an active per-host HTTP 429/503 cooldown tracked by
 * `FairUseBackoffInterceptor`.
 *
 * Invariant: Dismissing this alert in the Diagnostics UI only hides the visual banner; it never
 * cancels or bypasses the active upstream cooldown timer.
 */
@Immutable
data class RateLimitCooldownAlert(
    val host: String,
    val remainingSeconds: Int,
    val expiresAtEpochMs: Long,
    val httpStatusCode: Int = 429,
) {
    val sanitizedRemainingSeconds: Int
        get() = max(0, remainingSeconds)

    val isActive: Boolean
        get() = sanitizedRemainingSeconds > 0

    /**
     * Deterministic fingerprint keyed on normalized host and cooldown window expiry.
     *
     * A new cooldown window for the same host (or any cooldown on a different host) generates a
     * new key and re-displays the alert banner.
     */
    val dismissKey: String
        get() = "${host.trim().lowercase(Locale.US)}|$expiresAtEpochMs"
}

/**
 * Sanitizes network failure strings and upstream hostnames before rendering in Diagnostics cards.
 *
 * Aligns with GeoSweep's redacted diagnostics policy: query parameters, userinfo credentials, and
 * raw bearer tokens are stripped before display.
 */
object DiagnosticsAlertSanitizer {

    private const val DEFAULT_FAILURE_MESSAGE = "HTTP request failed"
    private const val MAX_MESSAGE_LENGTH = 140
    private val URL_REGEX = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private val BEARER_HEADER_REGEX = Regex(
        """(?i)(?:authorization\s*:\s*)?(?:bearer|basic|digest|token)\s+[A-Za-z0-9._~+/=-]+"""
    )
    private val TOKEN_QUERY_REGEX = Regex(
        """(?i)(authorization|token|auth[_-]?token|client[_-]?secret|x[-_]?api[-_]?key|api[_-]?key|session[_-]?id|key|secret|password)\s*[=:]\s*\S+"""
    )
    private val LEGACY_PREFIX_REGEX = Regex("""(?i)^recent\s+failure\s*:\s*""")
    private val LEGACY_COOLDOWN_REGEX = Regex(
        """(?i)(?:rate[- ]limit\s+)?cooldown\s*:?\s*(\d+)\s*s\s*\(([^)]+)\)"""
    )
    private val WHITESPACE_REGEX = Regex("""\s+""")

    /**
     * Extracts a clean lowercase hostname (plus non-default port if present) from a raw host or
     * URL string, stripping schemes, credentials, paths, and query parameters.
     */
    fun sanitizeHost(rawHostOrUrl: String?): String {
        val trimmed = rawHostOrUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return "unknown-host"

        val normalizedInput = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        return runCatching {
            val uri = URI(normalizedInput)
            val parsedHost = uri.host?.trim()?.lowercase(Locale.US)
            if (!parsedHost.isNullOrEmpty()) {
                val portSuffix = if (uri.port in 1..65535 && uri.port != 80 && uri.port != 443) {
                    ":${uri.port}"
                } else {
                    ""
                }
                "$parsedHost$portSuffix"
            } else {
                fallbackHostExtract(trimmed)
            }
        }.getOrElse {
            fallbackHostExtract(trimmed)
        }
    }

    /**
     * Normalizes a raw diagnostic failure string into a concise, secret-free UI message.
     */
    fun sanitizeFailureMessage(rawMessage: String?): String {
        val strippedPrefix = rawMessage
            ?.trim()
            ?.replace(LEGACY_PREFIX_REGEX, "")
            ?.replace(BEARER_HEADER_REGEX, "[redacted]")
            ?.replace(TOKEN_QUERY_REGEX, "[redacted]")
            ?.replace(URL_REGEX) { match -> sanitizeHost(match.value) }
            ?.replace(WHITESPACE_REGEX, " ")
            ?.trim()
            .orEmpty()

        if (strippedPrefix.isEmpty()) return DEFAULT_FAILURE_MESSAGE
        return if (strippedPrefix.length <= MAX_MESSAGE_LENGTH) {
            strippedPrefix
        } else {
            strippedPrefix.take(MAX_MESSAGE_LENGTH - 1).trimEnd() + "…"
        }
    }

    /**
     * Factory helper that guarantees sanitized message and host fields.
     */
    fun createFailureAlert(
        rawMessage: String?,
        occurredAtEpochMs: Long,
        rawHostOrUrl: String? = null,
        httpStatusCode: Int? = null,
        canRetry: Boolean = true,
    ): RecentFailureAlert {
        val cleanedHost = rawHostOrUrl
            ?.takeIf { it.isNotBlank() }
            ?.let(::sanitizeHost)
        return RecentFailureAlert(
            message = sanitizeFailureMessage(rawMessage),
            occurredAtEpochMs = occurredAtEpochMs,
            host = cleanedHost,
            httpStatusCode = httpStatusCode,
            canRetry = canRetry,
        )
    }

    /**
     * Transitional parser for legacy formatted cooldown strings such as
     * `"Cooldown 21s (mesonet.agron.iastate.edu)"`.
     *
     * Prefer mapping directly from `BackoffCooldownState` entries in `FairUseBackoffInterceptor`
     * so `expiresAtEpochMs` remains stable across 1-second countdown ticks.
     */
    fun parseLegacyCooldownText(
        rawText: String?,
        nowEpochMs: Long,
        stableExpiresAtEpochMs: Long? = null,
    ): RateLimitCooldownAlert? {
        val text = rawText?.trim().orEmpty()
        val match = LEGACY_COOLDOWN_REGEX.find(text) ?: return null
        val seconds = match.groupValues[1].toIntOrNull() ?: return null
        if (seconds <= 0) return null
        val host = sanitizeHost(match.groupValues[2])
        // Bucket expiry to 5s window if caller cannot provide an exact expiry timestamp
        val computedExpiry = stableExpiresAtEpochMs
            ?: (((nowEpochMs + seconds * 1_000L) + 2_500L) / 5_000L) * 5_000L
        return RateLimitCooldownAlert(
            host = host,
            remainingSeconds = seconds,
            expiresAtEpochMs = computedExpiry,
        )
    }

    private fun fallbackHostExtract(raw: String): String {
        val withoutScheme = raw.substringAfter("://", raw)
        val authority = withoutScheme
            .substringBefore("/")
            .substringBefore("?")
            .substringBefore("#")
        val hostOnly = authority
            .substringAfterLast("@", authority)
            .trim()
            .trimEnd('.')
            .lowercase(Locale.US)
        return hostOnly.ifEmpty { "unknown-host" }
    }
}
