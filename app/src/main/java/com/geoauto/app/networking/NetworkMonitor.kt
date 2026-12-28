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

    private val lifecycleGate = NetworkLifecycleGate(telemetry)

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

    fun start() {
        val didStart = lifecycleGate.start {
            connectivityManager.registerDefaultNetworkCallback(callback)
        }
        if (didStart) {
            publishNetwork(connectivityManager.activeNetwork)
        }
    }

    fun stop() {
        lifecycleGate.stop {
            runCatching { connectivityManager.unregisterNetworkCallback(callback) }
        }
    }

    fun resetSessionStats() = telemetry.resetSessionStats()

    private fun publishOffline() {
        lifecycleGate.publishIfStarted(
            transport = NetworkTransport.OFFLINE,
            networkKey = "offline",
            isMetered = false,
            downstreamKbps = 0,
            upstreamKbps = 0,
            onEvict = { evictConnectionPool(httpClient) }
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
        val isMetered = !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        lifecycleGate.publishIfStarted(
            transport = transport,
            networkKey = "${network.hashCode()}-$transport",
            isMetered = isMetered,
            downstreamKbps = capabilities.linkDownstreamBandwidthKbps,
            upstreamKbps = capabilities.linkUpstreamBandwidthKbps,
            onEvict = { evictConnectionPool(httpClient) }
        )
    }

    internal class NetworkLifecycleGate(
        private val telemetry: NetworkTelemetryStore,
        private val transitionTracker: NetworkTransitionTracker = NetworkTransitionTracker()
    ) {
        private val lock = Any()

        @Volatile
        var started: Boolean = false
            private set

        fun start(onStart: () -> Unit): Boolean = synchronized(lock) {
            if (started) return false
            started = true
            onStart()
            true
        }

        fun stop(onStop: () -> Unit): Boolean = synchronized(lock) {
            if (!started) return false
            started = false
            transitionTracker.reset()
            onStop()
            true
        }

        fun publishIfStarted(
            transport: NetworkTransport,
            networkKey: String,
            isMetered: Boolean,
            downstreamKbps: Int,
            upstreamKbps: Int,
            onEvict: () -> Unit
        ): Boolean {
            val shouldEvict = synchronized(lock) {
                if (!started) return false
                val evict = transitionTracker.recordAndShouldEvict(transport, networkKey)
                telemetry.updateNetwork(
                    transport = transport,
                    isMetered = isMetered,
                    downstreamKbps = downstreamKbps,
                    upstreamKbps = upstreamKbps
                )
                evict
            }
            if (shouldEvict) {
                onEvict()
            }
            return true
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
