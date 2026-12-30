package com.geoauto.app.networking

import okhttp3.ResponseBody
import okio.BufferedSource

// The response owner closes the body. Probe one byte past the limit even for
// chunked responses and bodies whose declared length is too small.
private fun ResponseBody.boundedSource(maxBytes: Long): BufferedSource? {
    require(maxBytes >= 0)
    if (contentLength() > maxBytes) return null
    val source = source()
    if (maxBytes < Long.MAX_VALUE && source.request(maxBytes + 1L)) return null
    return source
}

fun ResponseBody.readBoundedBytes(maxBytes: Int): ByteArray? =
    boundedSource(maxBytes.toLong())?.readByteArray()

fun ResponseBody.readBoundedUtf8(maxBytes: Long): String? =
    boundedSource(maxBytes)?.readUtf8()

internal fun retryAfterSeconds(header: String?, nowMs: Long): Long? {
    val value = header?.trim() ?: return null
    value.toLongOrNull()?.let { return it }
    val targetMs = ServerClockInterceptor.parseRfc1123EpochMs(value) ?: return null
    // A partial second is still inside the service's cooldown.
    return ((targetMs - nowMs + 999L) / 1000L).coerceAtLeast(1L)
}
