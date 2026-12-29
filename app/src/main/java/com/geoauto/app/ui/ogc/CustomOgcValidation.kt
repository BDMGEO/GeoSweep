package com.geoauto.app.ui.ogc

import com.geoauto.app.ui.isAllowedCleartextHost
import com.geoauto.app.ui.validateEndpoint
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal const val MAX_IMPORT_PAYLOAD_CHARS = 64 * 1024

internal fun validateImportPayloadLength(rawPayload: String): String? =
    if (rawPayload.length > MAX_IMPORT_PAYLOAD_CHARS) {
        "Import payload exceeds the 64 KB size limit."
    } else {
        null
    }

internal fun extractDiscoveryBaseUrl(rawUrl: String): String? {
    val clean = rawUrl.trim().substringBefore('?').substringBefore('#')
    val collectionsIndex = clean.indexOf("/collections/", ignoreCase = true)
    val baseCandidate = if (collectionsIndex > 0) {
        clean.substring(0, collectionsIndex)
    } else {
        clean
    }
    return validateEndpoint(baseCandidate)
}

internal fun isValidHttpsWebMercatorTileTemplate(normalizedTemplate: String): Boolean {
    val hasOrder = normalizedTemplate.indexOf("{z}") >= 0 &&
        normalizedTemplate.indexOf("{y}") > normalizedTemplate.indexOf("{z}") &&
        normalizedTemplate.indexOf("{x}") > normalizedTemplate.indexOf("{y}")
    if (!hasOrder) return false

    val probe = normalizedTemplate
        .replace("{z}", "0")
        .replace("{y}", "0")
        .replace("{x}", "0")
        .toHttpUrlOrNull() ?: return false
    val allowedScheme = probe.scheme == "https" ||
        (probe.scheme == "http" && isAllowedCleartextHost(probe.host))
    return allowedScheme && probe.username.isEmpty() && probe.password.isEmpty()
}
