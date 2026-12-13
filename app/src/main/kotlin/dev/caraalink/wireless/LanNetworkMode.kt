package dev.caraalink.wireless

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.NetworkInterface

/** Which network the phone is currently offering to / sharing with the head unit. */
enum class LanNetworkMode { HOTSPOT, WIFI, NONE }

/**
 * Single source of truth for LAN mode detection, shared by [LanLink]
 * (which needs it to pick the subnet base) and the UI (which needs it for
 * gating and guidance). Mirrors the rule `LanLink` always used: the phone
 * hosts the network when a wlan/ap interface has an address but Wi-Fi is
 * not the active transport.
 */
object LanNetworkModeDetector {

    fun detect(context: Context): LanNetworkMode {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val wifiActive = cm?.activeNetwork?.let {
            cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        } == true
        return resolve(wlanAddress() != null, wifiActive)
    }

    /**
     * Stable identity of the current LAN: mode plus the gateway (Wi-Fi) or
     * the phone's own AP address (hotspot). Standby compares this against
     * the signature of the last successful connection so it only fires on
     * the network that actually carried the car before.
     */
    fun signature(context: Context): String {
        val mode = detect(context)
        return resolveSignature(mode, gatewayAddress(context, mode))
    }

    internal fun resolveSignature(mode: LanNetworkMode, gateway: String?): String =
        "${mode.name}|${gateway.orEmpty()}"

    /** The gateway for Wi-Fi mode, or the phone's AP address in hotspot mode. */
    fun gatewayAddress(context: Context, mode: LanNetworkMode = detect(context)): String? = when (mode) {
        LanNetworkMode.HOTSPOT -> wlanAddress()
        LanNetworkMode.WIFI -> wifiGateway(context) ?: wlanAddress()
        LanNetworkMode.NONE -> null
    }

    private fun wifiGateway(context: Context): String? {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val fromLink = runCatching {
            val props = cm?.activeNetwork?.let { cm.getLinkProperties(it) }
            props?.routes?.mapNotNull { route ->
                (route.gateway as? Inet4Address)?.hostAddress
            }?.firstOrNull()
        }.getOrNull()
        return fromLink
    }

    internal fun resolve(wlanAddressPresent: Boolean, wifiActive: Boolean): LanNetworkMode = when {
        wifiActive -> LanNetworkMode.WIFI
        wlanAddressPresent -> LanNetworkMode.HOTSPOT
        else -> LanNetworkMode.NONE
    }

    private fun wlanAddress(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.name.startsWith("wlan") || it.name.startsWith("ap") }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }
            ?.hostAddress
    }.getOrNull()
}
