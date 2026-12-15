package dev.caraalink.wireless

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import dev.caraalink.diagnostics.logSwallowedFailure

/**
 * Watches the phone's own LAN address while a session streams and reports
 * when it changes, so a DHCP renewal can trigger a fresh discovery instead of
 * leaving the car dialled at a stale address mid-drive.
 *
 * Event-driven by construction: no timers, and no discovery runs in between,
 * so a long drive adds no wake-ups -- only already-registered system
 * callbacks. [onAddressChanged] fires only when the address really changed,
 * not on the unrelated network callbacks Android emits (DNS, routes, MTU).
 *
 * Two registrations on purpose, because neither alone covers both modes: the
 * default network is the Wi-Fi station in normal use but is *cellular* while
 * the phone hosts the hotspot, and a Wi-Fi transport request surfaces the
 * station network without the AP one. Each registration gets its own callback
 * object -- ConnectivityManager tracks callbacks by object identity, so
 * reusing one instance would silently drop the first registration.
 *
 * The address is read from the wlan/ap interfaces rather than from a network
 * object: [LanLink] dials from that address, and in hotspot mode it belongs
 * to the AP interface, not to the active network.
 */
internal class NetworkWatcher(
    private val context: Context,
    private val onAddressChanged: (newLocal: String) -> Unit,
) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var registeredDefault = false
    private var registeredWifi = false
    private var lastAddress: String? = null

    /** One callback per registration; see the class comment. */
    private fun newCallback() = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(network: Network, props: LinkProperties) = checkForChange()

        override fun onAvailable(network: Network) = checkForChange()

        override fun onLost(network: Network) {
            // One network going away does not end the watch: the other
            // registration may still be live (station lost while the AP is
            // up, or the reverse). Re-baseline instead of unregistering from
            // inside a callback, which ConnectivityManager does not allow
            // safely. Teardown unregisters from stop().
            lastAddress = lanAddress()
        }
    }

    private val defaultCallback = newCallback()
    private val wifiCallback = newCallback()

    /** Compares the current LAN address against the last one seen. */
    private fun checkForChange() {
        val address = lanAddress() ?: return
        val previous = lastAddress
        lastAddress = address
        if (previous != null && previous != address) onAddressChanged(address)
    }

    /** Starts watching; a no-op when already watching or no LAN address is up. */
    fun start() {
        if (registeredDefault || registeredWifi) return
        val cm = connectivity ?: return
        // Baseline first, so the first callback is not mistaken for a change.
        lastAddress = lanAddress()
        runCatching { cm.registerDefaultNetworkCallback(defaultCallback) }
            .onSuccess { registeredDefault = true }
            .logSwallowedFailure(context, "network-watcher")
        // Covers hotspot mode, where the default network is cellular while the
        // car sits on the AP interface this request surfaces.
        runCatching { cm.registerNetworkCallback(wifiRequest, wifiCallback) }
            .onSuccess { registeredWifi = true }
            .logSwallowedFailure(context, "network-watcher")
    }

    fun stop() {
        val cm = connectivity
        if (registeredDefault) {
            runCatching { cm?.unregisterNetworkCallback(defaultCallback) }
                .logSwallowedFailure(context, "network-watcher")
            registeredDefault = false
        }
        if (registeredWifi) {
            runCatching { cm?.unregisterNetworkCallback(wifiCallback) }
                .logSwallowedFailure(context, "network-watcher")
            registeredWifi = false
        }
        lastAddress = null
    }

    private fun lanAddress(): String? =
        firstUsableIpv4(networkInterfaceSnapshot(), LAN_INTERFACE_PREFIXES)?.hostAddress

    private companion object {
        /** The interfaces [LanLink] dials from: Wi-Fi station and the phone's own AP. */
        val LAN_INTERFACE_PREFIXES = listOf("wlan", "ap")

        val wifiRequest: NetworkRequest = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
    }
}
