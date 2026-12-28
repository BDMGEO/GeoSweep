package com.geoauto.app.networking

import android.os.Build
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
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

        parseIpv4MappedIpv6(normalized)?.let { (a, b) ->
            return isLocalOrLanIpv4(a, b)
        }

        val ipv4Parts = normalized.split('.')
        if (ipv4Parts.size == 4 && ipv4Parts.all { it.toIntOrNull() in 0..255 }) {
            return isLocalOrLanIpv4(ipv4Parts[0].toInt(), ipv4Parts[1].toInt())
        }
        return false
    }

    private fun isLocalOrLanIpv4(a: Int, b: Int): Boolean = when {
        a == 0 -> true
        a == 10 -> true
        a == 100 && b in 64..127 -> true
        a == 127 -> true
        a == 169 && b == 254 -> true
        a == 172 && b in 16..31 -> true
        a == 192 && b == 168 -> true
        else -> false
    }

    private fun parseIpv4MappedIpv6(normalized: String): Pair<Int, Int>? {
        if (!normalized.contains(':')) return null
        val markerIndex = normalized.lastIndexOf(":ffff:")
        if (markerIndex < 0) return null
        val prefix = normalized.substring(0, markerIndex)
        val prefixParts = prefix.split(':')
        val nonEmptyGroups = prefixParts.filter { it.isNotEmpty() }
        val allZeroGroups = nonEmptyGroups.all { group ->
            group.length <= 4 && group.all { it == '0' }
        }
        val validPrefix = allZeroGroups && (
            prefix == ":" ||
                (prefix.endsWith(':') && nonEmptyGroups.size in 1..4) ||
                (!prefix.endsWith(':') && prefixParts.size == 5 && nonEmptyGroups.size == 5)
            )
        if (!validPrefix) return null

        val suffix = normalized.substring(markerIndex + ":ffff:".length)
        val ipv4Parts = suffix.split('.')
        if (ipv4Parts.size == 4 && ipv4Parts.all { it.toIntOrNull() in 0..255 }) {
            return ipv4Parts[0].toInt() to ipv4Parts[1].toInt()
        }
        val hexParts = suffix.split(':')
        if (hexParts.size == 2) {
            val hi = hexParts[0].takeIf { it.length in 1..4 }?.toIntOrNull(16) ?: return null
            val lo = hexParts[1].takeIf { it.length in 1..4 }?.toIntOrNull(16) ?: return null
            if (hi in 0..0xFFFF && lo in 0..0xFFFF) {
                return ((hi ushr 8) and 0xFF) to (hi and 0xFF)
            }
        }
        return null
    }

    fun isLocalOrLanHost(host: String): Boolean {
        if (isLiteralLocalOrLanHost(host)) return true
        val normalized = host.trim().trimStart('[').trimEnd(']').lowercase()
        if (normalized.isEmpty()) return false

        return runCatching {
            val addr = InetAddress.getByName(normalized)
            addr.isLoopbackAddress || addr.isAnyLocalAddress ||
                addr.isSiteLocalAddress || addr.isLinkLocalAddress ||
                (addr is Inet4Address && (
                    (addr.address[0].toInt() and 0xFF == 10) ||
                        (addr.address[0].toInt() and 0xFF == 100 &&
                            (addr.address[1].toInt() and 0xFF) in 64..127)
                    )) ||
                (addr is Inet6Address && (addr.address[0].toInt() and 0xFE) == 0xFC)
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
