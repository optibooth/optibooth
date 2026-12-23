package de.optibooth.share

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import de.optibooth.core.Log
import de.optibooth.core.LogTags
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.emptyFlow
import java.net.Inet4Address

/** Seam for the networks the device is connected to (fake in JVM tests). */
interface LanNetworkMonitor {
    /**
     * IPv4 addresses on Wi-Fi and Ethernet, again after every change; empty once the last network is
     * gone. Hotspots the device opens itself are not included (app hotspot: [GuestHotspot.state]).
     */
    val addresses: Flow<Set<String>>
}

/** No network changes (tests, previews). */
object NoLanNetworkMonitor : LanNetworkMonitor {
    override val addresses: Flow<Set<String>> = emptyFlow()
}

/** The system callback is registered exactly while [addresses] is collected. */
class ConnectivityLanNetworkMonitor(context: Context) : LanNetworkMonitor {
    private val connectivity = context.applicationContext.getSystemService(ConnectivityManager::class.java)

    override val addresses: Flow<Set<String>> = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            // Callbacks of one registration arrive one after the other on the same thread.
            private val byNetwork = HashMap<Network, Set<String>>()

            /** Also follows every onAvailable. */
            override fun onLinkPropertiesChanged(network: Network, link: LinkProperties) {
                byNetwork[network] = link.linkAddresses.map { it.address }
                    .filterIsInstance<Inet4Address>()
                    .mapNotNullTo(HashSet()) { it.hostAddress }
                publish()
            }

            override fun onLost(network: Network) {
                byNetwork.remove(network)
                publish()
            }

            private fun publish() {
                trySend(byNetwork.values.flatten().toSet())
            }
        }
        // Transports only, no NET_CAPABILITY_INTERNET/VALIDATED: the booth Wi-Fi is often offline.
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .build()
        val registered = runCatching { connectivity.registerNetworkCallback(request, callback) }
            .onFailure { Log.w(LogTags.APP, "LAN_MONITOR_FAILED", it) }
            .isSuccess
        awaitClose { if (registered) connectivity.unregisterNetworkCallback(callback) }
    }.conflate()
}
