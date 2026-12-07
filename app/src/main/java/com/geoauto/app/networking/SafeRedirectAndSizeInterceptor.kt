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

/**
 * Blocks redirects from non-loopback origins to loopback targets (`127.0.0.1`, `localhost`, `::1`)
 * and enforces response size ceilings (2 MiB for EDR responses, 5 MiB for tile/other responses).
 */
class SafeRedirectAndSizeInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)

        if (response.isRedirect) {
            val location = response.header("Location")
            val target = location?.let { request.url.resolve(it) }
            if (target != null && !isLoopbackHost(request.url.host) && isLoopbackHost(target.host)) {
                response.close()
                throw IOException("Blocked unsafe redirect from ${request.url.host} to loopback target ${target.host}")
            }
        }

        val maxBytes = maxBytesFor(request)
        val headerLength = response.header("Content-Length")?.toLongOrNull()
        val body = response.body
        val bodyLength = body?.contentLength() ?: -1L
        if ((headerLength != null && headerLength > maxBytes) || bodyLength > maxBytes) {
            response.close()
            throw IOException("Response exceeds ${maxBytes / (1024L * 1024L)} MiB cap")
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
                            throw IOException("Response body exceeded ${maxBytes / (1024L * 1024L)} MiB cap")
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
        const val MAX_EDR_RESPONSE_BYTES = 2L * 1024L * 1024L
        const val MAX_TILE_RESPONSE_BYTES = 5L * 1024L * 1024L

        fun isLoopbackHost(host: String): Boolean {
            val normalized = host.trim().trimStart('[').trimEnd(']').lowercase()
            if (normalized == "localhost" || normalized == "::1" || normalized == "0:0:0:0:0:0:0:1") {
                return true
            }
            if (normalized.startsWith("127.")) {
                return runCatching { InetAddress.getByName(normalized).isLoopbackAddress }.getOrDefault(true)
            }
            return false
        }
    }
}
