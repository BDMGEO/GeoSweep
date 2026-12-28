package com.geoauto.app.diagnostics

import java.net.URI
import java.util.ArrayDeque

data class HttpDiagnosticEvent(
    val timestampMillis: Long,
    val method: String,
    val url: String,
    val statusCode: Int?,
    val durationMillis: Long,
    val errorClass: String? = null,
    val fromCache: Boolean = false,
    val isLocalCooldown: Boolean = false
)

/**
 * Metadata-only in-memory diagnostics. Headers, response bodies, and query values are
 * deliberately never accepted or retained.
 */
class DiagnosticsLogger(private val capacity: Int = DEFAULT_CAPACITY) {
    private val events = ArrayDeque<HttpDiagnosticEvent>()

    init {
        require(capacity > 0)
    }

    @Synchronized
    fun record(
        timestampMillis: Long,
        method: String,
        url: String,
        statusCode: Int?,
        durationMillis: Long,
        errorClass: String? = null,
        fromCache: Boolean = false,
        isLocalCooldown: Boolean = false
    ) {
        val safeErrorClass = errorClass
            ?.filter { it.isLetterOrDigit() || it == '_' || it == '$' || it == '.' }
            ?.take(MAX_ERROR_CLASS_LENGTH)
            ?.ifBlank { null }
        events.addLast(
            HttpDiagnosticEvent(
                timestampMillis = timestampMillis,
                method = method.filter { it.isLetter() }.take(MAX_METHOD_LENGTH),
                url = redactUrl(url),
                statusCode = statusCode,
                durationMillis = durationMillis.coerceAtLeast(0),
                errorClass = safeErrorClass,
                fromCache = fromCache,
                isLocalCooldown = isLocalCooldown
            )
        )
        while (events.size > capacity) events.removeFirst()
    }

    @Synchronized
    fun recentEvents(): List<HttpDiagnosticEvent> = events.toList()

    @Synchronized
    fun clear() = events.clear()

    private fun redactUrl(rawUrl: String): String {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return REDACTED_URL
        val scheme = uri.scheme ?: return REDACTED_URL
        val host = uri.host ?: return REDACTED_URL
        val port = if (uri.port >= 0) ":${uri.port}" else ""
        val query = if (uri.rawQuery.isNullOrEmpty()) "" else "?[REDACTED]"
        return "$scheme://$host$port$query"
    }

    companion object {
        const val DEFAULT_CAPACITY = 50
        private const val MAX_METHOD_LENGTH = 12
        private const val MAX_ERROR_CLASS_LENGTH = 64
        private const val REDACTED_URL = "[REDACTED URL]"
        private val AUTH_HEADER_REGEX = Regex("(?i)(Authorization\\s*:\\s*)?(Bearer|Basic|Digest|Token)\\s+[A-Za-z0-9._~+/=-]+")
        private val API_KEY_HEADER_REGEX = Regex("(?i)((?:X-API-Key|X-Auth-Token|Api-Key|Ocp-Apim-Subscription-Key|X-Access-Token|X-Token)\\s*:\\s*)\\S+")
        private val QUERY_SECRET_REGEX = Regex("(?i)([?&](?:token|access_token|id_token|api_key|api-key|apikey|key|auth|authorization|auth_token|auth-token|bearer|jwt|session_id|client_secret|x-api-key|x_api_key|ocp-apim-subscription-key|secret|sig|signature|password|credential)=)[^&\\s]+")
        private val ENCODED_QUERY_SECRET_REGEX = Regex("(?i)((?:%3f|%26)(?:token|access_token|id_token|api_key|api-key|apikey|key|auth|authorization|auth_token|auth-token|bearer|jwt|session_id|client_secret|x-api-key|x_api_key|ocp-apim-subscription-key|secret|sig|signature|password|credential)(?:%3d|=))[^&%\\s]+")
        private val URL_USERINFO_REGEX = Regex("(?i)(https?://)[^/\\s@]+@")
        private val WKT_POINT_REGEX = Regex("(?i)POINT\\s*\\(\\s*-?\\d+(?:\\.\\d+)?\\s+-?\\d+(?:\\.\\d+)?\\s*\\)")
        private val URL_PATH_REGEX = Regex("(?i)(https?://[^/\\s?#]+)(/[^\\s?#]*)")
        private val WINDOWS_USER_PATH_REGEX = Regex("(?i)\\b[A-Z]:\\\\Users\\\\[^\\s\\\\/]+(?:\\\\[^\\s]*)?")
        private val UNIX_USER_PATH_REGEX = Regex("(?<![A-Za-z0-9:/])/(?:home|Users|data/user/0|data/data)/[^\\s]+")

        fun sanitizeSensitiveText(raw: String): String =
            raw.replace(AUTH_HEADER_REGEX) { match ->
                val prefix = match.groupValues[1]
                val scheme = match.groupValues[2]
                "$prefix$scheme [REDACTED]"
            }
                .replace(API_KEY_HEADER_REGEX, "$1[REDACTED]")
                .replace(URL_USERINFO_REGEX, "$1[REDACTED]@")
                .replace(QUERY_SECRET_REGEX, "$1[REDACTED]")
                .replace(ENCODED_QUERY_SECRET_REGEX, "$1[REDACTED]")
                .replace(URL_PATH_REGEX, "$1/[REDACTED_PATH]")
                .replace(WINDOWS_USER_PATH_REGEX, "[REDACTED_PATH]")
                .replace(UNIX_USER_PATH_REGEX, "[REDACTED_PATH]")
                .replace(WKT_POINT_REGEX, "POINT([REDACTED])")
    }
}
