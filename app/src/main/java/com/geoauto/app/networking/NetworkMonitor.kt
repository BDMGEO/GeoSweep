package com.geoauto.app.networking

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.StateFlow
import okhttp3.OkHttpClient

class NetworkMonitor(
    context: Context,
    private val telemetry: NetworkTelemetryStore = NetworkTelemetryStore(),
    @Volatile private var httpClient: OkHttpClient? = null
) {
    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    val state: StateFlow<NetworkStats> = telemetry.state

    private var started = false
    private val transitionTracker = NetworkTransitionTracker()

    fun registerHttpClient(client: OkHttpClient?) {
        httpClient = client
    }

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = publishNetwork(network)
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) =
            publishNetwork(network, capabilities)
        override fun onLost(network: Network) {
            val active = connectivityManager.activeNetwork
            if (active == null || active == network) {
                publishOffline()
            } else {
                publishNetwork(active)
            }
        }
        override fun onUnavailable() = publishOffline()
    }

    @Synchronized
    fun start() {
        if (started) return
        started = true
        connectivityManager.registerDefaultNetworkCallback(callback)
        publishNetwork(connectivityManager.activeNetwork)
    }

    @Synchronized
    fun stop() {
        if (!started) return
        started = false
        transitionTracker.reset()
        runCatching { connectivityManager.unregisterNetworkCallback(callback) }
    }

    fun resetSessionStats() = telemetry.resetSessionStats()

    private fun publishOffline() {
        evictIfNetworkChanged(NetworkTransport.OFFLINE, "offline")
        telemetry.updateNetwork(
            transport = NetworkTransport.OFFLINE,
            isMetered = false,
            downstreamKbps = 0,
            upstreamKbps = 0
        )
    }

    private fun publishNetwork(network: Network?, capabilitiesOverride: NetworkCapabilities? = null) {
        if (network == null) {
            publishOffline()
            return
        }
        val capabilities = capabilitiesOverride ?: connectivityManager.getNetworkCapabilities(network)
        if (capabilities == null ||
            !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        ) {
            publishOffline()
            return
        }

        val transport = when {
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> NetworkTransport.VPN
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkTransport.WIFI
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkTransport.CELLULAR
            else -> NetworkTransport.UNKNOWN
        }
        evictIfNetworkChanged(transport, "${network.hashCode()}-$transport")
        val isMetered = !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        telemetry.updateNetwork(
            transport = transport,
            isMetered = isMetered,
            downstreamKbps = capabilities.linkDownstreamBandwidthKbps,
            upstreamKbps = capabilities.linkUpstreamBandwidthKbps
        )
    }

    private fun evictIfNetworkChanged(transport: NetworkTransport, networkKey: String) {
        if (transitionTracker.recordAndShouldEvict(transport, networkKey)) {
            evictConnectionPool(httpClient)
        }
    }

    internal class NetworkTransitionTracker {
        private var lastTransport: NetworkTransport? = null
        private var lastNetworkKey: String? = null

        @Synchronized
        fun recordAndShouldEvict(transport: NetworkTransport, networkKey: String): Boolean {
            val previousTransport = lastTransport
            val previousKey = lastNetworkKey
            if (previousTransport == transport && previousKey == networkKey) {
                return false
            }
            lastTransport = transport
            lastNetworkKey = networkKey
            return previousTransport != null
        }

        @Synchronized
        fun reset() {
            lastTransport = null
            lastNetworkKey = null
        }
    }

    internal companion object {
        fun evictConnectionPool(client: OkHttpClient?) {
            client?.connectionPool?.evictAll()
        }
    }
}
