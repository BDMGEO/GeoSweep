package com.geoauto.app.networking

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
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
    private var lastTransport: NetworkTransport? = null
    private var lastNetworkKey: String? = null

    fun registerHttpClient(client: OkHttpClient?) {
        httpClient = client
    }

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = publishNetwork(network)
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) =
            publishNetwork(network)
        override fun onLost(network: Network) = publishNetwork(connectivityManager.activeNetwork)
        override fun onUnavailable() = publishOffline()
    }

    @Synchronized
    fun start() {
        if (started) return
        started = true
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        connectivityManager.registerNetworkCallback(request, callback)
        publishNetwork(connectivityManager.activeNetwork)
    }

    @Synchronized
    fun stop() {
        if (!started) return
        started = false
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

    private fun publishNetwork(network: Network?) {
        if (network == null) {
            publishOffline()
            return
        }
        val capabilities = connectivityManager.getNetworkCapabilities(network)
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

    @Synchronized
    private fun evictIfNetworkChanged(transport: NetworkTransport, networkKey: String) {
        val previousTransport = lastTransport
        val previousKey = lastNetworkKey
        lastTransport = transport
        lastNetworkKey = networkKey
        if (previousTransport != null && (previousTransport != transport || previousKey != networkKey)) {
            evictConnectionPool(httpClient)
        }
    }

    internal companion object {
        fun evictConnectionPool(client: OkHttpClient?) {
            client?.connectionPool?.evictAll()
        }
    }
}
