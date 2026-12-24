package com.geoauto.app.networking

import android.os.Build
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress

/**
 * Detects local/LAN destinations (`.local`, RFC 1918, link-local) and translates Android 16
 * (API 36) Local Network Protection blocks into actionable user guidance.
 */
object LocalNetworkGuard {
    /**
     * Pure syntactic check (no DNS lookup). Safe to call on the main thread.
     */
    fun isLiteralLocalOrLanHost(host: String): Boolean {
        val normalized = host.trim().trimStart('[').trimEnd(']').lowercase()
        if (normalized.isEmpty()) return false
        if (normalized == "localhost" || normalized.endsWith(".local")) return true
        if (normalized == "::1" || normalized == "0:0:0:0:0:0:0:1" ||
            normalized == "::" || normalized == "0:0:0:0:0:0:0:0") return true
        if (normalized.contains(':') && (
                normalized.substringBefore(':').toIntOrNull(16) in 0xfe80..0xfebf ||
                    normalized.startsWith("fc") ||
                    normalized.startsWith("fd")
                )
        ) {
            return true
        }

        val ipv4Parts = normalized.split('.')
        if (ipv4Parts.size == 4 && ipv4Parts.all { it.toIntOrNull() in 0..255 }) {
            val a = ipv4Parts[0].toInt()
            val b = ipv4Parts[1].toInt()
            return when {
                a == 0 -> true
                a == 10 -> true
                a == 100 && b in 64..127 -> true
                a == 127 -> true
                a == 169 && b == 254 -> true
                a == 172 && b in 16..31 -> true
                a == 192 && b == 168 -> true
                else -> false
            }
        }
        return false
    }

    fun isLocalOrLanHost(host: String): Boolean {
        if (isLiteralLocalOrLanHost(host)) return true
        val normalized = host.trim().trimStart('[').trimEnd(']').lowercase()
        if (normalized.isEmpty()) return false

        return runCatching {
            val addr = InetAddress.getByName(normalized)
            addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress ||
                (addr is Inet4Address && (
                    (addr.address[0].toInt() and 0xFF == 10) ||
                        (addr.address[0].toInt() and 0xFF == 100 &&
                            (addr.address[1].toInt() and 0xFF) in 64..127)
                    ))
        }.getOrDefault(false)
    }

    fun isLoopbackHost(host: String): Boolean =
        SafeRedirectAndSizeInterceptor.isLoopbackHost(host)

    fun mapErrorIfLanBlocked(
        host: String,
        error: Throwable,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): String? {
        if (!isLocalOrLanHost(host) || isLoopbackHost(host)) return null
        val causes = generateSequence(error) { it.cause }.toList()
        val blockedByLanPolicy = causes.any { cause ->
            if (cause is SecurityException) return@any true
            val msg = cause.message.orEmpty().lowercase()
            msg.contains("eperm") ||
                msg.contains("eacces") ||
                msg.contains("econnaborted") ||
                msg.contains("operation not permitted") ||
                msg.contains("permission denied") ||
                msg.contains("local network") ||
                (sdkInt >= 36 && msg.contains("network") && msg.contains("blocked"))
        }
        if (!blockedByLanPolicy) return null
        return "Local network access to $host was blocked by Android Local Network Protection" +
            " (API $sdkInt). Grant Local Network permission to GeoSweep in System Settings > Apps > GeoSweep > Permissions, or route your self-hosted OGC server over HTTPS via Tailscale MagicDNS."
    }

    class GuardInterceptor(
        private val sdkIntProvider: () -> Int = { Build.VERSION.SDK_INT }
    ) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            return try {
                chain.proceed(request)
            } catch (error: IOException) {
                val guidance = mapErrorIfLanBlocked(request.url.host, error, sdkIntProvider())
                if (guidance != null) throw IOException(guidance, error)
                throw error
            } catch (error: SecurityException) {
                val guidance = mapErrorIfLanBlocked(request.url.host, error, sdkIntProvider())
                    ?: "Local network access to ${request.url.host} was denied."
                throw IOException(guidance, error)
            }
        }
    }
}
