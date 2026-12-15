package dev.caraalink.wireless

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import dev.caraalink.diagnostics.logSwallowedFailure
import java.net.Inet4Address

/**
 * Watches the phone's Wi-Fi address while a LAN session streams and reports
 * when it changes. Event-driven on purpose: mDNS discovery stays stopped
 * between events, so a long drive costs no discovery wake-ups, yet a DHCP
 * renewal (the usual reason a connected car "disappears") is still noticed.
 *
 * [onAddressChanged] fires only when the IPv4 on that network really changed
 * -- not on the many unrelated link-property callbacks Android emits (DNS
 * servers, routes, MTU), which would otherwise trigger pointless reconnects.
 */
internal class NetworkWatcher(
    private val context: Context,
    private val onAddressChanged: (newLocal: String) -> Unit,
) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var registered = false
    private var lastAddress: String? = null

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(network: Network, props: LinkProperties) {
            val address = props.usableIpv4()?.hostAddress ?: return
            // The first report only records the baseline; reconnecting there
            // would fire right after every successful connect.
            val previous = lastAddress
            lastAddress = address
            if (previous != null && previous != address) onAddressChanged(address)
        }

        override fun onLost(network: Network) {
            // Network gone: nothing left to watch. The transport fails on its
            // own and its reconnect path takes over from here.
            stop()
        }
    }

    /** Starts watching; a no-op when already watching or no Wi-Fi is up. */
    fun start() {
        val cm = connectivity
        val network = cm?.activeNetwork
        if (registered || cm == null || network == null) return
        lastAddress = cm.getLinkProperties(network)?.usableIpv4()?.hostAddress
        runCatching { cm.registerNetworkCallback(request, callback) }
            .onSuccess { registered = true }
            .logSwallowedFailure(context, "network-watcher")
    }

    fun stop() {
        if (!registered) return
        runCatching { connectivity?.unregisterNetworkCallback(callback) }
            .logSwallowedFailure(context, "network-watcher")
        registered = false
        lastAddress = null
    }

    private companion object {
        val request: NetworkRequest = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
    }
}

/** The address a LAN reconnect would use: first non-loopback, non-link-local IPv4. */
internal fun LinkProperties.usableIpv4(): Inet4Address? =
    linkAddresses.mapNotNull { it.address as? Inet4Address }
        .firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }
