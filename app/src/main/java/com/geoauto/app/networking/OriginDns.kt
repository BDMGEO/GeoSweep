package com.geoauto.app.networking

import okhttp3.Dns
import java.net.InetAddress
import java.net.UnknownHostException

/** Check the actual route candidates returned to OkHttp on every lookup. */
internal class OriginDns(private val resolver: Dns = Dns.SYSTEM) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val answers = resolver.lookup(hostname)
        val host = hostname.trimEnd('.')
        val local = LocalNetworkGuard.isLiteralLocalOrLanHost(host)
        if (answers.isEmpty() || answers.any { address ->
                address.isAnyLocalAddress || address.isMulticastAddress ||
                    (address.isLoopbackAddress && !SafeRedirectAndSizeInterceptor.isLoopbackHost(host)) ||
                    (!local && (address.isLinkLocalAddress || address.isSiteLocalAddress ||
                        LocalNetworkGuard.isLiteralLocalOrLanHost(address.hostAddress.orEmpty())))
            }) {
            throw UnknownHostException("Blocked restricted address for $hostname")
        }
        return answers
    }
}
