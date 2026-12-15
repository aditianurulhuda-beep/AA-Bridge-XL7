package dev.caraalink.wireless

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import dev.caraalink.diagnostics.logSwallowedFailure

/**
 * Watches the phone's own LAN address while a session streams and reports
 * when it changes, so a DHCP renewal can trigger a fresh discovery instead of
 * leaving the car dialled at a stale address mid-drive.
 *
 * Event-driven by construction: no timers, and no discovery runs in between,
 * so a long drive adds no wake-ups -- only an already-registered system
 * callback. [onAddressChanged] fires only when the address really changed,
 * not on the unrelated network callbacks Android emits (DNS, routes, MTU).
 *
 * The address is read from the wlan/ap interfaces, not from the active
 * network: in hotspot mode the active network is *cellular* while the car
 * sits on the AP interface. [LanLink] dials from that same address, so this
 * watcher must watch the same one.
 */
internal class NetworkWatcher(
    private val context: Context,
    private val onAddressChanged: (newLocal: String) -> Unit,
) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var registered = false
    private var lastAddress: String? = null

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(network: Network, props: android.net.LinkProperties) {
            checkForChange()
        }

        override fun onAvailable(network: Network) {
            // A new network can mean a new address. Going through the same
            // comparison keeps a switch from firing as a change off a stale
            // baseline, and still catches a real move.
            checkForChange()
        }

        override fun onLost(network: Network) {
            // Network gone: nothing left to watch. Unregister off the callback
            // thread -- unregistering from inside a callback can deadlock.
            main.post { stop() }
        }
    }

    /** Compares the current LAN address against the last one seen. */
    private fun checkForChange() {
        val address = lanAddress() ?: return
        val previous = lastAddress
        lastAddress = address
        if (previous != null && previous != address) onAddressChanged(address)
    }

    /** Starts watching; a no-op when already watching or no LAN address is up. */
    fun start() {
        if (registered) return
        val cm = connectivity ?: return
        // Baseline first, so the first callback is not mistaken for a change.
        lastAddress = lanAddress()
        runCatching { cm.registerDefaultNetworkCallback(callback) }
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

    private fun lanAddress(): String? =
        firstUsableIpv4(networkInterfaceSnapshot(), LAN_INTERFACE_PREFIXES)?.hostAddress

    private companion object {
        /** The interfaces [LanLink] dials from: Wi-Fi station and the phone's own AP. */
        val LAN_INTERFACE_PREFIXES = listOf("wlan", "ap")
    }
}
