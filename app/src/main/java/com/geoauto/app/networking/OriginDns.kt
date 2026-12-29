package com.geoauto.app.networking

import okhttp3.Dns
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Locale

/** Check the actual route candidates returned to OkHttp on every lookup. */
internal class OriginDns(private val resolver: Dns = Dns.SYSTEM) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val answers = resolver.lookup(hostname)
        val host = hostname.trimEnd('.')
        val local = LocalNetworkGuard.isLiteralLocalOrLanHost(host)
        val isTailscaleMagicDns = host.lowercase(Locale.ROOT).endsWith(".ts.net")
        if (answers.isEmpty() || answers.any { address ->
                val isTailscaleCgnat = isTailscaleMagicDns && isCgnatIpv4(address)
                address.isAnyLocalAddress || address.isMulticastAddress ||
                    (address.isLoopbackAddress && !SafeRedirectAndSizeInterceptor.isLoopbackHost(host)) ||
                    (!local && !isTailscaleCgnat && (address.isLinkLocalAddress || address.isSiteLocalAddress ||
                        LocalNetworkGuard.isLiteralLocalOrLanHost(address.hostAddress.orEmpty())))
            }) {
            throw UnknownHostException("Blocked restricted address for $hostname")
        }
        return prioritizeIpv4BeforeIpv6(answers)
    }

    private fun isCgnatIpv4(address: InetAddress): Boolean {
        if (address !is Inet4Address) return false
        val octets = address.address
        val first = octets[0].toInt() and 0xFF
        val second = octets[1].toInt() and 0xFF
        return first == 100 && second in 64..127
    }

    companion object {
        /**
         * OkHttp 4.x connects to candidate routes sequentially without RFC 8305 Happy Eyeballs,
         * stalling for the full connectTimeout when an upstream AAAA route drops packets
         * (e.g. IEM radar on IPv4-only / broken-IPv6 networks). Prefer IPv4 candidates when
         * dual-stack answers are present while retaining all IPv6 candidates as fallbacks.
         */
        internal fun prioritizeIpv4BeforeIpv6(answers: List<InetAddress>): List<InetAddress> {
            val hasIpv4 = answers.any { it is Inet4Address }
            val hasIpv6 = answers.any { it is Inet6Address }
            return if (hasIpv4 && hasIpv6) {
                answers.sortedBy { if (it is Inet4Address) 0 else 1 }
            } else {
                answers
            }
        }
    }
}
