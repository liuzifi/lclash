package com.lclash.service.modules

import android.app.Service
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import androidx.core.content.getSystemService
import com.lclash.core.Core
import com.lclash.service.GlobalState
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap

private const val DNS_PREFS_NAME = "lclash_dns_cache"
private const val DNS_PREFS_KEY = "last_dns_list"
private const val DNS_PREFS_JOIN = "|"
private const val DNS_PORT = 53

private data class NetworkInfo(
    @Volatile var losingUntilMillis: Long = 0,
    @Volatile var dnsList: List<InetAddress> = emptyList(),
) {
    val priorityPenalty: Int
        get() = if (losingUntilMillis > System.currentTimeMillis()) 10 else 0
}

internal class NetworkObserveModule(private val service: Service) : ServiceModule {
    private val networkInfos = ConcurrentHashMap<Network, NetworkInfo>()
    private val connectivity by lazy {
        service.getSystemService<ConnectivityManager>()
    }
    private var currentDnsList = listOf<String>()
    private val prefs by lazy {
        service.getSharedPreferences(DNS_PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val request = NetworkRequest.Builder().apply {
        addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            addCapability(NetworkCapabilities.NET_CAPABILITY_FOREGROUND)
        }
        addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
    }.build()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            networkInfos[network] = NetworkInfo()
            updateDns()
        }

        override fun onLosing(network: Network, maxMsToLive: Int) {
            networkInfos[network]?.losingUntilMillis = System.currentTimeMillis() + maxMsToLive
            updateDns()
        }

        override fun onLost(network: Network) {
            networkInfos.remove(network)
            updateDns()
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            networkInfos.getOrPut(network) { NetworkInfo() }.dnsList = linkProperties.dnsServers
            updateDns()
        }
    }

    override fun start() {
        // Reuse the last working DNS list before callbacks arrive (covers process restart).
        if (currentDnsList.isEmpty()) {
            val persisted = loadPersistedDns()
            if (persisted.isNotEmpty()) {
                currentDnsList = persisted
                runCatching { Core.updateDNS(persisted.joinToString(",")) }
            }
        }
        runCatching { connectivity?.registerNetworkCallback(request, callback) }
            .onFailure { GlobalState.log("registerNetworkCallback failed: $it") }
    }

    private fun networkPriority(entry: Map.Entry<Network, NetworkInfo>): Int {
        val capabilities = connectivity?.getNetworkCapabilities(entry.key)
        return when {
            capabilities == null -> 100
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> 90
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> 0
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> 1
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_USB) -> 2

            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> 3
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> 4
            else -> 20
        } + entry.value.priorityPenalty
    }

    @Synchronized
    private fun updateDns() {
        val dnsList = networkInfos.asSequence()
            .minByOrNull(::networkPriority)
            ?.value
            ?.dnsList
            .orEmpty()
            .map { address -> address.asSocketAddressText() }
            .distinct()
        if (dnsList == currentDnsList) {
            return
        }
        currentDnsList = dnsList
        runCatching { Core.updateDNS(dnsList.joinToString(",")) }
            .onFailure { GlobalState.log("Core.updateDNS failed: $it") }
        if (dnsList.isNotEmpty()) {
            prefs.edit().putString(DNS_PREFS_KEY, dnsList.joinToString(DNS_PREFS_JOIN)).apply()
        }
    }

    private fun loadPersistedDns(): List<String> =
        prefs.getString(DNS_PREFS_KEY, "")
            ?.split(DNS_PREFS_JOIN)
            ?.filter { it.isNotEmpty() }
            ?: emptyList()

    override fun stop() {
        try {
            runCatching { connectivity?.unregisterNetworkCallback(callback) }
        } finally {
            networkInfos.clear()
            currentDnsList = emptyList()
        }
    }
}

private fun InetAddress.asSocketAddressText(): String = when (this) {
    is Inet6Address -> "[$hostAddress]:$DNS_PORT"
    is Inet4Address -> "$hostAddress:$DNS_PORT"
    else -> error("Unsupported address type: ${javaClass.name}")
}
