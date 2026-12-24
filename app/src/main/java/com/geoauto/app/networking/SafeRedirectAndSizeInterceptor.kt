package com.geoauto.app.networking

import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import java.io.IOException
import java.net.InetAddress
import java.util.Locale

/**
 * Blocks redirects from non-local origins to loopback, private/RFC1918, link-local, ULA IPv6,
 * `.local`, or unspecified (`0.0.0.0` / `::`) targets and enforces response size ceilings
 * (512 KiB for EDR responses, 5 MiB for tile/other responses).
 */
class SafeRedirectAndSizeInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)

        if (response.isRedirect) {
            val location = response.header("Location")
            val target = location?.let { request.url.resolve(it) }
            if (target != null &&
                (target.host != request.url.host || target.port != request.url.port ||
                    target.scheme != request.url.scheme) &&
                LocalNetworkGuard.isLiteralLocalOrLanHost(target.host.trimEnd('.'))
            ) {
                response.close()
                throw IOException("Blocked unsafe redirect from ${request.url.host} to local/private target ${target.host}")
            }
        }

        val maxBytes = maxBytesFor(request)
        val headerLength = response.header("Content-Length")?.toLongOrNull()
        val body = response.body
        val bodyLength = body?.contentLength() ?: -1L
        if ((headerLength != null && headerLength > maxBytes) || bodyLength > maxBytes) {
            response.close()
            throw IOException("Response exceeds ${formatCap(maxBytes)} cap")
        }

        if (body == null) return response
        val boundedBody = BoundedResponseBody(body, maxBytes)
        return response.newBuilder().body(boundedBody).build()
    }

    private fun maxBytesFor(request: Request): Long {
        val layerHeader = request.header("X-GeoAuto-Layer-Id")
        val path = request.url.encodedPath
        val isEdr = layerHeader == "edr-identify" ||
            path.endsWith("/position") ||
            request.url.queryParameter("coords") != null
        return if (isEdr) MAX_EDR_RESPONSE_BYTES else MAX_TILE_RESPONSE_BYTES
    }

    private class BoundedResponseBody(
        private val delegate: ResponseBody,
        private val maxBytes: Long
    ) : ResponseBody() {
        override fun contentType(): MediaType? = delegate.contentType()
        override fun contentLength(): Long = delegate.contentLength()

        override fun source(): BufferedSource {
            val limited = object : ForwardingSource(delegate.source()) {
                private var totalRead = 0L

                override fun read(sink: Buffer, byteCount: Long): Long {
                    val read = super.read(sink, byteCount)
                    if (read > 0L) {
                        totalRead += read
                        if (totalRead > maxBytes) {
                            throw IOException("Response body exceeded ${formatCap(maxBytes)} cap")
                        }
                    }
                    return read
                }
            }
            return limited.buffer()
        }

        override fun close() {
            delegate.close()
        }
    }

    companion object {
        const val MAX_EDR_RESPONSE_BYTES = 512L * 1024L
        const val MAX_TILE_RESPONSE_BYTES = 5L * 1024L * 1024L

        private fun formatCap(maxBytes: Long): String =
            if (maxBytes >= 1024L * 1024L && maxBytes % (1024L * 1024L) == 0L) {
                "${maxBytes / (1024L * 1024L)} MiB"
            } else {
                "${maxBytes / 1024L} KiB"
            }

        fun isLoopbackHost(host: String): Boolean {
            val normalized = host.trim().trimStart('[').trimEnd(']').lowercase(Locale.ROOT)
            if (normalized == "localhost" ||
                normalized == "::1" ||
                normalized == "0:0:0:0:0:0:0:1" ||
                normalized == "0.0.0.0" ||
                normalized == "::" ||
                normalized == "0:0:0:0:0:0:0:0"
            ) {
                return true
            }
            if (normalized.startsWith("127.") || normalized.startsWith("::ffff:")) {
                return runCatching {
                    val addr = InetAddress.getByName(normalized)
                    addr.isLoopbackAddress || addr.isAnyLocalAddress
                }.getOrDefault(normalized.startsWith("127."))
            }
            return false
        }

        fun isLocalOrRestrictedTarget(host: String): Boolean =
            isLoopbackHost(host) || LocalNetworkGuard.isLocalOrLanHost(host)
    }
}
